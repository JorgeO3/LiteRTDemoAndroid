package com.example.litertdemo.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException

object AssetDataSource {

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun loadBitmapFromAsset(fileName: String): Bitmap {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            loadBitmapWithImageDecoder(fileName)
        } else {
            loadBitmapWithBitmapFactory(fileName)
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun loadBitmapWithImageDecoder(fileName: String): Bitmap {
        val context = appContext ?: error("AssetDataSource not initialized")

        val exifDegrees = context.assets.open(fileName).use { input ->
            getExifRotationDegrees(ExifInterface(input))
        }

        logD { "EXIF '$fileName': rotation=$exifDegrees°" }

        val source = ImageDecoder.createSource(context.assets, fileName)
        return ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = true
        }
    }

    @Suppress("DEPRECATION")
    private fun loadBitmapWithBitmapFactory(fileName: String): Bitmap {
        val context = appContext ?: error("AssetDataSource not initialized")

        val exifDegrees = context.assets.open(fileName).use { input ->
            getExifRotationDegrees(ExifInterface(input))
        }

        logD { "EXIF '$fileName': rotation=$exifDegrees°" }

        val bitmap = context.assets.open(fileName).use { input ->
            BitmapFactory.decodeStream(input)
        } ?: throw IOException("Failed to decode bitmap: $fileName")

        if (exifDegrees == 0) return bitmap

        val rotatedBitmap = rotateBitmap(bitmap, exifDegrees)
        if (rotatedBitmap != bitmap) bitmap.recycle()
        return rotatedBitmap
    }

    fun saveBitmapToCache(bitmap: Bitmap, fileName: String) {
        val context = appContext ?: error("AssetDataSource not initialized")
        try {
            val file = File(context.cacheDir, fileName)
            file.outputStream().use { output ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            }
            logD { "Bitmap saved: ${file.absolutePath}" }
        } catch (e: IOException) {
            logE(e) { "Failed to save bitmap: $fileName" }
        }
    }

    private fun getExifRotationDegrees(exif: ExifInterface): Int {
        val orientation = exif.getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
        return when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }

    private fun rotateBitmap(bitmap: Bitmap, degrees: Int): Bitmap {
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}