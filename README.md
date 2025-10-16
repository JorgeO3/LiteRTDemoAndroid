# LiteRT Demo (Android)

[![Android](https://img.shields.io/badge/Platform-Android-green.svg)](https://developer.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-blue.svg)](https://kotlinlang.org/)
[![LiteRT](https://img.shields.io/badge/LiteRT-1.4.0-orange.svg)](https://ai.google.dev/edge/litert)

A complete **LiteRT** implementation on Android using Kotlin and Jetpack Compose. (LiteRT was formerly TensorFlow Lite.) This project demonstrates on-device image classification with models optimized for mobile.

## 📋 Table of Contents

- [Features](#-features)
- [Project Architecture](#-project-architecture)
- [Requirements](#-requirements)
- [Installation](#-installation)
- [Project Structure](#-project-structure)
- [Key Components](#-key-components)
- [How It Works](#-how-it-works)
- [Optimizations](#-optimizations)
- [Configuration](#-configuration)
- [Usage](#-usage)
- [Technologies](#-technologies)

---

## ✨ Features

- **Real-time Image Classification**: Quantized (INT8) models for fast inference  
- **Hardware Acceleration**:  
  - GPU via `GpuDelegateFactory`  
  - NNAPI fallback when GPU is unavailable  
  - Performance cache for GPU  
- **Advanced Preprocessing**: OpenCV pipeline for accuracy  
- **Modern UI**: Jetpack Compose + Material 3  
- **Efficient Resource Management**:  
  - Background model release  
  - Low-memory handling (`onLowMemory`/`onTrimMemory`)  
  - Lazy asset loading  
- **Structured Logging**: Configurable logging for debugging  
- **Thread Safety**: Dedicated thread for inference  

---

## 🏗 Project Architecture

```
app/
├── core/                          # Utilities and resource management
│   ├── AppAssets.kt              # Asset management (models, images)
│   ├── AssetDataSource.kt        # Bitmap loading with EXIF handling
│   ├── AppLogger.kt              # Configurable logging system
│   ├── AppModels.kt              # Enum of available models
│   └── AppImages.kt              # Enum of sample images
│
├── logic/                         # Business logic
│   └── ImageClassifier.kt        # Classification engine with LiteRT
│
├── ui/                            # User interface
│   ├── MainActivity.kt           # Main activity
│   └── theme/                    # Compose theme (Color, Type, Theme)
│
├── LiteRTDemoApplication.kt      # Custom Application class
│
└── assets/                        # Static resources
    ├── classification_int8.tflite       # INT8 quantized model
    ├── classification_int8_labels.txt   # Class labels
    └── sample_image.jpeg                # Sample image
```

---

## 📦 Requirements

### System Requirements
- **Android Studio**: Arctic Fox or newer (Hedgehog or later recommended)
- **JDK**: 11 or newer
- **Gradle**: 8.13.0 (included)
- **Android SDK**:  
  - `minSdk`: 24 (Android 7.0)  
  - `targetSdk`: 36  
  - `compileSdk`: 36

### Core Dependencies

```kotlin
// LiteRT (TensorFlow Lite)
implementation("com.google.ai.edge.litert:litert:1.4.0")
implementation("com.google.ai.edge.litert:litert-gpu:1.4.0")
implementation("com.google.ai.edge.litert:litert-gpu-api:1.4.0")
implementation("com.google.ai.edge.litert:litert-metadata:1.4.0")

// OpenCV for image preprocessing
implementation("org.opencv:opencv:4.12.0")

// Jetpack Compose
implementation(platform("androidx.compose:compose-bom:2024.09.00"))
implementation("androidx.compose.ui:ui")
implementation("androidx.compose.material3:material3")

// Kotlin Coroutines
implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.6.1")
```

---

## 🚀 Installation

### 1. Clone the Repository

```bash
git clone https://github.com/JorgeO3/LiteRTDemo.git
cd LiteRTDemo/LiteRTDemoAndroid
```

### 2. Open in Android Studio

Open the project in Android Studio and let Gradle sync dependencies.

### 3. Model Files

Place the following under `app/src/main/assets/`:
- `classification_int8.tflite` — quantized classification model  
- `classification_int8_labels.txt` — labels (one per line)  
- `sample_image.jpeg` — sample image  

### 4. Build & Run

```bash
./gradlew assembleDebug
# or from Android Studio: Run > Run 'app'
```

---

## 📂 Project Structure

### Gradle Configuration

#### `settings.gradle.kts`
```kotlin
rootProject.name = "LiteRTDemo"
include(":app")
```

#### `build.gradle.kts` (project)
```kotlin
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
```

#### `gradle/libs.versions.toml`
Centralized dependency versions:
- LiteRT: 1.4.0  
- Kotlin: 2.0.21  
- Compose BOM: 2024.09.00  
- OpenCV: 4.12.0  

---

## 🔧 Key Components

### 1. `LiteRTDemoApplication.kt`

```kotlin
class LiteRTDemoApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        
        OpenCVLoader.initLocal()
        AppLogger.init(this, isDebug = BuildConfig.DEBUG, prefix = "Fruto")
        AppAssets.init(this)
        AssetDataSource.init(this)
        ImageClassifier.init(this)

        appScope.launch {
            ImageClassifier.warmup()
        }
        
        ProcessLifecycleOwner.get().lifecycle.addObserver(appObserver)
    }
    
    override fun onLowMemory() {
        ImageClassifier.close()
    }
}
```

---

### 2. `ImageClassifier.kt`

```kotlin
object ImageClassifier {
    private val dispatcher = newSingleThreadContext("LiteRT-Thread")
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    
    fun init(ctx: Context) {
        appContext = ctx.applicationContext
        loadLabelsIfNeeded(appContext)
    }
}
```

#### Interpreter Configuration

```kotlin
private suspend fun ensureInterpreter() = withContext(dispatcher) {
    val options = Options()
    val compat = CompatibilityList()

    if (compat.isDelegateSupportedOnThisDevice) {
        val factory = GpuDelegateFactory(gpuOpts)
        options.addDelegateFactory(factory)
    } else {
        val nnDelegate = NnApiDelegate()
        options.addDelegate(nnDelegate)
    }

    interpreter = InterpreterApi.create(modelFile, options)
    val tin = interpreter!!.getInputTensor(0)
    inputSpec = InputSpec(/* ... */)
}
```

#### OpenCV Preprocessing

```kotlin
private fun preprocessWithOpenCV(src: Bitmap): ByteBuffer {
    val srcMat = Mat(src.height, src.width, CvType.CV_8UC4)
    Utils.bitmapToMat(src, srcMat)
    Imgproc.cvtColor(srcMat, rgbMat, Imgproc.COLOR_RGBA2RGB)
    val scale = minOf(targetW.toDouble() / w, targetH.toDouble() / h)
    Imgproc.resize(rgbMat, scaled, Size(newW, newH))
    Core.copyMakeBorder(scaled, dst, padT, padB, padL, padR, 
                        Core.BORDER_CONSTANT, Scalar(114.0))
    val r = (pixel[0] & 0xFF) / 255.0f
    val rn = (r - 0.485f) / 0.229f
    buf.putFloat(rn)
    return buf
}
```

#### Inference

```kotlin
fun classify(image: Bitmap): String {
    val inputBuffer = preprocessWithOpenCV(image)
    runBlocking {
        scope.launch {
            ensureInterpreter()
            val out2d = Array(1) { FloatArray(outputElements) }
            interpreter!!.run(inputBuffer, out2d)
            probs = out2d[0]
        }.join()
    }
    val bestIdx = probs.indices.maxByOrNull { probs[it] } ?: 0
    val name = labels?.getOrNull(bestIdx) ?: "class #$bestIdx"
    return "$name — conf=${"%.2f".format(probs[bestIdx])}"
}
```

---

### 3. `MainActivity.kt`

```kotlin
@Composable
fun ClassificationScreen(modifier: Modifier, bitmap: Bitmap?) {
    var classificationResult by remember { mutableStateOf("...") }
    var isLoading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    
    Column {
        Image(bitmap = bitmap?.asImageBitmap(), ...)
        Button(
            onClick = {
                isLoading = true
                scope.launch {
                    val result = withContext(Dispatchers.Default) {
                        ImageClassifier.classify(bitmap)
                    }
                    classificationResult = result
                    isLoading = false
                }
            }
        ) {
            Text("Clasificar Imagen")
        }
        Card {
            Text(classificationResult)
        }
    }
}
```

---

### 4. `AppAssets.kt`

```kotlin
object AppAssets {
    fun getAssetPath(assetName: String): String {
        val targetFile = File(applicationContext.cacheDir, assetName)
        if (targetFile.exists()) return targetFile.absolutePath
        synchronized(assetName.intern()) {
            applicationContext.assets.open(assetName).use { input ->
                targetFile.outputStream().use { output ->
                    input.copyTo(output)
                    output.fd.sync()
                }
            }
        }
        return targetFile.absolutePath
    }
}
```

---

### 5. `AppLogger.kt`

```kotlin
object AppLogger {
    fun init(
        application: Application,
        isDebug: Boolean,
        prefix: String,
        honorSystemProperties: Boolean
    ) {
        this.enabled = true
        this.minLevel = if (isDebug) Log.DEBUG else Log.ERROR
        this.tagPrefix = prefix
    }
    
    fun formatTag(component: String): String {
        val fullTag = "$tagPrefix-$component"
        return fullTag.take(MAX_TAG_LENGTH)
    }
}

inline fun logI(tag: String, message: () -> String) {
    if (shouldLog(Log.INFO, tag)) Log.i(tag, message())
}
```

---

## 🧠 How It Works

```
[User taps button]
   ↓
[MainActivity.ClassificationScreen]
   ↓
[ImageClassifier.classify(bitmap)]
   ↓
┌────────────────────────────────┐
│  1. Preprocessing (OpenCV)     │
│     - RGBA → RGB               │
│     - Resize + Letterbox       │
│     - ImageNet normalization   │
└────────────────────────────────┘
   ↓
┌────────────────────────────────┐
│  2. Inference (LiteRT)         │
│     - GPU/NNAPI acceleration   │
│     - Dedicated thread         │
│     - INT8 quantized model     │
└────────────────────────────────┘
   ↓
┌────────────────────────────────┐
│  3. Post-processing            │
│     - Argmax                   │
│     - Label mapping            │
│     - Result formatting        │
└────────────────────────────────┘
   ↓
[Render result in UI]
```

---

## ⚡ Optimizations

### 1. Hardware Acceleration

```kotlin
if (CompatibilityList().isDelegateSupportedOnThisDevice) {
    val gpuOpts = compat.bestOptionsForThisDevice.apply {
        setInferencePreference(INFERENCE_PREFERENCE_SUSTAINED_SPEED)
        isPrecisionLossAllowed = true
        setSerializationParams(cacheDir, modelHash)
    }
    options.addDelegateFactory(GpuDelegateFactory(gpuOpts))
} else {
    options.addDelegate(NnApiDelegate())
}
```

### 4. Memory Management

```kotlin
override fun onLowMemory() {
    ImageClassifier.close()
}
override fun onTrimMemory(level: Int) {
    if (level >= TRIM_MEMORY_UI_HIDDEN) {
        ImageClassifier.close()
    }
}
```

---

## ⚙️ Configuration

### Switch the Model

```kotlin
enum class ModelAssets(val fileName: String) {
    CLASSIFIER("tu_modelo.tflite")
}
```

### Adjust Normalization

```kotlin
val rn = (pixel[0] & 0xFF) / 255.0f
buf.putFloat(rn)
```

### Configure Logging

```kotlin
AppLogger.init(
    application = this,
    isDebug = BuildConfig.DEBUG,
    minLevel = Log.VERBOSE,
    prefix = "MiApp",
    honorSystemProperties = false
)
```

---

## 🎮 Usage

### Load Custom Image

```kotlin
val launcher = rememberLauncherForActivityResult(
    ActivityResultContracts.GetContent()
) { uri ->
    uri?.let {
        val bitmap = if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, it))
        } else {
            MediaStore.Images.Media.getBitmap(contentResolver, it)
        }
    }
}

Button(onClick = { launcher.launch("image/*") }) {
    Text("Seleccionar Imagen")
}
```

---

## 🛠 Technologies

| Technology | Version | Purpose |
|------------|---------|---------|
| **Kotlin** | 2.0.21 | Primary language |
| **Jetpack Compose** | BOM 2024.09.00 | Declarative UI |
| **LiteRT** | 1.4.0 | Inference engine |
| **OpenCV** | 4.12.0 | Image preprocessing |
| **Coroutines** | 2.6.1 | Asynchrony |
| **Material 3** | Latest | Design system |

---

## 🐛 Troubleshooting

### Error: “OpenCV not initialized”

```kotlin
companion object {
    init {
        if (!OpenCVLoader.initLocal()) {
            throw RuntimeException("Failed to load OpenCV")
        }
    }
}
```

### Error: “GPU delegate failed”

Automatically falls back to NNAPI/CPU.

---

## 📝 License

Educational demo. See:
- [LiteRT/TensorFlow Lite](https://github.com/tensorflow/tensorflow/blob/master/LICENSE)
- [OpenCV](https://opencv.org/license/)

---

## 👤 Author

**Jorge O.**  
GitHub: [@JorgeO3](https://github.com/JorgeO3)

---

## 📚 References

- [LiteRT Documentation](https://ai.google.dev/edge/litert)
- [TensorFlow Lite Guide](https://www.tensorflow.org/lite/guide)
- [Jetpack Compose](https://developer.android.com/jetpack/compose)
- [OpenCV Android](https://opencv.org/android/)
- [GPU Delegate](https://www.tensorflow.org/lite/performance/gpu)
