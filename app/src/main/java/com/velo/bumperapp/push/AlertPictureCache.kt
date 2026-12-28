package com.velo.bumperapp.push

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/** The pictures of the latest alerts, kept so the app can show one when the hub is out of reach. */
class AlertPictureCache(context: Context) {
  private val folder = File(context.cacheDir, "alert-pictures")
  private val name = Regex("[A-Za-z0-9._:-]{1,80}")

  fun save(alert: String, image: AlertImage) {
    if (!name.matches(alert) || !(folder.isDirectory || folder.mkdirs())) return
    val bitmap =
        Bitmap.createBitmap(image.pixels, image.width, image.height, Bitmap.Config.ARGB_8888)
    file(alert).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    folder
        .listFiles()
        .orEmpty()
        .sortedByDescending { it.lastModified() }
        .drop(KEPT)
        .forEach { it.delete() }
  }

  fun clear() {
    folder.listFiles().orEmpty().forEach { it.delete() }
  }

  fun load(alert: String): Bitmap? =
      file(alert)
          .takeIf { name.matches(alert) && it.isFile }
          ?.let { BitmapFactory.decodeFile(it.path) }

  private fun file(alert: String) = File(folder, "$alert.png")

  private companion object {
    const val KEPT = 16
  }
}
