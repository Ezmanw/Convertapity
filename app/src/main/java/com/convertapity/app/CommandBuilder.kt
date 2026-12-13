package com.convertapity.app

import java.util.Locale

/** Builds ffmpeg argument lists. Pure functions so they're easy to reason about. */
object CommandBuilder {

    /** [squeeze] overrides quality settings to hit a target size (see [Squeeze.plan]). */
    fun build(input: String, output: String, format: OutputFormat, o: Options, squeeze: Squeeze? = null): List<String> {
        val args = mutableListOf("-y", "-i", input)
        if (o.stripMetadata || squeeze != null) args += listOf("-map_metadata", "-1")

        if (squeeze != null) squeezed(args, format, o, squeeze)
        else when (format.kind) {
            Kind.VIDEO -> video(args, format, o)
            Kind.AUDIO -> audio(args, format, o)
            Kind.GIF -> gif(args, o)
            Kind.IMAGE -> args += listOf("-an", "-frames:v", "1") + imageQuality(format)
        }
        args += splitArgs(o.extraArgs)
        args += output
        return args
    }

    /** Splits user flags on whitespace, keeping "quoted parts" together. */
    fun splitArgs(s: String): List<String> =
        Regex("\"([^\"]*)\"|'([^']*)'|(\\S+)").findAll(s).map { m -> m.groupValues.drop(1).first { it.isNotEmpty() } }.toList()

    private fun squeezed(a: MutableList<String>, f: OutputFormat, o: Options, q: Squeeze) {
        val vf = buildList {
            q.fps?.let { add("fps=$it") }
            q.maxHeight?.let { add("scale=-2:'min($it,ih)'") }
            if (q.scale < 1f) add("scale=trunc(iw*${q.scale}/2)*2:-2")
        }
        when (f.kind) {
            Kind.VIDEO -> {
                if (!o.includeVideo) a += "-vn"
                if (!o.includeAudio || q.audioBps == null) a += "-an"
                if (o.includeVideo) {
                    if (vf.isNotEmpty()) a += listOf("-vf", vf.joinToString(","))
                    val kbps = (q.videoKbps ?: 50).coerceAtLeast(1)
                    a += if (f == OutputFormat.WEBM) listOf("-c:v", "libvpx-vp9", "-deadline", "good", "-cpu-used", "4")
                    else listOf("-c:v", "libx264", "-preset", "medium", "-pix_fmt", "yuv420p")
                    a += listOf("-b:v", "${kbps}k", "-maxrate", "${kbps}k", "-bufsize", "${kbps * 2}k")
                }
                if (o.includeAudio && q.audioBps != null) {
                    a += listOf("-c:a", if (f == OutputFormat.WEBM) "libopus" else "aac", "-b:a", "${q.audioBps}")
                    audioShape(a, q)
                }
            }
            Kind.AUDIO -> {
                a += "-vn"
                when (f) {
                    OutputFormat.MP3 -> a += listOf("-c:a", "libmp3lame", "-b:a", "${q.audioBps ?: 8000}")
                    OutputFormat.AAC -> a += listOf("-c:a", "aac", "-b:a", "${q.audioBps ?: 8000}")
                    // Opus goes far lower than Vorbis: down to 500 bit/s
                    OutputFormat.OGG -> {
                        val bps = q.audioBps ?: 6000
                        a += listOf("-c:a", "libopus", "-b:a", "$bps", "-application", "voip")
                        // Longer packets: at tiny bitrates per-packet overhead is most of the file
                        if (bps < 16_000) a += listOf("-frame_duration", if (bps < 4000) "120" else "60")
                    }
                    OutputFormat.FLAC -> a += listOf("-c:a", "flac", "-compression_level", "12", "-sample_fmt", "s16")
                    else -> a += listOf("-c:a", if ((q.sampleRate ?: 44100) <= 11025) "pcm_u8" else "pcm_s16le")
                }
                audioShape(a, q)
            }
            Kind.GIF -> {
                a += "-an"
                val fps = q.fps ?: 10
                val w = q.gifWidth ?: 320
                a += listOf("-vf", "fps=$fps,scale=$w:-1:flags=lanczos,split[a][b];[a]palettegen=max_colors=${q.colors}[p];[b][p]paletteuse=dither=bayer")
                a += listOf("-loop", if (o.gifLoop) "0" else "-1")
            }
            Kind.IMAGE -> {
                a += listOf("-an", "-frames:v", "1")
                if (vf.isNotEmpty()) a += listOf("-vf", vf.joinToString(","))
                when (f) {
                    OutputFormat.JPG -> a += listOf("-q:v", (2 + (100 - q.imageQuality) * 29 / 100).toString())
                    OutputFormat.WEBP -> a += listOf("-quality", q.imageQuality.toString(), "-compression_level", "6")
                    else -> a += listOf("-compression_level", "100", "-pred", "mixed")
                }
            }
        }
    }

    private fun audioShape(a: MutableList<String>, q: Squeeze) {
        if (q.mono) a += listOf("-ac", "1")
        q.sampleRate?.let { a += listOf("-ar", it.toString()) }
    }

    /** One frame at [ms]. */
    fun frame(input: String, output: String, ms: Long, format: OutputFormat, halfSize: Boolean): List<String> =
        listOf("-y", "-ss", seconds(ms), "-i", input, "-frames:v", "1", "-an") +
            (if (halfSize) listOf("-vf", "scale=iw/2:-2") else emptyList()) +
            imageQuality(format) + output

    /** Every frame (fps == 0) or [fps] frames per second between [startMs] and [endMs]. [pattern] like out/frame_%05d.png */
    fun frames(input: String, pattern: String, startMs: Long, endMs: Long, fps: Float, format: OutputFormat, halfSize: Boolean): List<String> {
        val vf = buildList {
            if (fps > 0f) add("fps=${String.format(Locale.US, "%.3f", fps)}")
            if (halfSize) add("scale=iw/2:-2")
        }
        return listOf("-y", "-ss", seconds(startMs), "-i", input, "-t", seconds(endMs - startMs), "-an") +
            (if (vf.isNotEmpty()) listOf("-vf", vf.joinToString(",")) else listOf("-fps_mode", "passthrough")) +
            imageQuality(format) + pattern
    }

    private fun seconds(ms: Long) = String.format(Locale.US, "%.3f", ms / 1000.0)

    private fun imageQuality(f: OutputFormat) = when (f) {
        OutputFormat.JPG -> listOf("-q:v", "2")
        OutputFormat.WEBP -> listOf("-quality", "90")
        else -> emptyList()
    }

    private fun video(a: MutableList<String>, f: OutputFormat, o: Options) {
        if (!o.includeVideo) a += "-vn"
        if (!o.includeAudio) a += "-an"

        if (o.fastCopy) {
            a += listOf("-c", "copy")
            return
        }
        if (o.includeVideo) {
            if (o.scaleDown) a += listOf("-vf", "scale=-2:'min(${o.maxHeight},ih)'")
            if (f == OutputFormat.WEBM) {
                a += listOf("-c:v", "libvpx-vp9", "-crf", o.quality.toString(), "-b:v", "0")
            } else {
                a += listOf("-c:v", "libx264", "-preset", "veryfast", "-crf", o.quality.toString(), "-pix_fmt", "yuv420p")
            }
        }
        if (o.includeAudio) {
            a += listOf("-c:a", if (f == OutputFormat.WEBM) "libopus" else "aac", "-b:a", "${o.bitrateKbps}k")
            if (o.mono) a += listOf("-ac", "1")
            if (o.normalizeVolume) a += listOf("-af", "loudnorm")
        }
    }

    private fun audio(a: MutableList<String>, f: OutputFormat, o: Options) {
        a += "-vn"
        val codec = when (f) {
            OutputFormat.MP3 -> "libmp3lame"
            OutputFormat.AAC -> "aac"
            OutputFormat.OGG -> "libvorbis"
            OutputFormat.FLAC -> "flac"
            else -> "pcm_s16le"
        }
        a += listOf("-c:a", codec)
        if (f.isLossy) a += listOf("-b:a", "${o.bitrateKbps}k")
        if (o.mono) a += listOf("-ac", "1")
        if (o.normalizeVolume) a += listOf("-af", "loudnorm")
    }

    private fun gif(a: MutableList<String>, o: Options) {
        a += "-an"
        // Two-pass palette in one filter graph: much better colours than the default GIF palette
        a += listOf(
            "-vf",
            "fps=${o.gifFps},scale=${o.gifWidth}:-1:flags=lanczos,split[a][b];[a]palettegen[p];[b][p]paletteuse",
        )
        a += listOf("-loop", if (o.gifLoop) "0" else "-1")
    }
}

/**
 * Encoder settings for one attempt at fitting a file into a size budget. Converter starts with [plan] and,
 * if the result is still too big, asks for a [tighter] attempt.
 */
data class Squeeze(
    val videoKbps: Int? = null,
    val audioBps: Int? = null,     // bits per second

    val maxHeight: Int? = null,
    val fps: Int? = null,
    val sampleRate: Int? = null,
    val mono: Boolean = false,
    val scale: Float = 1f,        // image scale
    val imageQuality: Int = 85,   // 0..100
    val gifWidth: Int? = null,
    val colors: Int = 128,
) {
    /** Next attempt after the last one came out [actualBytes] against [targetBytes]. */
    fun tighter(format: OutputFormat, actualBytes: Long, targetBytes: Long, durationMs: Long, o: Options): Squeeze {
        val ratio = (targetBytes.toFloat() / actualBytes).coerceIn(0.05f, 0.95f)
        return when (format.kind) {
            Kind.IMAGE -> copy(
                imageQuality = (imageQuality * (0.4f + ratio * 0.5f)).toInt().coerceAtLeast(1),
                scale = (scale * kotlin.math.sqrt(ratio) * 0.92f).coerceAtLeast(0.005f),
            )
            Kind.GIF -> copy(
                gifWidth = ((gifWidth ?: 320) * kotlin.math.sqrt(ratio) * 0.9f).toInt().coerceAtLeast(16),
                fps = ((fps ?: 10) * (0.5f + ratio * 0.5f)).toInt().coerceAtLeast(1),
                colors = (colors / 2).coerceAtLeast(4),
            )
            Kind.AUDIO ->
                if (format == OutputFormat.FLAC || format == OutputFormat.WAV) copy(sampleRate = ((sampleRate ?: 22050) / 2).coerceAtLeast(4000), mono = true)
                else copy(audioBps = ((audioBps ?: 8000) * ratio * 0.9f).toInt().coerceAtLeast(audioFloor(format)), mono = true,
                    sampleRate = sampleRateFor(((audioBps ?: 8000) * ratio * 0.9f) / 1000f, format))
            Kind.VIDEO -> {
                val v = videoKbps?.let { (it * ratio * 0.9f).toInt().coerceAtLeast(1) }
                // Below what the codec can usefully do, the soundtrack goes before the picture does
                val audio = audioBps?.let { (it * ratio * 0.9f).toInt() }?.takeIf { it >= if (format == OutputFormat.WEBM) 2000 else 8000 }
                copy(videoKbps = v, audioBps = audio, maxHeight = heightFor(v ?: 0), fps = fpsFor(v ?: 0), mono = true)
            }
        }
    }

    companion object {
        /** First attempt: bitrates from the budget, then resolution / frame rate / sample rate to suit those bitrates. */
        fun plan(format: OutputFormat, targetBytes: Long, durationMs: Long, o: Options): Squeeze {
            val seconds = (durationMs / 1000f).coerceAtLeast(0.5f)
            val totalKbps = (targetBytes * 8 / 1000f * 0.9f / seconds).coerceAtLeast(1f) // 10% for container overhead
            return when (format.kind) {
                Kind.IMAGE -> Squeeze(imageQuality = 85)
                Kind.GIF -> {
                    val kb = targetBytes / 1024f
                    Squeeze(gifWidth = when { kb > 4000 -> 480; kb > 1000 -> 360; kb > 200 -> 240; kb > 40 -> 160; else -> 96 },
                        fps = if (kb > 1000) 12 else if (kb > 100) 8 else 4, colors = if (kb > 200) 128 else 32)
                }
                Kind.AUDIO -> {
                    // Lowest each encoder accepts: Opus 500 bit/s, MP3 8 kbit/s (MPEG-2.5 at 8 kHz), AAC 8 kbit/s
                    val bps = (totalKbps * 1000).toInt().coerceIn(audioFloor(format), 320_000)
                    Squeeze(audioBps = bps, mono = totalKbps < 48, sampleRate = sampleRateFor(totalKbps, format))
                }
                Kind.VIDEO -> {
                    val wantAudio = o.includeAudio && totalKbps >= 14
                    val minAudio = if (format == OutputFormat.WEBM) 6 else 12
                    val audio = if (!wantAudio) null else when {
                        totalKbps > 1500 -> 128; totalKbps > 500 -> 96; totalKbps > 160 -> 48; else -> (totalKbps * 0.3f).toInt()
                    }.coerceAtLeast(minAudio)
                    val video = if (o.includeVideo) (totalKbps - (audio ?: 0)).toInt().coerceAtLeast(1) else null
                    val v = video ?: 0
                    Squeeze(
                        videoKbps = video,
                        audioBps = audio?.times(1000),
                        maxHeight = heightFor(v),
                        fps = fpsFor(v),
                        mono = totalKbps < 300,
                        sampleRate = if (audio != null && audio < 32) 16000 else null,
                    )
                }
            }
        }

        private fun audioFloor(f: OutputFormat) = if (f == OutputFormat.OGG) 500 else 8000

        private fun heightFor(kbps: Int): Int? = when {
            kbps > 4000 -> null; kbps > 1800 -> 1080; kbps > 800 -> 720; kbps > 400 -> 480
            kbps > 180 -> 360; kbps > 70 -> 240; kbps > 25 -> 144; kbps > 8 -> 72; else -> 36
        }

        private fun fpsFor(kbps: Int): Int? = when { kbps > 400 -> null; kbps > 70 -> 15; kbps > 20 -> 8; kbps > 6 -> 3; else -> 1 }

        private fun sampleRateFor(kbps: Float, f: OutputFormat): Int? = when {
            f == OutputFormat.OGG -> null // Opus picks its own internal rate
            f == OutputFormat.WAV || f == OutputFormat.FLAC -> when { kbps < 70 -> 8000; kbps < 260 -> 16000; kbps < 700 -> 22050; else -> null }
            kbps < 16 -> 8000
            kbps < 40 -> 16000
            kbps < 80 -> 22050
            else -> null
        }
    }
}

val OutputFormat.isLossy get() = this == OutputFormat.MP3 || this == OutputFormat.AAC || this == OutputFormat.OGG
