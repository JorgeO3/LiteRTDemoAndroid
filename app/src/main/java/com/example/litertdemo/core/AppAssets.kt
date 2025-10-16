package com.example.litertdemo.core

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException

object AppAssets {

    private const val TAG = "AppAssets"
    private const val TMP_SUFFIX = ".tmp"

    @Volatile
    private lateinit var applicationContext: Context

    fun init(context: Context) {
        if (!::applicationContext.isInitialized) {
            synchronized(this) {
                if (!::applicationContext.isInitialized) {
                    applicationContext = context.applicationContext
                }
            }
        }
    }

    fun getContext(): Context {
        check(::applicationContext.isInitialized) { "AppAssets.init() has not been called." }
        return applicationContext
    }

    fun getAssetPath(assetName: String): String {
        check(::applicationContext.isInitialized) {
            "AppAssets.init() has not been called. Call it in your Application class."
        }

        val targetFile = File(applicationContext.cacheDir, assetName)
        if (targetFile.exists()) return targetFile.absolutePath

        synchronized(assetName.intern()) {
            if (targetFile.exists()) return targetFile.absolutePath

            ensureParentDirectory(targetFile.parentFile)
            copyAssetAtomically(assetName, targetFile)
            return targetFile.absolutePath
        }
    }

    private fun ensureParentDirectory(parent: File?) {
        if (parent == null || parent.exists()) return
        if (!parent.mkdirs() && !parent.exists()) {
            throw IOException("Failed to create directory: ${parent.absolutePath}")
        }
    }

    private fun copyAssetAtomically(assetName: String, targetFile: File) {
        val tmpFile = File(targetFile.parentFile, "${targetFile.name}$TMP_SUFFIX")
        try {
            applicationContext.assets.open(assetName).use { input ->
                targetFile.outputStream().use { output ->
                    input.copyTo(output)
                    output.fd.sync()
                }
            }
            if (!tmpFile.renameTo(targetFile)) {
                throw IOException("Failed to move temp file to: ${targetFile.absolutePath}")
            }
        } catch (e: IOException) {
            Log.e(TAG, "Failed to copy asset: $assetName", e)
            tmpFile.delete()
            throw RuntimeException("Could not copy asset: $assetName", e)
        }
    }
}