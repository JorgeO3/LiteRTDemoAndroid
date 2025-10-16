package com.example.litertdemo.logic

import android.content.Context
import android.graphics.Bitmap
import com.example.litertdemo.core.AppAssets
import com.example.litertdemo.core.AppLogger
import com.example.litertdemo.core.ImageAssets
import com.example.litertdemo.core.ModelAssets
import com.example.litertdemo.core.logD
import com.example.litertdemo.core.logE
import com.example.litertdemo.core.logI
import com.example.litertdemo.core.logW
import kotlinx.coroutines.*
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Delegate
import org.tensorflow.lite.InterpreterApi
import org.tensorflow.lite.InterpreterApi.Options
import org.tensorflow.lite.gpu.CompatibilityList
import org.tensorflow.lite.gpu.GpuDelegateFactory
import org.tensorflow.lite.nnapi.NnApiDelegate
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

object ImageClassifier {

    private val TAG = AppLogger.formatTag("ImageClassifier")
    private val modelPath = AppAssets.getAssetPath(ModelAssets.CLASSIFIER.fileName)
    private val samplePath = AppAssets.getAssetPath(ImageAssets.TEST_IMAGE.fileName)

    private const val BYTES_PER_FLOAT = 4

    private lateinit var appContext: Context

    @OptIn(DelicateCoroutinesApi::class, ExperimentalCoroutinesApi::class)
    private val dispatcher = newSingleThreadContext("LiteRT-Thread")

    @OptIn(ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    @Volatile
    private var interpreter: InterpreterApi? = null
    @Volatile
    private var currentModelHash: String? = null

    private val gpuFactoryCache = ConcurrentHashMap<String, GpuDelegateFactory>()
    private var attachedDelegate: Delegate? = null

    private data class InputSpec(
        val width: Int,
        val height: Int,
        val channels: Int,
        val dataType: DataType
    )

    @Volatile
    private var inputSpec: InputSpec? = null

    @Volatile
    private var labels: List<String>? = null
    @Volatile
    private var outputElements: Int = 0

    fun init(ctx: Context) {
        appContext = ctx.applicationContext
        loadLabelsIfNeeded(appContext)
        logI(TAG) { "init " + kv("modelPath" to modelPath, "samplePath" to samplePath) }
    }

    fun warmup() {
        check(::appContext.isInitialized) { "ImageClassifier.init(context) must be called" }
        runBlocking {
            scope.launch {
                try {
                    logI(TAG) { "warmup:start" }
                    ensureInterpreter()

                    val spec = inputSpec ?: error("inputSpec is null after ensureInterpreter()")
                    val inBytes = spec.width * spec.height * spec.channels * when (spec.dataType) {
                        DataType.FLOAT32 -> 4
                        DataType.UINT8 -> 1
                        else -> error("Unsupported input datatype: ${spec.dataType}")
                    }
                    val outBytes = outputElements * BYTES_PER_FLOAT

                    val inBuf = ByteBuffer.allocateDirect(inBytes).order(ByteOrder.nativeOrder())
                    val outBuf = ByteBuffer.allocateDirect(outBytes).order(ByteOrder.nativeOrder())

                    val t0 = System.nanoTime()
                    interpreter!!.run(inBuf, outBuf)
                    val t1 = System.nanoTime()
                    logI(TAG) { "warmup:done " + kv("elapsedMs" to "%.2f".format((t1 - t0) / 1e6)) }
                } catch (t: Throwable) {
                    logE(TAG, t) { "warmup:fail" }
                    throw t
                }
            }.join()
        }
    }

    fun classify(image: Bitmap): String {
        check(::appContext.isInitialized) { "ImageClassifier.init(context) must be called" }

        val tPrep0 = System.nanoTime()
        val inputBuffer = preprocessWithOpenCV(image)
        val tPrep1 = System.nanoTime()
        logD(TAG) { "preprocess:done " + kv("elapsedMs" to "%.2f".format((tPrep1 - tPrep0) / 1e6)) }

        lateinit var probs: FloatArray
        runBlocking {
            scope.launch {
                ensureInterpreter()

                val out2d = Array(1) { FloatArray(outputElements) }

                val tInf0 = System.nanoTime()
                interpreter!!.run(inputBuffer, out2d)
                val tInf1 = System.nanoTime()

                probs = out2d[0]

                logI(TAG) { "inference:done " + kv("elapsedMs" to "%.2f".format((tInf1 - tInf0) / 1e6)) }
            }.join()
        }

        var bestIdx = 0
        var bestScore = probs[0]
        for (i in 1 until probs.size) {
            if (probs[i] > bestScore) {
                bestScore = probs[i]
                bestIdx = i
            }
        }
        val name = labels?.getOrNull(bestIdx) ?: "class #$bestIdx"
        val result = "Class: $name — Confidence: ${"%.2f".format(bestScore)}"
        logI(TAG) { "classify:result " + kv("idx" to bestIdx, "name" to name, "conf" to "%.4f".format(bestScore)) }
        return result
    }

    fun close() {
        runBlocking {
            scope.launch {
                logI(TAG) { "close:start" }
                try {
                    interpreter?.close()
                } catch (t: Throwable) {
                    logW(TAG, t) { "interpreter.close error" }
                }
                interpreter = null
                currentModelHash = null

                try { attachedDelegate?.close() } catch (_: Throwable) {}
                attachedDelegate = null

                inputSpec = null
                logI(TAG) { "close:done" }
            }.join()
        }
    }

    private fun loadLabelsIfNeeded(ctx: Context) {
        if (labels != null) return
        try {
            ctx.assets.open("classification_int8_labels.txt").bufferedReader().use { br ->
                labels = br.readLines().map { it.trim() }.filter { it.isNotEmpty() }
            }
            logI(TAG) { "labels:loaded size=${labels!!.size}" }
        } catch (t: Throwable) {
            logW(TAG, t) { "labels:load_failed" }
            labels = null
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun ensureInterpreter() = withContext(dispatcher) {
        if (interpreter != null) return@withContext

        check(Thread.currentThread().name.contains("LiteRT-Thread")) {
            "ensureInterpreter must run on LiteRT-Thread"
        }

        val modelFile = File(modelPath)
        val modelHash = computeModelHash(modelFile)
        currentModelHash = modelHash
        logI(TAG) { "ensureInterpreter:start " + kv("modelHash" to modelHash.take(8)) }

        val options = Options()

        val compat = CompatibilityList()
        val gpuAttached = if (compat.isDelegateSupportedOnThisDevice) {
            val cacheDir = appContext.codeCacheDir.absolutePath
            val factory = gpuFactoryCache.getOrPut(modelHash) {
                val gpuOpts = compat.bestOptionsForThisDevice.apply {
                    setInferencePreference(GpuDelegateFactory.Options.INFERENCE_PREFERENCE_SUSTAINED_SPEED)
                    isPrecisionLossAllowed = true
                    setSerializationParams(cacheDir, modelHash)
                }
                logI(TAG) { "gpu:factory:create " + kv("cacheDir" to cacheDir, "hash" to modelHash.take(8)) }
                GpuDelegateFactory(gpuOpts)
            }
            options.addDelegateFactory(factory)
            logI(TAG) { "gpu:factory:attached" }
            true
        } else {
            logW(TAG) { "gpu:unsupported_device" }
            false
        }
        compat.close()

        if (!gpuAttached) {
            try {
                val nnDelegate = NnApiDelegate()
                options.addDelegate(nnDelegate)
                attachedDelegate = nnDelegate
                logI(TAG) { "nnapi:attached" }
            } catch (t: Throwable) {
                logW(TAG, t) { "nnapi:attach_failed" }
            }
        }

        val t0 = System.nanoTime()
        interpreter = InterpreterApi.create(modelFile, options)
        val t1 = System.nanoTime()
        logI(TAG) { "interpreter:create " + kv("elapsedMs" to "%.2f".format((t1 - t0) / 1e6)) }

        val tin = interpreter!!.getInputTensor(0)
        val shape = tin.shape()
        require(shape.size >= 4) { "Invalid input shape: ${shape.contentToString()}" }
        val dtype = tin.dataType()
        val h = shape[1]
        val w = shape[2]
        val c = shape[3]
        require(h > 0 && w > 0 && c > 0) { "Invalid dimensions: H=$h W=$w C=$c" }
        inputSpec = InputSpec(width = w, height = h, channels = c, dataType = dtype)
        logI(TAG) { "inputSpec " + kv("dtype" to dtype.name, "shape" to shape.contentToString(), "w" to w, "h" to h, "c" to c) }

        val tout = interpreter!!.getOutputTensor(0)
        val outShape = tout.shape()
        val outDtype = tout.dataType()
        outputElements = outShape.fold(1) { acc, v -> acc * v } / (if (outShape.isNotEmpty()) outShape[0] else 1)
        logI(TAG) { "outputSpec " + kv("dtype" to outDtype.name, "shape" to outShape.contentToString(), "elements" to outputElements) }
    }

    private fun preprocessWithOpenCV(src: Bitmap): ByteBuffer {
        val spec = inputSpec ?: run {
            runBlocking { scope.launch { ensureInterpreter() }.join() }
            inputSpec ?: error("inputSpec not available")
        }
        require(spec.channels == 3) { "Expected 3 channels (RGB)" }

        val srcMat = Mat(src.height, src.width, CvType.CV_8UC4)
        Utils.bitmapToMat(src, srcMat)

        val rgbMat = Mat(srcMat.rows(), srcMat.cols(), CvType.CV_8UC3)
        Imgproc.cvtColor(srcMat, rgbMat, Imgproc.COLOR_RGBA2RGB)

        val targetW = spec.width
        val targetH = spec.height
        val h = rgbMat.rows()
        val w = rgbMat.cols()

        val scale = minOf(targetW.toDouble() / w, targetH.toDouble() / h)
        val newW = (w * scale).toInt().coerceAtLeast(1)
        val newH = (h * scale).toInt().coerceAtLeast(1)

        val interp = if (scale < 1.0) Imgproc.INTER_AREA else Imgproc.INTER_LINEAR
        val scaled = Mat(newH, newW, CvType.CV_8UC3)
        Imgproc.resize(rgbMat, scaled, Size(newW.toDouble(), newH.toDouble()), 0.0, 0.0, interp)

        val padW = targetW - newW
        val padH = targetH - newH
        val padL = padW / 2
        val padR = padW - padL
        val padT = padH / 2
        val padB = padH - padT

        val padColor = org.opencv.core.Scalar(114.0, 114.0, 114.0)
        val dst = Mat()
        Core.copyMakeBorder(
            scaled, dst,
            padT, padB, padL, padR,
            Core.BORDER_CONSTANT,
            padColor
        )

        val buf = ByteBuffer.allocateDirect(targetW * targetH * spec.channels * 4)
            .order(ByteOrder.nativeOrder())

        val pixel = ByteArray(3)
        for (y in 0 until targetH) {
            for (x in 0 until targetW) {
                dst.get(y, x, pixel)

                val r = (pixel[0].toInt() and 0xFF) / 255.0f
                val g = (pixel[1].toInt() and 0xFF) / 255.0f
                val b = (pixel[2].toInt() and 0xFF) / 255.0f

                val rn = (r - 0.485f) / 0.229f
                val gn = (g - 0.456f) / 0.224f
                val bn = (b - 0.406f) / 0.225f

                buf.putFloat(rn)
                buf.putFloat(gn)
                buf.putFloat(bn)
            }
        }
        buf.rewind()

        srcMat.release()
        rgbMat.release()
        scaled.release()
        dst.release()

        return buf
    }

    private fun computeModelHash(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { fis ->
            val tmp = ByteArray(8192)
            while (true) {
                val n = fis.read(tmp)
                if (n <= 0) break
                md.update(tmp, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun kv(vararg pairs: Pair<String, Any?>): String =
        pairs.joinToString(separator = " ") { (k, v) -> "$k=$v" }
}