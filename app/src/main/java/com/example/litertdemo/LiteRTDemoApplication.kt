package com.example.litertdemo

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.example.litertdemo.core.AppAssets
import com.example.litertdemo.core.AppLogger
import com.example.litertdemo.core.AssetDataSource
import com.example.litertdemo.core.logE
import com.example.litertdemo.core.logI
import com.example.litertdemo.logic.ImageClassifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.opencv.android.OpenCVLoader

class LiteRTDemoApplication : Application() {

    companion object {
        private const val TAG = "LiteRTDemoApplication"

        init {
            if (OpenCVLoader.initLocal()) {
                logI(TAG) { "OpenCV initialized" }
            } else {
                logE(TAG) { "OpenCV initialization failed" }
            }
        }
    }

    private val appScope = CoroutineScope(Dispatchers.Default)

    private val appObserver = object : DefaultLifecycleObserver {
        override fun onStop(owner: LifecycleOwner) {
            logI(TAG) { "ProcessLifecycle:onStop — closing ImageClassifier" }
            try { ImageClassifier.close() } catch (_: Throwable) {}
        }
    }

    override fun onCreate() {
        super.onCreate()

        AppLogger.init(
            application = this,
            isDebug = BuildConfig.DEBUG,
            prefix = "Fruto",
            honorSystemProperties = false
        )

        AppAssets.init(this)
        AssetDataSource.init(this)
        ImageClassifier.init(this)

        appScope.launch {
            val t0 = System.nanoTime()
            try {
                logI(TAG) { "warmup:start" }
                ImageClassifier.warmup()
                val t1 = System.nanoTime()
                logI(TAG) { "warmup:done " + "elapsedMs=%.2f".format((t1 - t0) / 1e6) }
            } catch (t: Throwable) {
                logE(TAG, t) { "warmup:fail" }
            }
        }

        ProcessLifecycleOwner.get().lifecycle.addObserver(appObserver)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        logI(TAG) { "onLowMemory — closing ImageClassifier" }
        try {
            ImageClassifier.close()
        } catch (_: Throwable) {}
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            logI(TAG) { "onTrimMemory — closing ImageClassifier" }
            try {
                ImageClassifier.close()
            } catch (_: Throwable) {}
        }
    }

    override fun onTerminate() {
        super.onTerminate()
        appScope.cancel()
        try {
            ImageClassifier.close()
        } catch (_: Throwable) {}
    }
}