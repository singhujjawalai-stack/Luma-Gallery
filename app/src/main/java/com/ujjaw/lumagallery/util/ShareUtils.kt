package com.ujjaw.lumagallery.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import com.ujjaw.lumagallery.data.MediaItem
import java.io.File

/**
 * Shares a photo without its GPS location. Android stores the coordinates in
 * the file, so the app makes a clean copy in the cache and shares that. Videos
 * and unreadable files are shared unchanged.
 */
fun shareMedia(context: Context, item: MediaItem, chooser: String = "Share") {
    val clean = if (item.isVideo) null else stripLocation(context, item)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = if (item.isVideo) "video/*" else "image/*"
        putExtra(Intent.EXTRA_STREAM, clean ?: Uri.parse(item.uri))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, chooser))
}

private fun stripLocation(context: Context, item: MediaItem): Uri? = runCatching {
    val bitmap = decodeScaled(context, Uri.parse(item.uri), 4096) ?: return null
    val dir = File(context.cacheDir, "share").apply { mkdirs() }
    val now = System.currentTimeMillis()
    dir.listFiles()?.forEach { if (now - it.lastModified() > 3_600_000) it.delete() }
    val out = File(dir, "luma_" + now + ".jpg")
    out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
    bitmap.recycle()
    FileProvider.getUriForFile(context, context.packageName + ".fileprovider", out)
}.getOrNull()
