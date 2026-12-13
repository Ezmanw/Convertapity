package com.convertapity.app

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Where an export goes. */
sealed interface Destination {
    /** Download/Convertapity on shared storage: no picker needed (needs the storage permission). */
    data object Downloads : Destination
    /** A file the user just picked. */
    data class File(val uri: Uri) : Destination
    /** A folder the user just picked (a new file is created in it). */
    data class Folder(val tree: Uri) : Destination
}

/** Download/Convertapity, the default export location. */
val exportDir: java.io.File
    get() = java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "Convertapity")

/** "name.ext", or "name (2).ext" etc. if taken. */
fun uniqueFile(dir: java.io.File, name: String): java.io.File {
    val base = name.substringBeforeLast('.')
    val ext = name.substringAfterLast('.', "")
    var f = java.io.File(dir, name)
    var n = 2
    while (f.exists()) f = java.io.File(dir, if (ext.isEmpty()) "$base ($n)" else "$base ($n).$ext").also { n++ }
    return f
}

sealed interface Result {
    /** [uri] is the saved file (null for a folder of frames). */
    data class Success(val message: String, val uri: Uri?, val mime: String?) : Result
    data class Failure(val message: String) : Result
    data object Cancelled : Result
}

class Converter(private val context: Context, private val ffmpeg: FfmpegManager) {
    private companion object { const val MAX_ATTEMPTS = 6 }

    @Volatile private var process: Process? = null
    @Volatile private var cancelled = false

    private var stagedFor: Uri? = null
    private var staged: File? = null

    fun cancel() { cancelled = true; process?.destroy() }

    /** ffmpeg is a separate process and can't read content:// URIs, so copy the input to cache (once per file). */
    private fun stage(media: MediaInfo): File {
        staged?.takeIf { stagedFor == media.uri && it.exists() }?.let { return it }
        staged?.delete()
        val ext = media.name.substringAfterLast('.', "bin")
        val f = File(context.cacheDir, "input.$ext")
        context.contentResolver.openInputStream(media.uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
        staged = f; stagedFor = media.uri
        return f
    }

    fun release() { staged?.delete(); staged = null; stagedFor = null }

    private data class Run(val code: Int, val log: List<String>)

    private fun run(args: List<String>, totalMs: Long, onProgress: (Float?) -> Unit): Run {
        val p = ffmpeg.process(listOf("-nostdin", "-hide_banner", "-progress", "pipe:1", "-nostats") + args).start()
        process = p
        val log = ArrayDeque<String>()
        p.inputStream.bufferedReader().forEachLine { line ->
            when {
                line.startsWith("out_time_us=") -> {
                    val us = line.substringAfter('=').toLongOrNull()
                    if (us != null && totalMs > 0) onProgress((us / 1000f / totalMs).coerceIn(0f, 1f))
                }
                line.contains('=') && line.substringBefore('=').all { it.isLetterOrDigit() || it == '_' } -> Unit
                line.isNotBlank() -> { log.addLast(line); if (log.size > 4) log.removeFirst() }
            }
        }
        return Run(p.waitFor(), log.toList()).also { process = null }
    }

    /**
     * Copies [file] to [dest] as [name] and returns a content URI for opening it.
     * Pickers' URIs are used as-is; Downloads files are added to the media index so they show up in other apps.
     */
    private fun save(file: File, dest: Destination, mime: String, name: String, subdir: String? = null): Uri = when (dest) {
        is Destination.File -> dest.uri.also { copyTo(file, it) }
        is Destination.Folder -> {
            val parent = DocumentsContract.buildDocumentUriUsingTree(dest.tree, DocumentsContract.getTreeDocumentId(dest.tree))
            (DocumentsContract.createDocument(context.contentResolver, parent, mime, name) ?: error("Couldn't create $name in that folder"))
                .also { copyTo(file, it) }
        }
        Destination.Downloads -> {
            val dir = if (subdir != null) File(exportDir, subdir) else exportDir
            if (!dir.isDirectory && !dir.mkdirs()) error("Couldn't create ${dir.path}. Is storage access allowed?")
            val out = uniqueFile(dir, name)
            file.copyTo(out)
            scan(out, mime) ?: Uri.fromFile(out)
        }
    }

    /** Registers a file with MediaStore and returns its content URI (null if the scanner didn't answer in time). */
    private fun scan(f: File, mime: String): Uri? {
        val latch = java.util.concurrent.CountDownLatch(1)
        var uri: Uri? = null
        android.media.MediaScannerConnection.scanFile(context, arrayOf(f.absolutePath), arrayOf(mime)) { _, u -> uri = u; latch.countDown() }
        latch.await(5, java.util.concurrent.TimeUnit.SECONDS)
        return uri
    }

    private fun where(dest: Destination) = if (dest == Destination.Downloads) " to Download/Convertapity" else ""

    private fun copyTo(file: File, dest: Uri) {
        context.contentResolver.openOutputStream(dest, "wt")!!.use { o -> file.inputStream().use { it.copyTo(o) } }
    }

    private suspend fun guarded(block: suspend () -> Result): Result = withContext(Dispatchers.IO) {
        cancelled = false
        try {
            block()
        } catch (e: Exception) {
            if (cancelled) Result.Cancelled else Result.Failure(e.message ?: e.toString())
        } finally {
            process = null
        }
    }

    private fun failure(r: Run) =
        if (cancelled) Result.Cancelled else Result.Failure(r.log.joinToString("\n").ifEmpty { "ffmpeg exited with code ${r.code}" })

    suspend fun convert(
        media: MediaInfo,
        dest: Destination,
        format: OutputFormat,
        options: Options,
        onProgress: (Float?) -> Unit,
        onAttempt: (Int) -> Unit = {},
    ) = guarded {
        val out = File(context.cacheDir, "out.${format.ext}")
        try {
            val input = stage(media).absolutePath
            var note = ""
            if (!options.targetSize) {
                val r = run(CommandBuilder.build(input, out.absolutePath, format, options), media.durationMs, onProgress)
                if (r.code != 0) return@guarded failure(r)
            } else {
                // Encode, measure, tighten, repeat: keeps the smallest result that worked
                val target = options.targetKb * 1024L
                val best = File(context.cacheDir, "best.${format.ext}").apply { delete() }
                var squeeze = Squeeze.plan(format, target, media.durationMs, options)
                for (attempt in 1..MAX_ATTEMPTS) {
                    onAttempt(attempt)
                    val r = run(CommandBuilder.build(input, out.absolutePath, format, options, squeeze), media.durationMs, onProgress)
                    if (r.code != 0) {
                        if (best.exists()) break
                        return@guarded failure(r)
                    }
                    if (!best.exists() || out.length() < best.length()) out.copyTo(best, overwrite = true)
                    if (out.length() <= target) break
                    val next = squeeze.tighter(format, out.length(), target, media.durationMs, options)
                    if (next == squeeze) break // every setting is already at its floor
                    squeeze = next
                }
                best.copyTo(out, overwrite = true)
                best.delete()
                note = if (out.length() <= target) " (${formatSize(out.length())})"
                else " at ${formatSize(out.length())}, the smallest possible (target ${formatSize(target)})"
            }
            val output = save(out, dest, format.mime, "${media.baseName}.${format.ext}")
            Result.Success("Saved ${media.baseName}.${format.ext}$note${where(dest)}", output, format.mime)
        } finally { out.delete() }
    }

    suspend fun exportFrame(media: MediaInfo, dest: Destination, f: FrameOptions) = guarded {
        val out = File(context.cacheDir, "frame.${f.format.ext}")
        try {
            val r = run(CommandBuilder.frame(stage(media).absolutePath, out.absolutePath, f.positionMs, f.format, f.halfSize), 0) {}
            if (r.code != 0 || !out.exists()) return@guarded failure(r)
            val output = save(out, dest, f.format.mime, "${media.baseName}_${formatTime(f.positionMs).replace(':', '-')}.${f.format.ext}")
            Result.Success("Frame at ${formatTime(f.positionMs)} saved${where(dest)}", output, f.format.mime)
        } finally { out.delete() }
    }

    /** Writes the frames into a new sub-folder of the destination folder. */
    suspend fun exportFrames(media: MediaInfo, dest: Destination, f: FrameOptions, onProgress: (Float?) -> Unit) = guarded {
        val dir = File(context.cacheDir, "frames").apply { deleteRecursively(); mkdirs() }
        try {
            val pattern = File(dir, "frame_%05d.${f.format.ext}").absolutePath
            val r = run(CommandBuilder.frames(stage(media).absolutePath, pattern, f.startMs, f.endMs, f.fps, f.format, f.halfSize), f.endMs - f.startMs) { p -> onProgress(p?.times(0.85f)) }
            if (r.code != 0) return@guarded failure(r)
            val files = dir.listFiles()?.sortedBy { it.name }.orEmpty()
            if (files.isEmpty()) return@guarded Result.Failure("No frames in that range")

            val folderName = "${media.baseName} frames"
            when (dest) {
                is Destination.Folder -> {
                    val resolver = context.contentResolver
                    val parent = DocumentsContract.buildDocumentUriUsingTree(dest.tree, DocumentsContract.getTreeDocumentId(dest.tree))
                    val folder = DocumentsContract.createDocument(resolver, parent, DocumentsContract.Document.MIME_TYPE_DIR, folderName)
                        ?: return@guarded Result.Failure("Couldn't create a folder there")
                    files.forEachIndexed { i, file ->
                        if (cancelled) return@guarded Result.Cancelled
                        val doc = DocumentsContract.createDocument(resolver, folder, f.format.mime, file.name) ?: error("Couldn't create ${file.name}")
                        copyTo(file, doc)
                        onProgress(0.85f + 0.15f * (i + 1) / files.size)
                    }
                }
                else -> {
                    val dir = uniqueFile(exportDir, folderName)
                    if (!dir.mkdirs()) error("Couldn't create ${dir.path}. Is storage access allowed?")
                    files.forEachIndexed { i, file ->
                        if (cancelled) return@guarded Result.Cancelled
                        file.copyTo(File(dir, file.name))
                        onProgress(0.85f + 0.15f * (i + 1) / files.size)
                    }
                    android.media.MediaScannerConnection.scanFile(context, dir.listFiles()!!.map { it.absolutePath }.toTypedArray(), null, null)
                }
            }
            Result.Success("${files.size} frames saved${where(dest)}", null, null)
        } finally { dir.deleteRecursively() }
    }
}
