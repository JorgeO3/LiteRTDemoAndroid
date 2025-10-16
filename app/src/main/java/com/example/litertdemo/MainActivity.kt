package com.example.litertdemo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.litertdemo.core.AppAssets
import com.example.litertdemo.core.ImageAssets
import com.example.litertdemo.logic.ImageClassifier
import com.example.litertdemo.ui.theme.LiteRTDemoTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            LiteRTDemoTheme {
                val imagePath = AppAssets.getAssetPath(ImageAssets.TEST_IMAGE.fileName)
                val bitmap = remember(imagePath) { BitmapFactory.decodeFile(imagePath) }

                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    ClassificationScreen(
                        modifier = Modifier.padding(innerPadding),
                        bitmap = bitmap
                    )
                }
            }
        }
    }
}

@Composable
fun ClassificationScreen(
    modifier: Modifier = Modifier,
    bitmap: Bitmap?
) {
    var classificationResult by remember { mutableStateOf("Press the button to infer") }
    var isLoading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        val imageBitmap = remember(bitmap) { bitmap?.asImageBitmap() }
        imageBitmap?.let {
            Image(
                bitmap = it,
                contentDescription = "Image to classify",
                modifier = Modifier.size(200.dp)
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        Button(
            onClick = {
                bitmap?.let { bmp ->
                    isLoading = true
                    errorText = null
                    classificationResult = "Processing…"

                    scope.launch {
                        try {
                            val result = withContext(Dispatchers.Default) {
                                ImageClassifier.classify(bmp)
                            }
                            classificationResult = result
                        } catch (t: Throwable) {
                            errorText = t.message ?: "Unknown error"
                            classificationResult = "An error occurred"
                        } finally {
                            isLoading = false
                        }
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            enabled = bitmap != null && !isLoading
        ) {
            Text(
                if (isLoading) "Classifying…" else "Classify Image",
                style = MaterialTheme.typography.titleMedium
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        if (isLoading) {
            CircularProgressIndicator()
            Spacer(Modifier.height(16.dp))
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
        ) {
            Text(
                text = classificationResult,
                modifier = Modifier
                    .padding(16.dp)
                    .fillMaxWidth(),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
        }

        errorText?.let { msg ->
            Spacer(Modifier.height(12.dp))
            Text(
                text = msg,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Preview(showBackground = true, name = "Light Mode")
@Composable
fun ClassificationScreenPreview() {
    LiteRTDemoTheme {
        val placeholderBitmap = BitmapFactory.decodeResource(
            LocalContext.current.resources,
            R.drawable.ic_launcher_background
        )
        ClassificationScreen(bitmap = placeholderBitmap)
    }
}

@Preview(showBackground = true, name = "Dark Mode")
@Composable
fun ClassificationScreenDarkPreview() {
    LiteRTDemoTheme(darkTheme = true) {
        val placeholderBitmap = BitmapFactory.decodeResource(
            LocalContext.current.resources,
            R.drawable.ic_launcher_background
        )
        ClassificationScreen(bitmap = placeholderBitmap)
    }
}
