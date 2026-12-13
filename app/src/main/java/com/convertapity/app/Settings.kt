package com.convertapity.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract

/** Small persisted settings: export folder and the formats you last used. */
class Settings(private val context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Folder (SAF tree) every export goes to, or null until one is chosen. Dropped if access was revoked. */
    var exportTree: Uri?
        get() = prefs.getString("export_tree", null)?.let(Uri::parse)?.takeIf { uri ->
            context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
        }
        set(value) {
            exportTree?.let { old ->
                if (old != value) runCatching {
                    context.contentResolver.releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
            }
            value?.let {
                context.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            prefs.edit().putString("export_tree", value?.toString()).apply()
        }

    var askEveryTime: Boolean
        get() = prefs.getBoolean("ask_every_time", false)
        set(v) { prefs.edit().putBoolean("ask_every_time", v).apply() }

    var lastFormat: OutputFormat
        get() = prefs.getString("format", null)?.let { runCatching { OutputFormat.valueOf(it) }.getOrNull() } ?: OutputFormat.MP3
        set(v) { prefs.edit().putString("format", v.name).apply() }

    fun loadFrames(): FrameOptions = FrameOptions(
        format = prefs.getString("frame_format", null)?.let { runCatching { OutputFormat.valueOf(it) }.getOrNull() } ?: OutputFormat.PNG,
        fps = prefs.getFloat("frame_fps", 1f),
        halfSize = prefs.getBoolean("frame_half", false),
    )

    fun saveFrames(f: FrameOptions) {
        prefs.edit().putString("frame_format", f.format.name).putFloat("frame_fps", f.fps).putBoolean("frame_half", f.halfSize).apply()
    }

    /** Human-readable name of a folder tree, e.g. "Download/Convertapity". */
    fun folderName(tree: Uri?): String? {
        tree ?: return null
        val id = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return null
        // Typical external-storage ids look like "primary:Download/Convertapity"
        val path = id.substringAfter(':', id)
        if (path.isNotBlank() && path != id) return path
        return runCatching {
            val doc = DocumentsContract.buildDocumentUriUsingTree(tree, id)
            context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: path.ifBlank { "Internal storage" }
    }
}
