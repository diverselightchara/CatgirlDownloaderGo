// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.chararom.catgirldownloadergo

import android.app.WallpaperManager
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun wallpaperEligible(mime: String): Boolean = mime in setOf("image/png", "image/jpeg", "image/gif", "image/webp")
internal fun wallpaperFlags(target: String): Int = when (target) {
    "Home" -> WallpaperManager.FLAG_SYSTEM
    "Lock screen" -> WallpaperManager.FLAG_LOCK
    "Both" -> WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
    else -> error("Unknown wallpaper target")
}
private fun firstFrame(picture: Picture): Bitmap {
    require(wallpaperEligible(picture.mime)) { "Videos cannot be used as static wallpaper" }
    require(picture.bytes.size <= Policy.MAX_IMAGE)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(picture.bytes, 0, picture.bytes.size, bounds)
    Policy.dimensions(bounds.outWidth, bounds.outHeight)
    var sample = 1
    while (bounds.outWidth / sample > 4096 || bounds.outHeight / sample > 4096) sample *= 2
    // BitmapFactory returns the first frame for GIF/animated WebP.
    return BitmapFactory.decodeByteArray(picture.bytes, 0, picture.bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: error("Couldn't decode wallpaper")
}
internal suspend fun nativeWallpaperIntent(context: Context, picture: Picture): Intent = withContext(Dispatchers.IO) {
    val directory = File(context.cacheDir, "wallpapers").apply { check(isDirectory || mkdirs()) { "Couldn't prepare wallpaper" } }
    directory.listFiles()?.filter { it.isFile && System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach { it.delete() }
    val file = File(directory, UUID.randomUUID().toString() + ".png")
    val bitmap = firstFrame(picture)
    try {
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) { "Couldn't prepare wallpaper" } }
    } catch (e: Exception) { file.delete(); throw e }
    finally { bitmap.recycle() }
    val uri = FileProvider.getUriForFile(context, context.packageName + ".wallpapers", file)
    WallpaperManager.getInstance(context).getCropAndSetWallpaperIntent(uri).apply {
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        clipData = ClipData.newRawUri("Wallpaper", uri)
    }
}
internal suspend fun applyWallpaper(context: Context, picture: Picture, target: String) = withContext(Dispatchers.IO) {
    val manager = WallpaperManager.getInstance(context)
    check(manager.isWallpaperSupported && manager.isSetWallpaperAllowed) { "Wallpaper changes are disabled on this device" }
    val bitmap = firstFrame(picture)
    try { manager.setBitmap(bitmap, null, false, wallpaperFlags(target)) }
    finally { bitmap.recycle() }
}
