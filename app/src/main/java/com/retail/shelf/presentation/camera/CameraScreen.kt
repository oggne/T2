package com.retail.shelf.presentation.camera

import android.Manifest
import android.content.pm.PackageManager
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.animation.core.*
import kotlin.math.max

@Composable
fun CameraScreen(
    viewModel: CameraViewModel = hiltViewModel(),
    onNavigateToList: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val visionFrame by viewModel.visionResult.collectAsState()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            hasCameraPermission = granted
        }
    )

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            launcher.launch(Manifest.permission.CAMERA)
        }
    }

    if (hasCameraPermission) {
        val terminatorRed = Color(0xFFFF0000)
        // 1. Camera Preview
        // We use AndroidView to embed the classic View-based PreviewView
        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        scaleType = PreviewView.ScaleType.FILL_CENTER // Critical for Aspect Fill
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    }
                },
                modifier = Modifier.fillMaxSize(),
                update = { previewView ->
                    viewModel.startCamera(lifecycleOwner, previewView)
                }
            )

            // 2. Vision Overlay
            // Draws bounding boxes over the camera feed
            // 1.b Flickering Red Screen Effect
            val infiniteTransition = rememberInfiniteTransition(label = "flicker")
            val flickerAlpha by infiniteTransition.animateFloat(
                initialValue = 0.15f,
                targetValue = 0.35f, // More visible pulse (15% to 35%)
                animationSpec = infiniteRepeatable<Float>(
                    animation = tween<Float>(800, easing = LinearEasing), // Faster pulse
                    repeatMode = RepeatMode.Reverse
                ),
                label = "alpha"
            )
            
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFFF0000).copy(alpha = flickerAlpha))
            )

            // 1.c Real Time and Battery HUD
            var currentTime by remember { mutableStateOf("") }
            var batteryLevel by remember { mutableStateOf(100) }
            
            LaunchedEffect(Unit) {
                while (true) {
                    val formatter = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
                    currentTime = formatter.format(java.util.Date())
                    
                    val batteryStatus = context.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
                    val level = batteryStatus?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
                    val scale = batteryStatus?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1) ?: -1
                    batteryLevel = if (level != -1 && scale != -1) {
                         (level * 100 / scale.toFloat()).toInt()
                    } else {
                        0
                    }
                    kotlinx.coroutines.delay(1000)
                }
            }

            Box(modifier = Modifier.fillMaxSize().padding(32.dp)) {
                // Top Left: Time
                Text(
                    text = "TIME: $currentTime",
                    color = terminatorRed,
                    fontSize = 20.sp,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .background(Color.Black.copy(alpha = 0.5f))
                        .padding(4.dp)
                )
                
                // Top Right: Battery
                Text(
                    text = "PWR: $batteryLevel%",
                    color = terminatorRed,
                    fontSize = 20.sp,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .background(Color.Black.copy(alpha = 0.5f))
                        .padding(4.dp)
                )
            }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val terminatorRed = Color(0xFFFF0000)
                
                // 1. Grid Overlay (Terminator Effect)
                val step = 50.dp.toPx()
                val gridColor = terminatorRed.copy(alpha = 0.2f)
                for (x in 0..size.width.toInt() step step.toInt()) {
                   drawLine(gridColor, Offset(x.toFloat(), 0f), Offset(x.toFloat(), size.height), 1f)
                }
                for (y in 0..size.height.toInt() step step.toInt()) {
                   drawLine(gridColor, Offset(0f, y.toFloat()), Offset(size.width, y.toFloat()), 1f)
                }

                val frame = visionFrame ?: return@Canvas
                
                val canvasWidth = size.width
                val canvasHeight = size.height
                
                // Scaling Logic (Aspect Fill)
                val srcW = frame.frameWidth.toFloat()
                val srcH = frame.frameHeight.toFloat()
                
                if (srcW > 0 && srcH > 0) {
                    val scale = max(canvasWidth / srcW, canvasHeight / srcH)
                    val scaledW = srcW * scale
                    val scaledH = srcH * scale
                    val offsetX = (canvasWidth - scaledW) / 2f
                    val offsetY = (canvasHeight - scaledH) / 2f

                    fun mapX(x: Int): Float = (x * scale) + offsetX
                    fun mapY(y: Int): Float = (y * scale) + offsetY

                    // Draw Objects (REVERTED TO GREEN BOXES as per request)
                    val paint = android.graphics.Paint().apply {
                        color = android.graphics.Color.WHITE 
                        textSize = 40f
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                    }

                    frame.objects.forEach { obj ->
                        val rect = obj.boundingBox
                        val left = mapX(rect.left)
                        val top = mapY(rect.top)
                        val right = mapX(rect.right)
                        val bottom = mapY(rect.bottom)

                        drawRect(
                            color = Color.Green, // REVERTED COLOR
                            topLeft = Offset(left, top),
                            size = Size(right - left, bottom - top),
                            style = Stroke(width = 5f)
                        )
                        
                        val label = obj.labels.firstOrNull() ?: "TARGET"
                        drawContext.canvas.nativeCanvas.drawText(label.uppercase(), left, top - 10, paint)
                    }
                    
                    // Draw Text (REVERTED TO YELLOW BOXES)
                    frame.textBlocks.forEach { text ->
                        val rect = text.boundingBox ?: return@forEach
                        val left = mapX(rect.left)
                        val top = mapY(rect.top)
                        val right = mapX(rect.right)
                        val bottom = mapY(rect.bottom)

                        drawRect(
                            color = Color.Yellow, // REVERTED COLOR
                            topLeft = Offset(left, top),
                            size = Size(right - left, bottom - top),
                            style = Stroke(width = 3f)
                        )
                    }
                }
            }
            
            // Debug Info
            Text(
                text = "FPS Throttled | Objects: ${visionFrame?.objects?.size ?: 0} | Text: ${visionFrame?.textBlocks?.size ?: 0}",
                color = Color.White,
                modifier = Modifier.fillMaxSize()
            )
            
            // Terminator colors
            val terminatorRed = Color(0xFFFF0000)
            val terminatorBlack = Color.Black

            // 2.a Static HUD Overlay (Crosshair & Corners)
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val stroke = 4.dp.toPx()
                val cornerLength = 40.dp.toPx()
                val color = terminatorRed.copy(alpha = 0.6f)

                // Corners
                // Top-Left
                drawLine(color, Offset(0f, 0f), Offset(cornerLength, 0f), stroke)
                drawLine(color, Offset(0f, 0f), Offset(0f, cornerLength), stroke)
                // Top-Right
                drawLine(color, Offset(w, 0f), Offset(w - cornerLength, 0f), stroke)
                drawLine(color, Offset(w, 0f), Offset(w, cornerLength), stroke)
                // Bottom-Left
                drawLine(color, Offset(0f, h), Offset(cornerLength, h), stroke)
                drawLine(color, Offset(0f, h), Offset(0f, h - cornerLength), stroke)
                // Bottom-Right
                drawLine(color, Offset(w, h), Offset(w - cornerLength, h), stroke)
                drawLine(color, Offset(w, h), Offset(w, h - cornerLength), stroke)

                // Crosshair
                val cx = w / 2
                val cy = h / 2
                val chSize = 10.dp.toPx()
                drawLine(color, Offset(cx - chSize, cy), Offset(cx + chSize, cy), 2f)
                drawLine(color, Offset(cx, cy - chSize), Offset(cx, cy + chSize), 2f)
            }

            // 3. AI Scan Button
            val isScanning by viewModel.isScanning.collectAsState()
            val scanResult by viewModel.scanResult.collectAsState()
            
            FloatingActionButton(
                onClick = { viewModel.performAiScan(context) },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
                containerColor = terminatorRed,
                contentColor = terminatorBlack
            ) {
               if (isScanning) {
                   CircularProgressIndicator(
                       color = terminatorBlack,
                       modifier = Modifier.size(24.dp)
                   )
               } else {
                   Icon(
                       imageVector = Icons.Default.Search, 
                       contentDescription = "AI Scan"
                   )
               }
            }

            // 4. List Button (Bottom Left)
            FloatingActionButton(
                onClick = onNavigateToList,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(16.dp),
                containerColor = terminatorRed,
                contentColor = terminatorBlack
            ) {
                Icon(
                    imageVector = Icons.Default.List,
                    contentDescription = "Shopping List"
                )
            }
            
            // Result Dialog
            if (scanResult != null) {
                AlertDialog(
                    onDismissRequest = { viewModel.clearScanResult() },
                    containerColor = terminatorBlack,
                    titleContentColor = terminatorRed,
                    textContentColor = terminatorRed,
                    title = { Text("ANALYSIS COMPLETE", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) },
                    text = { 
                        rememberScrollState().let { scroll ->
                            Text(
                                text = scanResult?.uppercase() ?: "", 
                                modifier = Modifier.verticalScroll(scroll),
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                            ) 
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = { viewModel.clearScanResult() },
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = terminatorRed)
                        ) {
                            Text("ACKNOWLEDGE", color = terminatorBlack, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        }
                    }
                )
            }
        }
    } else {
        Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "VISUAL SENSOR OFFLINE", 
                    color = Color.Red, 
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                )
                androidx.compose.foundation.layout.Spacer(modifier = Modifier.size(16.dp))
                Button(
                    onClick = { launcher.launch(Manifest.permission.CAMERA) },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color.Red)
                ) {
                    Text(text = "ENABLE SENSOR", color = Color.Black)
                }
            }
        }
    }
}
