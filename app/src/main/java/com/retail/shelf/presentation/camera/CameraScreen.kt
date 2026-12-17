package com.retail.shelf.presentation.camera

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import android.view.Display
import android.view.KeyEvent
import android.view.Surface
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import com.retail.shelf.data.media.ShortsRecordService
import com.retail.shelf.data.media.ShortsRecorderState
import com.retail.shelf.data.vision.OutfitScanner
import com.retail.shelf.data.vision.PriceHistoryStore
import com.retail.shelf.domain.game.MissionPhase
import com.retail.shelf.domain.game.MissionState
import com.retail.shelf.domain.manager.CameraFxMode
import com.retail.shelf.domain.manager.DetectorBackend
import com.retail.shelf.domain.manager.DisplayMode
import com.retail.shelf.domain.manager.GlassesCalibration
import com.retail.shelf.domain.manager.PowerProfile
import com.retail.shelf.domain.manager.SettingsManager
import com.retail.shelf.domain.manager.TargetManager
import com.retail.shelf.domain.manager.ThermalPolicy
import com.retail.shelf.domain.model.VisionMode
import com.retail.shelf.presentation.theme.T2ChamferCard
import com.retail.shelf.presentation.theme.T2ChamferMedium
import com.retail.shelf.presentation.theme.T2ChamferSmall
import com.retail.shelf.presentation.theme.T2Colors
import com.retail.shelf.presentation.theme.T2Font
import com.retail.shelf.presentation.theme.T2SectionHeader
import com.retail.shelf.presentation.theme.T2SegmentedToggle
import com.retail.shelf.presentation.theme.T2TacticalButton
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CameraScreen(
    viewModel: CameraViewModel = hiltViewModel(),
    onNavigateToList: () -> Unit = {},
    onMissionFinished: () -> Unit = {},
    onExitApp: () -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val configuration = LocalConfiguration.current
    val displayMode = SettingsManager.displayMode
    val visionMode = SettingsManager.visionMode
    val calibration = SettingsManager.calibration
    val effectiveProfile = SettingsManager.effectivePowerProfile
    val cameraFxMode = SettingsManager.cameraFxMode
    val cvTelemetryEnabled = SettingsManager.isCvTelemetryEnabled
    val showCameraDuringCalibration = SettingsManager.showCameraDuringGlassesCalibration
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val showCameraPreview = displayMode == DisplayMode.PHONE_PASSTHROUGH || showCameraDuringCalibration

    val visionFrame by viewModel.visionResult.collectAsState()
    val thermalLevel by viewModel.thermalLevel.collectAsState()
    val zoomRatio by viewModel.zoomRatio.collectAsState()
    val missionState by viewModel.missionState.collectAsState()
    val ariadneState by viewModel.ariadneState.collectAsState()
    val isScanning by viewModel.isScanning.collectAsState()
    val scanCard by viewModel.scanCard.collectAsState()
    val shelfFoundCards by viewModel.shelfFoundCards.collectAsState()
    val pinnedCompareItem by viewModel.pinnedCompareItem.collectAsState()
    val shelfComparison by viewModel.shelfComparison.collectAsState()
    val outfitReport by viewModel.outfitReport.collectAsState()
    val selectedTrackId by viewModel.selectedTrackId.collectAsState()
    val statusBanner by viewModel.statusBanner.collectAsState()
    val isListening by viewModel.voiceInputManager.isListening.collectAsState()
    val isTorchEnabled by viewModel.isTorchEnabled.collectAsState()
    val recState by ShortsRecorderState.state.collectAsState()

    var showVisorPanel by remember { mutableStateOf(false) }

    LaunchedEffect(missionState.phase) {
        if (missionState.phase == MissionPhase.FINISHED && missionState.summary != null) {
            onMissionFinished()
        }
    }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
        )
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted -> hasCameraPermission = granted },
    )
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            hasAudioPermission = granted
            if (granted) viewModel.toggleVoiceCommand()
        },
    )
    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK && res.data != null) {
            val dm = context.resources.displayMetrics
            val svcIntent = Intent(context, ShortsRecordService::class.java).apply {
                action = ShortsRecordService.ACTION_START
                putExtra(ShortsRecordService.EXTRA_RESULT_CODE, res.resultCode)
                putExtra(ShortsRecordService.EXTRA_RESULT_DATA, res.data)
                putExtra(ShortsRecordService.EXTRA_WIDTH, dm.widthPixels)
                putExtra(ShortsRecordService.EXTRA_HEIGHT, dm.heightPixels)
                putExtra(ShortsRecordService.EXTRA_DPI, dm.densityDpi)
                putExtra(ShortsRecordService.EXTRA_WITH_AUDIO, hasAudioPermission)
            }
            ContextCompat.startForegroundService(context, svcIntent)
        }
    }
    val onToggleShortsRecord: () -> Unit = {
        if (recState.isRecording) {
            context.startService(
                Intent(context, ShortsRecordService::class.java).apply {
                    action = ShortsRecordService.ACTION_STOP
                },
            )
        } else {
            ShortsRecorderState.clearError()
            val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjectionLauncher.launch(mpm.createScreenCaptureIntent())
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(statusBanner) {
        if (statusBanner != null) {
            delay(2600L)
            viewModel.clearStatusBanner()
        }
    }

    if (!hasCameraPermission) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(T2Colors.Black)
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "ВИЗОР ОФЛАЙН // НЕТ ДОСТУПА К КАМЕРЕ",
                    color = T2Colors.RedBright,
                    fontFamily = T2Font,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                )
                Spacer(modifier = Modifier.height(18.dp))
                T2TacticalButton(
                    text = "ВКЛЮЧИТЬ СЕНСОР",
                    isPrimary = true,
                    onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                )
                Spacer(modifier = Modifier.height(10.dp))
                TextButton(
                    onClick = {
                        val settingsIntent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        )
                        context.startActivity(settingsIntent)
                    },
                ) {
                    Text(
                        text = "ОТКРЫТЬ НАСТРОЙКИ СИСТЕМЫ",
                        color = T2Colors.TextSecondary,
                        fontFamily = T2Font,
                        fontSize = 11.sp,
                    )
                }
            }
        }
        return
    }

    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    val displayRotation = remember(configuration, previewViewRef) {
        val dm = context.applicationContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        previewViewRef?.display?.rotation
            ?: dm?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation
            ?: Surface.ROTATION_0
    }

    LaunchedEffect(displayMode, showCameraPreview, previewViewRef, lifecycleOwner, displayRotation, effectiveProfile) {
        if (!showCameraPreview) {
            viewModel.startCamera(
                lifecycleOwner = lifecycleOwner,
                previewView = null,
                displayMode = DisplayMode.GLASSES_SEETHROUGH,
                displayRotation = displayRotation,
                forcePreview = false,
            )
        } else if (previewViewRef != null) {
            viewModel.startCamera(
                lifecycleOwner = lifecycleOwner,
                previewView = previewViewRef,
                displayMode = displayMode,
                displayRotation = displayRotation,
                forcePreview = (displayMode == DisplayMode.GLASSES_SEETHROUGH),
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.stopSensorsAndCamera()
        }
    }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    val matchedTargetIds = remember(visionFrame) {
        visionFrame?.trackedItems?.mapNotNull { it.matchedTarget?.id }?.toSet().orEmpty()
    }

    val glassSurface = if (displayMode == DisplayMode.GLASSES_SEETHROUGH) {
        T2Colors.GlassGlasses
    } else {
        T2Colors.GlassDark
    }
    val isExtraction = missionState.phase == MissionPhase.EXTRACTION

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(T2Colors.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyUp) {
                    when (keyEvent.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_SPACE -> {
                            viewModel.performCenterAction()
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            onNavigateToList()
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            viewModel.toggleDisplayMode()
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            },
    ) {
        // 1. Camera background (Phone pass-through OR pure #000000 transparent waveguides)
        if (showCameraPreview) {
            val useCompatiblePreview = displayMode == DisplayMode.PHONE_PASSTHROUGH && cameraFxMode != CameraFxMode.NORMAL
            key(useCompatiblePreview) {
                AndroidView(
                    factory = { ctx ->
                        PreviewView(ctx).apply {
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                            implementationMode = if (useCompatiblePreview) {
                                PreviewView.ImplementationMode.COMPATIBLE
                            } else {
                                PreviewView.ImplementationMode.PERFORMANCE
                            }
                            previewViewRef = this
                        }
                    },
                    update = { pv ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            val fx = if (displayMode == DisplayMode.PHONE_PASSTHROUGH) {
                                TerminatorCameraFx.createCameraRenderEffect(cameraFxMode)
                            } else {
                                null
                            }
                            pv.setRenderEffect(fx)
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(if (displayMode == DisplayMode.GLASSES_SEETHROUGH) 0.55f else 1f),
                )
            }
        } else {
            previewViewRef = null
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(T2Colors.Black),
            )
        }

        // 2. Cinema-grade Terminator HUD + Silhouette Contour + Laser 3D Scan Mask
        val compassTopPx = with(density) { if (isLandscape) 66.dp.toPx() else 126.dp.toPx() }
        val leftCutoutPx = WindowInsets.displayCutout.getLeft(density, layoutDirection).toFloat()
        TerminatorHudOverlay(
            visionFrame = visionFrame,
            displayMode = displayMode,
            calibration = calibration,
            headMotionTracker = viewModel.headMotionTracker,
            isScanning = isScanning,
            selectedTrackId = selectedTrackId,
            topBarClearancePx = compassTopPx,
            leftEdgeClearancePx = leftCutoutPx,
            cameraFxMode = cameraFxMode,
            cvTelemetryEnabled = cvTelemetryEnabled,
            onTapItem = { item -> viewModel.onTapTrackedItem(item) },
            onTapEmpty = { tap, size -> viewModel.onTapEmptySpace(tap, size) },
            modifier = Modifier.fillMaxSize(),
        )

        // 3. Frameless Top Telemetry (hidden during Shorts Cinema Mode recording)
        if (!recState.isRecording) {
            if (isLandscape) {
                LandscapeTopOpticalBar(
                    displayMode = displayMode,
                    missionState = missionState,
                    matchedTargetIds = matchedTargetIds,
                    thermalLevel = thermalLevel,
                    effectiveProfile = effectiveProfile,
                    isTorchEnabled = isTorchEnabled,
                    glassSurface = glassSurface,
                    onSelectDisplayMode = { mode ->
                        if (SettingsManager.displayMode != mode) {
                            SettingsManager.updateDisplayMode(mode)
                        }
                    },
                    onOpenVisorSettings = { showVisorPanel = !showVisorPanel },
                    onToggleTorch = { viewModel.toggleTorch() },
                    onStartRecord = onToggleShortsRecord,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .displayCutoutPadding()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
            } else {
                TopOpticalBar(
                    displayMode = displayMode,
                    missionState = missionState,
                    matchedTargetIds = matchedTargetIds,
                    thermalLevel = thermalLevel,
                    effectiveProfile = effectiveProfile,
                    isTorchEnabled = isTorchEnabled,
                    glassSurface = glassSurface,
                    onSelectDisplayMode = { mode ->
                        if (SettingsManager.displayMode != mode) {
                            SettingsManager.updateDisplayMode(mode)
                        }
                    },
                    onOpenVisorSettings = { showVisorPanel = !showVisorPanel },
                    onToggleTorch = { viewModel.toggleTorch() },
                    onStartRecord = onToggleShortsRecord,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        } else {
            // Cinema Mode Recording Pill (top-right) + T-800 Vision Watermark (bottom-left)
            val recPulse by rememberInfiniteTransition(label = "rec_pulse").animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(650, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "rec_alpha",
            )
            Surface(
                color = T2Colors.SurfaceCard.copy(alpha = 0.85f),
                shape = T2ChamferSmall,
                border = BorderStroke(1.dp, T2Colors.RedBright),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .displayCutoutPadding()
                    .padding(top = 12.dp, end = 14.dp)
                    .clickable { onToggleShortsRecord() },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .alpha(recPulse)
                            .clip(CircleShape)
                            .background(T2Colors.RedBright),
                    )
                    Text(
                        text = "REC %02d:%02d / 01:00 · СТОП".format(recState.elapsedSec / 60, recState.elapsedSec % 60),
                        color = T2Colors.RedCore,
                        fontFamily = T2Font,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        letterSpacing = 0.9.sp,
                    )
                }
            }

            Text(
                text = "К-800 ВИЗОР // МНЕ НУЖНА ТВОЯ ОДЕЖДА",
                color = T2Colors.RedCore.copy(alpha = 0.65f),
                fontFamily = T2Font,
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp,
                letterSpacing = 1.2.sp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .displayCutoutPadding()
                    .padding(start = 14.dp, bottom = 12.dp),
            )
        }

        // 4. Quick Visor Config / Glasses Calibration Overlay
        AnimatedVisibility(
            visible = showVisorPanel && !recState.isRecording,
            enter = fadeIn() + slideInVertically { -it / 4 },
            exit = fadeOut() + slideOutVertically { -it / 4 },
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 20.dp),
        ) {
            VisorSettingsOverlay(
                displayMode = displayMode,
                visionMode = visionMode,
                calibration = calibration,
                zoomRatio = zoomRatio,
                isLandscape = isLandscape,
                onSelectVisionMode = { viewModel.setVisionMode(it) },
                onToggleZoom = { viewModel.toggleZoom() },
                onUpdateCalibration = { SettingsManager.updateCalibration(it) },
                onResetCalibration = { SettingsManager.resetCalibration() },
                onExitApp = onExitApp,
                onClose = { showVisorPanel = false },
            )
        }

        // 5. Sleek Status Notification Pill (includes Shorts errors)
        val effectiveBanner = recState.errorMessage ?: statusBanner
        AnimatedVisibility(
            visible = effectiveBanner != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = if (isLandscape) 92.dp else 148.dp),
        ) {
            effectiveBanner?.let { banner ->
                Surface(
                    color = glassSurface,
                    border = BorderStroke(0.9.dp, T2Colors.RedBright),
                    shape = T2ChamferSmall,
                    modifier = Modifier.clickable {
                        ShortsRecorderState.clearError()
                        viewModel.clearStatusBanner()
                    },
                ) {
                    Text(
                        text = banner.uppercase(),
                        color = T2Colors.RedCore,
                        fontFamily = T2Font,
                        fontSize = 11.sp,
                        letterSpacing = 1.1.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // 6. Ariadne Mini-Map + Guidance Strip + Product Card + Optical Dock
        val relativeBearing = ((ariadneState.targetBearingDeg - ariadneState.currentHeadingDeg) % 360f + 360f) % 360f
        if (isLandscape) {
            if (!recState.isRecording) {
                // Right Ergonomic Action Rail
                LandscapeRightOpticalRail(
                    isScanning = isScanning,
                    isListening = isListening,
                    pendingCount = TargetManager.targets.size,
                    surfaceColor = glassSurface,
                    onOpenList = onNavigateToList,
                    onAiScan = { viewModel.performCenterAction() },
                    onVoice = {
                        if (hasAudioPermission) {
                            viewModel.toggleVoiceCommand()
                        } else {
                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .navigationBarsPadding()
                        .displayCutoutPadding()
                        .padding(end = 12.dp),
                )

                // Bottom-Left Ariadne Mini-Map + Extraction / Finish control
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .navigationBarsPadding()
                        .displayCutoutPadding()
                        .padding(start = 12.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AriadneMiniMap(
                        ariadneState = ariadneState,
                        isExtractionMode = isExtraction,
                        surfaceColor = glassSurface,
                        compact = true,
                    )
                    if (isExtraction) {
                        T2TacticalButton(
                            text = "ВЫХОД",
                            isPrimary = true,
                            onClick = { viewModel.completeExtraction() },
                            leadingIcon = {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(14.dp))
                            },
                        )
                    } else if (missionState.acquiredCount > 0) {
                        T2TacticalButton(
                            text = "ФИНИШ",
                            isPrimary = false,
                            onClick = { viewModel.abortMissionEarly() },
                        )
                    }
                }
            }

            // Bottom-Center Floating Card + Compact Guidance Strip
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(start = 110.dp, end = 98.dp, bottom = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (!recState.isRecording && recState.lastSavedUri != null) {
                    ShortsReadyCard(
                        durationSec = recState.lastDurationSec,
                        surfaceColor = glassSurface,
                        onShare = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "video/mp4"
                                putExtra(Intent.EXTRA_STREAM, recState.lastSavedUri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(share, "Поделиться T2 Shorts"))
                        },
                        onDismiss = { ShortsRecorderState.clearLastResult() },
                        modifier = Modifier
                            .widthIn(max = 380.dp)
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                    )
                }
                AnimatedVisibility(
                    visible = outfitReport != null,
                    enter = fadeIn() + slideInVertically { it / 3 },
                    exit = fadeOut() + slideOutVertically { it / 3 },
                ) {
                    outfitReport?.let { report ->
                        OutfitScanCard(
                            report = report,
                            surfaceColor = glassSurface,
                            onDismiss = { viewModel.clearOutfitReport() },
                            modifier = Modifier
                                .widthIn(max = 380.dp)
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                        )
                    }
                }

                if (shelfFoundCards.size >= 2) {
                    ShelfMultiTargetStrip(
                        cards = shelfFoundCards,
                        selectedCard = scanCard,
                        surfaceColor = glassSurface,
                        onSelect = { viewModel.selectShelfCard(it) },
                        modifier = Modifier
                            .widthIn(max = 380.dp)
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                    )
                }

                if (pinnedCompareItem != null) {
                    ShelfComparisonBanner(
                        pinned = pinnedCompareItem!!,
                        result = shelfComparison,
                        surfaceColor = glassSurface,
                        onClear = { viewModel.clearComparison() },
                        modifier = Modifier
                            .widthIn(max = 380.dp)
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                    )
                }

                AnimatedVisibility(
                    visible = scanCard != null,
                    enter = fadeIn() + slideInVertically { it / 3 },
                    exit = fadeOut() + slideOutVertically { it / 3 },
                ) {
                    scanCard?.let { card ->
                        ProductScanCard(
                            card = card,
                            surfaceColor = glassSurface,
                            onAcquire = { target -> viewModel.acquireTarget(target, card.price) },
                            onAddToList = { viewModel.addScannedProductToList(card) },
                            onCompare = { viewModel.pinCardForComparison(card) },
                            onDismiss = { viewModel.clearScanCard() },
                            modifier = Modifier
                                .widthIn(max = 380.dp)
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                        )
                    }
                }

                Surface(
                    color = glassSurface,
                    shape = T2ChamferSmall,
                    border = BorderStroke(
                        0.8.dp,
                        if (isExtraction || ariadneState.revisitWarning) T2Colors.RedBright else T2Colors.RedHairline,
                    ),
                    modifier = Modifier.widthIn(max = 380.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Navigation,
                            contentDescription = null,
                            tint = if (isExtraction) T2Colors.RedCore else T2Colors.RedBright,
                            modifier = Modifier
                                .size(13.dp)
                                .rotate(relativeBearing),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (ariadneState.revisitWarning) {
                                "ПОВТОР СЕКТОРА — ОТДЕЛ ПРОВЕРЕН"
                            } else {
                                ariadneState.guidanceText
                            },
                            color = if (isExtraction) T2Colors.RedCore else T2Colors.TextPrimary,
                            fontFamily = T2Font,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            letterSpacing = 0.6.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (!recState.isRecording) {
                    // Ariadne Mini-Map & Extraction Finish Action Row
                    Row(
                        modifier = Modifier
                            .widthIn(max = 460.dp)
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        AriadneMiniMap(
                            ariadneState = ariadneState,
                            isExtractionMode = isExtraction,
                            surfaceColor = glassSurface,
                        )

                        if (isExtraction) {
                            T2TacticalButton(
                                text = "ВЫХОД ПРОЙДЕН",
                                isPrimary = true,
                                onClick = { viewModel.completeExtraction() },
                                leadingIcon = {
                                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp))
                                },
                            )
                        } else if (missionState.acquiredCount > 0) {
                            T2TacticalButton(
                                text = "ЗАВЕРШИТЬ",
                                isPrimary = false,
                                onClick = { viewModel.abortMissionEarly() },
                            )
                        }
                    }
                }

                if (!recState.isRecording && recState.lastSavedUri != null) {
                    ShortsReadyCard(
                        durationSec = recState.lastDurationSec,
                        surfaceColor = glassSurface,
                        onShare = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "video/mp4"
                                putExtra(Intent.EXTRA_STREAM, recState.lastSavedUri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(share, "Поделиться T2 Shorts"))
                        },
                        onDismiss = { ShortsRecorderState.clearLastResult() },
                        modifier = Modifier
                            .widthIn(max = 460.dp)
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                    )
                }

                // Semantic Department / Ariadne Guidance Strip
                Surface(
                    color = glassSurface,
                    shape = T2ChamferSmall,
                    border = BorderStroke(
                        0.8.dp,
                        if (isExtraction || ariadneState.revisitWarning) T2Colors.RedBright else T2Colors.RedHairline,
                    ),
                    modifier = Modifier
                        .widthIn(max = 460.dp)
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Navigation,
                            contentDescription = null,
                            tint = if (isExtraction) T2Colors.RedCore else T2Colors.RedBright,
                            modifier = Modifier
                                .size(14.dp)
                                .rotate(relativeBearing),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (ariadneState.revisitWarning) {
                                "ПОВТОР СЕКТОРА — ЭТОТ ОТДЕЛ УЖЕ ПРОВЕРЕН"
                            } else {
                                ariadneState.guidanceText
                            },
                            color = if (isExtraction) T2Colors.RedCore else T2Colors.TextPrimary,
                            fontFamily = T2Font,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            letterSpacing = 0.7.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                AnimatedVisibility(
                    visible = outfitReport != null,
                    enter = fadeIn() + slideInVertically { it / 3 },
                    exit = fadeOut() + slideOutVertically { it / 3 },
                ) {
                    outfitReport?.let { report ->
                        OutfitScanCard(
                            report = report,
                            surfaceColor = glassSurface,
                            onDismiss = { viewModel.clearOutfitReport() },
                            modifier = Modifier
                                .widthIn(max = 460.dp)
                                .fillMaxWidth()
                                .padding(bottom = 10.dp),
                        )
                    }
                }

                if (shelfFoundCards.size >= 2) {
                    ShelfMultiTargetStrip(
                        cards = shelfFoundCards,
                        selectedCard = scanCard,
                        surfaceColor = glassSurface,
                        onSelect = { viewModel.selectShelfCard(it) },
                        modifier = Modifier
                            .widthIn(max = 460.dp)
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                    )
                }

                if (pinnedCompareItem != null) {
                    ShelfComparisonBanner(
                        pinned = pinnedCompareItem!!,
                        result = shelfComparison,
                        surfaceColor = glassSurface,
                        onClear = { viewModel.clearComparison() },
                        modifier = Modifier
                            .widthIn(max = 460.dp)
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                    )
                }

                AnimatedVisibility(
                    visible = scanCard != null,
                    enter = fadeIn() + slideInVertically { it / 3 },
                    exit = fadeOut() + slideOutVertically { it / 3 },
                ) {
                    scanCard?.let { card ->
                        ProductScanCard(
                            card = card,
                            surfaceColor = glassSurface,
                            onAcquire = { target -> viewModel.acquireTarget(target, card.price) },
                            onAddToList = { viewModel.addScannedProductToList(card) },
                            onCompare = { viewModel.pinCardForComparison(card) },
                            onDismiss = { viewModel.clearScanCard() },
                            modifier = Modifier
                                .widthIn(max = 460.dp)
                                .fillMaxWidth()
                                .padding(bottom = 10.dp),
                        )
                    }
                }

                if (!recState.isRecording) {
                    BottomOpticalDock(
                        isScanning = isScanning,
                        isListening = isListening,
                        pendingCount = TargetManager.targets.size,
                        surfaceColor = glassSurface,
                        onOpenList = onNavigateToList,
                        onAiScan = { viewModel.performCenterAction() },
                        onVoice = {
                            if (hasAudioPermission) {
                                viewModel.toggleVoiceCommand()
                            } else {
                                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        modifier = Modifier
                            .widthIn(max = 420.dp)
                            .fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun ShortsReadyCard(
    durationSec: Int,
    surfaceColor: Color,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = surfaceColor,
        shape = T2ChamferCard,
        border = BorderStroke(1.dp, T2Colors.RedBright),
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "ШОРТС ГОТОВ · ${durationSec}С · MOVIES/T2SHORTS",
                    color = T2Colors.RedCore,
                    fontFamily = T2Font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    letterSpacing = 1.sp,
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(22.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = T2Colors.RedBright, modifier = Modifier.size(14.dp))
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            T2TacticalButton(
                text = "ПОДЕЛИТЬСЯ В СОЦСЕТИ",
                isPrimary = true,
                onClick = onShare,
                leadingIcon = {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun LandscapeTopOpticalBar(
    displayMode: DisplayMode,
    missionState: MissionState,
    matchedTargetIds: Set<String>,
    thermalLevel: ThermalPolicy.ThermalLevel,
    effectiveProfile: PowerProfile,
    isTorchEnabled: Boolean,
    glassSurface: Color,
    onSelectDisplayMode: (DisplayMode) -> Unit,
    onOpenVisorSettings: () -> Unit,
    onToggleTorch: () -> Unit,
    onStartRecord: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var batteryPct by remember { mutableIntStateOf(100) }
    LaunchedEffect(Unit) {
        while (true) {
            val batteryStatus = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = batteryStatus?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = batteryStatus?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level >= 0 && scale > 0) {
                batteryPct = (level * 100f / scale).toInt()
            }
            delay(5000L)
        }
    }

    val targets = TargetManager.targets
    val remainingBudget = (TargetManager.totalBudget - TargetManager.spentBudget).toInt()
    val shownSec = if (missionState.difficulty.hasCountdown) missionState.remainingSeconds else missionState.elapsedSeconds
    val timerStr = "%02d:%02d".format(shownSec / 60, shownSec % 60)

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left compact rail: Telemetry + Mode toggle + Visor tune
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                color = glassSurface,
                shape = T2ChamferSmall,
                border = BorderStroke(0.8.dp, if (thermalLevel >= ThermalPolicy.ThermalLevel.HOT) T2Colors.RedBright else T2Colors.RedHairline),
            ) {
                val pwrSuffix = when {
                    thermalLevel >= ThermalPolicy.ThermalLevel.HOT -> " · ОХЛАЖД"
                    effectiveProfile == PowerProfile.ECO_GLASSES -> " · ЭКО"
                    else -> ""
                }
                Text(
                    text = "T2 // $timerStr · $batteryPct%$pwrSuffix",
                    color = if (thermalLevel >= ThermalPolicy.ThermalLevel.HOT) T2Colors.RedBright else T2Colors.RedCore,
                    fontFamily = T2Font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                )
            }
            T2SegmentedToggle(
                options = listOf(
                    DisplayMode.PHONE_PASSTHROUGH to "ТЕЛЕФОН",
                    DisplayMode.GLASSES_SEETHROUGH to "ОЧКИ",
                ),
                selected = displayMode,
                onSelect = onSelectDisplayMode,
                surfaceColor = glassSurface,
            )
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(T2ChamferSmall)
                    .background(glassSurface, T2ChamferSmall)
                    .border(0.8.dp, T2Colors.RedHairline, T2ChamferSmall)
                    .clickable { onOpenVisorSettings() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = "Настройки визора",
                    tint = T2Colors.RedBright,
                    modifier = Modifier.size(14.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(T2ChamferSmall)
                    .background(if (isTorchEnabled) T2Colors.RedSubtle else glassSurface, T2ChamferSmall)
                    .border(0.8.dp, if (isTorchEnabled) T2Colors.RedBright else T2Colors.RedHairline, T2ChamferSmall)
                    .clickable { onToggleTorch() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isTorchEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                    contentDescription = "Фонарик",
                    tint = if (isTorchEnabled) T2Colors.RedCore else T2Colors.RedBright,
                    modifier = Modifier.size(14.dp),
                )
            }
            Box(
                modifier = Modifier
                    .clip(T2ChamferSmall)
                    .background(glassSurface, T2ChamferSmall)
                    .border(0.8.dp, T2Colors.RedBright, T2ChamferSmall)
                    .clickable { onStartRecord() }
                    .padding(horizontal = 7.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Icon(
                        imageVector = Icons.Default.Videocam,
                        contentDescription = "Запись Shorts",
                        tint = T2Colors.RedBright,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = "REC",
                        color = T2Colors.RedCore,
                        fontFamily = T2Font,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp,
                    )
                }
            }
        }

        // Right compact target chips + budget
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            targets.take(2).forEach { item ->
                val isMatched = item.id in matchedTargetIds
                Surface(
                    color = if (isMatched) T2Colors.Red.copy(alpha = 0.25f) else glassSurface,
                    shape = T2ChamferSmall,
                    border = BorderStroke(0.7.dp, if (isMatched) T2Colors.RedBright else T2Colors.RedHairline),
                ) {
                    Text(
                        text = item.name.uppercase().take(12),
                        color = if (isMatched) T2Colors.RedCore else T2Colors.TextPrimary,
                        fontFamily = T2Font,
                        fontWeight = if (isMatched) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 9.sp,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                    )
                }
            }
            if (targets.size > 2) {
                Text(
                    text = "+${targets.size - 2}",
                    color = T2Colors.TextMuted,
                    fontFamily = T2Font,
                    fontSize = 9.sp,
                )
            }
            Surface(
                color = glassSurface,
                shape = T2ChamferSmall,
                border = BorderStroke(0.8.dp, if (remainingBudget < 0) T2Colors.RedBright else T2Colors.RedHairline),
            ) {
                Text(
                    text = if (SettingsManager.isBudgetEnabled) "$remainingBudget ₽" else "ЦЕЛИ ${targets.size}",
                    color = if (remainingBudget < 0) T2Colors.RedBright else T2Colors.TextSecondary,
                    fontFamily = T2Font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                )
            }
        }
    }
}

@Composable
private fun LandscapeRightOpticalRail(
    isScanning: Boolean,
    isListening: Boolean,
    pendingCount: Int,
    surfaceColor: Color,
    onOpenList: () -> Unit,
    onAiScan: () -> Unit,
    onVoice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = surfaceColor,
        shape = T2ChamferMedium,
        border = BorderStroke(0.8.dp, T2Colors.RedHairline),
        modifier = modifier.width(74.dp),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(T2ChamferSmall)
                    .background(T2Colors.SurfaceCard.copy(alpha = 0.7f), T2ChamferSmall)
                    .border(0.7.dp, T2Colors.RedHairline, T2ChamferSmall)
                    .clickable { onOpenList() }
                    .padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Список", tint = T2Colors.RedBright, modifier = Modifier.size(16.dp))
                Text(
                    text = "ЦЕЛИ $pendingCount",
                    color = T2Colors.TextPrimary,
                    fontFamily = T2Font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 8.sp,
                    maxLines = 1,
                )
            }

            HeroApertureButton(
                isScanning = isScanning,
                onClick = onAiScan,
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(T2ChamferSmall)
                    .background(
                        if (isListening) T2Colors.Red.copy(alpha = 0.28f) else T2Colors.SurfaceCard.copy(alpha = 0.7f),
                        T2ChamferSmall,
                    )
                    .border(0.7.dp, if (isListening) T2Colors.RedBright else T2Colors.RedHairline, T2ChamferSmall)
                    .clickable { onVoice() }
                    .padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    Icons.Default.Mic,
                    contentDescription = "Голос",
                    tint = if (isListening) T2Colors.RedCore else T2Colors.RedBright,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = if (isListening) "СЛУШАЮ" else "ГОЛОС",
                    color = if (isListening) T2Colors.RedCore else T2Colors.TextPrimary,
                    fontFamily = T2Font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 8.sp,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun TopOpticalBar(
    displayMode: DisplayMode,
    missionState: MissionState,
    matchedTargetIds: Set<String>,
    thermalLevel: ThermalPolicy.ThermalLevel,
    effectiveProfile: PowerProfile,
    isTorchEnabled: Boolean,
    glassSurface: Color,
    onSelectDisplayMode: (DisplayMode) -> Unit,
    onOpenVisorSettings: () -> Unit,
    onToggleTorch: () -> Unit,
    onStartRecord: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var timeText by remember { mutableStateOf("") }
    var batteryPct by remember { mutableIntStateOf(100) }
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (true) {
            timeText = fmt.format(Date())
            val batteryStatus = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = batteryStatus?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = batteryStatus?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level >= 0 && scale > 0) {
                batteryPct = (level * 100f / scale).toInt()
            }
            delay(5000L)
        }
    }

    val targets = TargetManager.targets
    val remainingBudget = (TargetManager.totalBudget - TargetManager.spentBudget).toInt()
    val shownSec = if (missionState.difficulty.hasCountdown) {
        missionState.remainingSeconds
    } else {
        missionState.elapsedSeconds
    }
    val timerStr = "%02d:%02d".format(shownSec / 60, shownSec % 60)
    val isTimeLow = missionState.difficulty.hasCountdown && shownSec in 1..60

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        // Left: Frameless telemetry rail + timer + mode toggle
        Column(
            modifier = Modifier
                .drawBehind {
                    drawLine(
                        color = T2Colors.RedBright,
                        start = Offset(0f, 2.dp.toPx()),
                        end = Offset(0f, size.height - 2.dp.toPx()),
                        strokeWidth = 2.dp.toPx(),
                    )
                }
                .padding(start = 8.dp),
        ) {
            val coverPart = if (missionState.difficulty.strictCover) " · МАСК ${missionState.coverIntegrity}%" else ""
            val pwrPart = when {
                thermalLevel >= ThermalPolicy.ThermalLevel.HOT -> " · ОХЛАЖД"
                effectiveProfile == PowerProfile.ECO_GLASSES -> " · ЭКО"
                else -> ""
            }
            Text(
                text = "T2 // $timerStr$coverPart · $batteryPct%$pwrPart",
                color = if (isTimeLow || thermalLevel >= ThermalPolicy.ThermalLevel.HOT) T2Colors.RedCore else T2Colors.TextSecondary,
                fontFamily = T2Font,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                letterSpacing = 1.1.sp,
            )
            Spacer(modifier = Modifier.height(5.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                T2SegmentedToggle(
                    options = listOf(
                        DisplayMode.PHONE_PASSTHROUGH to "ТЕЛЕФОН",
                        DisplayMode.GLASSES_SEETHROUGH to "ОЧКИ",
                    ),
                    selected = displayMode,
                    onSelect = onSelectDisplayMode,
                    surfaceColor = glassSurface,
                )
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(T2ChamferSmall)
                        .background(glassSurface, T2ChamferSmall)
                        .border(0.8.dp, T2Colors.RedHairline, T2ChamferSmall)
                        .clickable { onOpenVisorSettings() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = "Настройки визора",
                        tint = T2Colors.RedBright,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(T2ChamferSmall)
                        .background(if (isTorchEnabled) T2Colors.RedSubtle else glassSurface, T2ChamferSmall)
                        .border(0.8.dp, if (isTorchEnabled) T2Colors.RedBright else T2Colors.RedHairline, T2ChamferSmall)
                        .clickable { onToggleTorch() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isTorchEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                        contentDescription = "Фонарик",
                        tint = if (isTorchEnabled) T2Colors.RedCore else T2Colors.RedBright,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(T2ChamferSmall)
                        .background(glassSurface, T2ChamferSmall)
                        .border(0.8.dp, T2Colors.RedBright, T2ChamferSmall)
                        .clickable { onStartRecord() }
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(
                            imageVector = Icons.Default.Videocam,
                            contentDescription = "Запись Shorts",
                            tint = T2Colors.RedBright,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = "REC",
                            color = T2Colors.RedCore,
                            fontFamily = T2Font,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                        )
                    }
                }
            }
        }

        // Right: Frameless Mission Target Rail
        Column(
            modifier = Modifier
                .widthIn(min = 110.dp, max = 165.dp)
                .drawBehind {
                    drawLine(
                        color = T2Colors.RedHairline,
                        start = Offset(size.width, 2.dp.toPx()),
                        end = Offset(size.width, size.height - 2.dp.toPx()),
                        strokeWidth = 1.5.dp.toPx(),
                    )
                }
                .padding(end = 8.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Text(
                text = if (SettingsManager.isBudgetEnabled) "ЛИМИТ $remainingBudget ₽" else "ЦЕЛИ ${targets.size}",
                color = if (remainingBudget < 0) T2Colors.RedBright else T2Colors.TextSecondary,
                fontFamily = T2Font,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                letterSpacing = 1.0.sp,
                maxLines = 1,
            )
            Spacer(modifier = Modifier.height(3.dp))
            if (targets.isEmpty()) {
                Text(
                    text = "К ВЫХОДУ!",
                    color = T2Colors.RedCore,
                    fontFamily = T2Font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    letterSpacing = 0.8.sp,
                )
            } else {
                targets.take(3).forEach { item ->
                    val isMatched = item.id in matchedTargetIds
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.End,
                    ) {
                        if (isMatched) {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .background(T2Colors.RedBright, CircleShape),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        Text(
                            text = item.name.uppercase(),
                            color = if (isMatched) T2Colors.RedCore else T2Colors.TextPrimary.copy(alpha = 0.82f),
                            fontFamily = T2Font,
                            fontWeight = if (isMatched) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (targets.size > 3) {
                    Text(
                        text = "+${targets.size - 3}",
                        color = T2Colors.TextMuted,
                        fontFamily = T2Font,
                        fontSize = 9.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun BottomOpticalDock(
    isScanning: Boolean,
    isListening: Boolean,
    pendingCount: Int,
    surfaceColor: Color,
    onOpenList: () -> Unit,
    onAiScan: () -> Unit,
    onVoice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = surfaceColor,
        shape = T2ChamferMedium,
        border = BorderStroke(0.8.dp, T2Colors.RedHairline),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            T2TacticalButton(
                text = "ЦЕЛИ · $pendingCount",
                onClick = onOpenList,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.List,
                        contentDescription = "Список",
                        modifier = Modifier.size(15.dp),
                    )
                },
                modifier = Modifier.weight(1f),
            )

            HeroApertureButton(
                isScanning = isScanning,
                onClick = onAiScan,
            )

            T2TacticalButton(
                text = if (isListening) "СЛУШАЮ" else "ГОЛОС",
                isActive = isListening,
                onClick = onVoice,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = "Голос",
                        modifier = Modifier.size(15.dp),
                    )
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun HeroApertureButton(
    isScanning: Boolean,
    onClick: () -> Unit,
) {
    val infinite = rememberInfiniteTransition(label = "aperture_btn")
    val spin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "spin",
    )

    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(T2Colors.SurfaceCard, CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val rOuter = size.minDimension * 0.45f
            val rInner = size.minDimension * 0.31f
            val center = Offset(size.width / 2f, size.height / 2f)

            drawCircle(
                color = T2Colors.RedHairline,
                radius = rOuter,
                center = center,
                style = Stroke(width = 1.2.dp.toPx()),
            )
            drawCircle(
                color = if (isScanning) T2Colors.RedCore else T2Colors.RedBright,
                radius = rInner,
                center = center,
                style = Stroke(width = 1.8.dp.toPx()),
            )

            if (isScanning) {
                drawArc(
                    color = T2Colors.RedCore,
                    startAngle = spin,
                    sweepAngle = 100f,
                    useCenter = false,
                    topLeft = Offset(center.x - rOuter, center.y - rOuter),
                    size = Size(rOuter * 2f, rOuter * 2f),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                )
            } else {
                val cross = 5.dp.toPx()
                drawLine(T2Colors.RedCore, Offset(center.x - cross, center.y), Offset(center.x + cross, center.y), 1.4.dp.toPx())
                drawLine(T2Colors.RedCore, Offset(center.x, center.y - cross), Offset(center.x, center.y + cross), 1.4.dp.toPx())
            }
        }
    }
}

@Composable
private fun ShelfMultiTargetStrip(
    cards: List<CameraViewModel.ScanCardUi>,
    selectedCard: CameraViewModel.ScanCardUi?,
    surfaceColor: Color,
    onSelect: (CameraViewModel.ScanCardUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = surfaceColor,
        border = BorderStroke(0.9.dp, T2Colors.RedBright),
        shape = T2ChamferSmall,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(
                text = "НА ПОЛКЕ НАЙДЕНО ${cards.size} ЦЕЛЕЙ · ВЫБЕРИТЕ:",
                color = T2Colors.RedBright,
                fontFamily = T2Font,
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp,
                letterSpacing = 1.0.sp,
            )
            Spacer(modifier = Modifier.height(5.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                cards.forEachIndexed { idx, c ->
                    val isSelected = selectedCard != null &&
                        ((c.trackId != null && c.trackId == selectedCard.trackId) ||
                            (c.matchedTarget != null && c.matchedTarget.id == selectedCard.matchedTarget?.id) ||
                            c.productName == selectedCard.productName)
                    val title = (c.matchedTarget?.name ?: c.productName).uppercase().take(14)
                    val pricePart = c.price?.takeIf { it > 0f }?.let { " · ${it.toInt()}₽" } ?: ""
                    Box(
                        modifier = Modifier
                            .clip(T2ChamferSmall)
                            .background(
                                if (isSelected) T2Colors.Red.copy(alpha = 0.30f) else T2Colors.SurfaceElevated,
                                T2ChamferSmall,
                            )
                            .border(
                                width = if (isSelected) 1.2.dp else 0.7.dp,
                                color = if (isSelected) T2Colors.RedBright else T2Colors.RedHairline,
                                shape = T2ChamferSmall,
                            )
                            .clickable { onSelect(c) }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = "#${idx + 1} $title$pricePart",
                            color = if (isSelected) T2Colors.RedCore else T2Colors.TextPrimary,
                            fontFamily = T2Font,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShelfComparisonBanner(
    pinned: PriceHistoryStore.ComparedProduct,
    result: PriceHistoryStore.ShelfComparisonResult?,
    surfaceColor: Color,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val winnerGreen = Color(0xFF8CFF9A)
    Surface(
        color = surfaceColor,
        border = BorderStroke(1.dp, if (result != null) winnerGreen.copy(alpha = 0.7f) else T2Colors.RedBright),
        shape = T2ChamferSmall,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (result == null) "СРАВНЕНИЕ ТОВАРОВ (ШАГ 1/2)" else "ВЕРДИКТ СРАВНЕНИЯ",
                    color = if (result != null) winnerGreen else T2Colors.RedBright,
                    fontFamily = T2Font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    letterSpacing = 1.1.sp,
                )
                Text(
                    text = "СБРОС ×",
                    color = T2Colors.TextMuted,
                    fontFamily = T2Font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    modifier = Modifier.clickable(onClick = onClear),
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            if (result == null) {
                val pStr = pinned.priceRub?.let { "${it.toInt()} ₽" } ?: "—"
                val uStr = pinned.unitPriceFormatted?.let { " · $it" }.orEmpty()
                Text(
                    text = "ТОВАР 1: ${pinned.name.uppercase()} ($pStr$uStr) — НАВЕДИТЕ НА ТОВАР 2",
                    color = T2Colors.TextPrimary,
                    fontFamily = T2Font,
                    fontSize = 10.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(
                    text = result.verdictRu,
                    color = winnerGreen,
                    fontFamily = T2Font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val p1 = result.first.priceRub?.let { "${it.toInt()} ₽" } ?: "—"
                val u1 = result.first.unitPriceFormatted?.let { " ($it)" }.orEmpty()
                val p2 = result.second.priceRub?.let { "${it.toInt()} ₽" } ?: "—"
                val u2 = result.second.unitPriceFormatted?.let { " ($it)" }.orEmpty()
                Text(
                    text = "1: ${result.first.name} $p1$u1  |  2: ${result.second.name} $p2$u2",
                    color = T2Colors.TextSecondary,
                    fontFamily = T2Font,
                    fontSize = 9.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun ProductScanCard(
    card: CameraViewModel.ScanCardUi,
    surfaceColor: Color,
    onAcquire: (TargetManager.TargetItem) -> Unit,
    onAddToList: () -> Unit,
    onCompare: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = surfaceColor,
        border = BorderStroke(0.9.dp, if (card.matchedTarget != null) T2Colors.RedBright else T2Colors.RedHairline),
        shape = T2ChamferCard,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .drawBehind {
                    drawLine(
                        color = T2Colors.RedBright,
                        start = Offset(0f, 12.dp.toPx()),
                        end = Offset(0f, size.height - 4.dp.toPx()),
                        strokeWidth = 3.dp.toPx(),
                    )
                }
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when {
                        card.errorMessage != null -> "СБОЙ AI-СЕНСОРА"
                        card.matchedTarget != null && card.isOfflineResult -> "ЦЕЛЬ ЗАХВАЧЕНА · ОФЛАЙН"
                        card.matchedTarget != null -> "ЦЕЛЬ ЗАХВАЧЕНА"
                        card.isOfflineResult -> "ОФЛАЙН-СКАН"
                        else -> "ОБЪЕКТ РАСПОЗНАН"
                    },
                    color = T2Colors.TextSecondary,
                    fontFamily = T2Font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    letterSpacing = 1.3.sp,
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(24.dp),
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = T2Colors.RedBright, modifier = Modifier.size(16.dp))
                }
            }

            Spacer(modifier = Modifier.height(3.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = card.productName.uppercase(),
                    color = T2Colors.RedCore,
                    fontFamily = T2Font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                val realPrice = card.price?.takeIf { it > 0f }
                val planned = card.plannedPrice?.takeIf { it > 0f }
                if (realPrice != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        color = T2Colors.Red,
                        shape = T2ChamferSmall,
                    ) {
                        Text(
                            text = "${realPrice.toInt()} ₽",
                            color = T2Colors.Black,
                            fontFamily = T2Font,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                } else if (planned != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        color = T2Colors.SurfaceElevated,
                        shape = T2ChamferSmall,
                        border = BorderStroke(0.7.dp, T2Colors.RedHairline),
                    ) {
                        Text(
                            text = "ПЛАН ~${planned.toInt()} ₽",
                            color = T2Colors.TextMuted,
                            fontFamily = T2Font,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    }
                } else if (card.errorMessage == null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        color = T2Colors.SurfaceElevated,
                        shape = T2ChamferSmall,
                        border = BorderStroke(0.7.dp, T2Colors.RedSubtle),
                    ) {
                        Text(
                            text = "БЕЗ ЦЕННИКА",
                            color = T2Colors.TextMuted,
                            fontFamily = T2Font,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            val meta = listOfNotNull(
                card.brand.takeIf { it.isNotBlank() },
                card.variant.takeIf { it.isNotBlank() },
                card.size.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    color = T2Colors.TextMuted,
                    fontFamily = T2Font,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }

            val badges = buildList {
                card.barcode?.let { add("EAN $it" to false) }
                card.unitPriceText?.let { add(it to false) }
                if (card.bestValueSavingsPct != null) {
                    add("ВЫГОДНЕЕ -${card.bestValueSavingsPct}%" to true)
                } else if (card.isShrinkflated) {
                    add("ШРИНКФЛЯЦИЯ" to true)
                }
                card.bioBadge?.let { add(it to false) }
            }
            if (badges.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    badges.take(3).forEach { (label, highlight) ->
                        Box(
                            modifier = Modifier
                                .background(
                                    if (highlight) T2Colors.Red.copy(alpha = 0.25f) else T2Colors.SurfaceElevated,
                                    T2ChamferSmall,
                                )
                                .border(
                                    0.7.dp,
                                    if (highlight) T2Colors.RedBright else T2Colors.RedHairline,
                                    T2ChamferSmall,
                                )
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = label,
                                color = if (highlight) T2Colors.RedCore else T2Colors.TextSecondary,
                                fontFamily = T2Font,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            card.priceHistoryBadge?.let { histBadge ->
                Spacer(modifier = Modifier.height(6.dp))
                val goodBg = if (card.isPriceFavorable) Color(0xFF1A3A20) else T2Colors.Red.copy(alpha = 0.24f)
                val goodBorder = if (card.isPriceFavorable) Color(0xFF8CFF9A) else T2Colors.RedBright
                Text(
                    text = histBadge,
                    color = if (card.isPriceFavorable) Color(0xFF8CFF9A) else T2Colors.RedCore,
                    fontFamily = T2Font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(goodBg, T2ChamferSmall)
                        .border(0.7.dp, goodBorder, T2ChamferSmall)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }

            card.errorMessage?.let { err ->
                Text(
                    text = err,
                    color = T2Colors.TextSecondary,
                    fontFamily = T2Font,
                    fontSize = 11.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            if (card.matchedTarget != null || card.errorMessage == null) {
                Spacer(modifier = Modifier.height(8.dp))
                val canCompare = card.price != null && card.price > 0f && card.errorMessage == null
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (card.matchedTarget != null) {
                        T2TacticalButton(
                            text = "В КОРЗИНУ",
                            isPrimary = true,
                            onClick = { onAcquire(card.matchedTarget) },
                            leadingIcon = {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp))
                            },
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        T2TacticalButton(
                            text = "+ В СПИСОК",
                            isPrimary = false,
                            onClick = onAddToList,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (canCompare) {
                        T2TacticalButton(
                            text = "СРАВНИТЬ",
                            isPrimary = false,
                            onClick = onCompare,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OutfitScanCard(
    report: OutfitScanner.OutfitScanReport,
    surfaceColor: Color,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = surfaceColor,
        border = BorderStroke(1.dp, T2Colors.RedBright),
        shape = T2ChamferCard,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .drawBehind {
                    drawLine(
                        color = T2Colors.RedBright,
                        start = Offset(0f, 12.dp.toPx()),
                        end = Offset(0f, size.height - 4.dp.toPx()),
                        strokeWidth = 3.dp.toPx(),
                    )
                }
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "К-800 // СКАНЕР СТИЛЯ",
                    color = T2Colors.RedBright,
                    fontFamily = T2Font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    letterSpacing = 1.3.sp,
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = T2Colors.RedBright, modifier = Modifier.size(16.dp))
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "«${report.verdict}»",
                color = T2Colors.RedCore,
                fontFamily = T2Font,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                letterSpacing = 0.6.sp,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "КУРТКА: СОВПАДЕНИЕ ${report.jacketMatchPct}%  ·  БОТИНКИ: ${report.bootsStatus}",
                color = T2Colors.TextPrimary,
                fontFamily = T2Font,
                fontSize = 10.sp,
            )
            Text(
                text = "МОТОЦИКЛ: ${report.motorcycleStatus}",
                color = T2Colors.TextSecondary,
                fontFamily = T2Font,
                fontSize = 10.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
            Text(
                text = "УГРОЗА: ${report.threatLevel}",
                color = T2Colors.TextMuted,
                fontFamily = T2Font,
                fontSize = 9.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun VisorSettingsOverlay(
    displayMode: DisplayMode,
    visionMode: VisionMode,
    calibration: GlassesCalibration,
    zoomRatio: Float,
    isLandscape: Boolean,
    onSelectVisionMode: (VisionMode) -> Unit,
    onToggleZoom: () -> Unit,
    onUpdateCalibration: (GlassesCalibration) -> Unit,
    onResetCalibration: () -> Unit,
    onExitApp: () -> Unit,
    onClose: () -> Unit,
) {
    Surface(
        color = T2Colors.GlassDark,
        border = BorderStroke(1.dp, T2Colors.RedBright),
        shape = T2ChamferCard,
        modifier = Modifier
            .widthIn(max = if (isLandscape) 460.dp else 360.dp)
            .heightIn(max = if (isLandscape) 310.dp else 590.dp),
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            T2SectionHeader(title = "ПАРАМЕТРЫ ВИЗОРА")
            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "ПРОФИЛЬ ЗРЕНИЯ",
                color = T2Colors.TextMuted,
                fontFamily = T2Font,
                fontSize = 10.sp,
                letterSpacing = 1.1.sp,
            )
            Spacer(modifier = Modifier.height(6.dp))
            T2SegmentedToggle(
                options = listOf(
                    VisionMode.FULL to "3D КОНТУР",
                    VisionMode.LIGHT to "ЛЁГКИЙ",
                ),
                selected = visionMode,
                onSelect = onSelectVisionMode,
            )

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "РЕЖИМ ПИТАНИЯ",
                color = T2Colors.TextMuted,
                fontFamily = T2Font,
                fontSize = 10.sp,
                letterSpacing = 1.1.sp,
            )
            Spacer(modifier = Modifier.height(6.dp))
            T2SegmentedToggle(
                options = listOf(
                    null to "АВТО",
                    PowerProfile.ECO_GLASSES to "ЭКО",
                    PowerProfile.BALANCED to "БАЛАНС",
                    PowerProfile.PERFORMANCE to "МАКС",
                ),
                selected = SettingsManager.powerProfileOverride,
                onSelect = { SettingsManager.updatePowerProfile(it) },
            )

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "CV-ТЕЛЕМЕТРИЯ (ДАЛЬНОМЕР/АКЦИИ)",
                    color = T2Colors.TextPrimary,
                    fontFamily = T2Font,
                    fontSize = 10.sp,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = SettingsManager.isCvTelemetryEnabled,
                    onCheckedChange = { SettingsManager.updateCvTelemetryEnabled(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = T2Colors.RedCore,
                        checkedTrackColor = T2Colors.Red,
                        uncheckedTrackColor = T2Colors.SurfaceElevated,
                    ),
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "АВТО-СКАН ПОЛКИ (ПАУЗА 1С)",
                    color = T2Colors.TextPrimary,
                    fontFamily = T2Font,
                    fontSize = 10.sp,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = SettingsManager.isAutoShelfScanEnabled,
                    onCheckedChange = { SettingsManager.updateAutoShelfScanEnabled(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = T2Colors.RedCore,
                        checkedTrackColor = T2Colors.Red,
                        uncheckedTrackColor = T2Colors.SurfaceElevated,
                    ),
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "ЗАЛИВКА КОНТУРОВ ОБЪЕКТОВ",
                    color = T2Colors.TextPrimary,
                    fontFamily = T2Font,
                    fontSize = 10.sp,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = SettingsManager.isShowAllContoursEnabled,
                    onCheckedChange = { SettingsManager.updateShowAllContoursEnabled(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = T2Colors.RedCore,
                        checkedTrackColor = T2Colors.Red,
                        uncheckedTrackColor = T2Colors.SurfaceElevated,
                    ),
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "АВТО-ОПОЗНАНИЕ ОБЪЕКТОВ (AI)",
                    color = T2Colors.TextPrimary,
                    fontFamily = T2Font,
                    fontSize = 10.sp,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = SettingsManager.isAutoIdentifyEnabled,
                    onCheckedChange = { SettingsManager.updateAutoIdentifyEnabled(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = T2Colors.RedCore,
                        checkedTrackColor = T2Colors.Red,
                        uncheckedTrackColor = T2Colors.SurfaceElevated,
                    ),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "ДЕТЕКТОР",
                color = T2Colors.TextMuted,
                fontFamily = T2Font,
                fontSize = 10.sp,
                letterSpacing = 1.1.sp,
            )
            Spacer(modifier = Modifier.height(6.dp))
            T2SegmentedToggle(
                options = DetectorBackend.values().map { it to it.shortRu },
                selected = SettingsManager.detectorBackend,
                onSelect = { SettingsManager.updateDetectorBackend(it) },
            )

            if (displayMode == DisplayMode.PHONE_PASSTHROUGH) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "ОПТИКА КАМЕРЫ (GPU)",
                    color = T2Colors.TextMuted,
                    fontFamily = T2Font,
                    fontSize = 10.sp,
                    letterSpacing = 1.1.sp,
                )
                Spacer(modifier = Modifier.height(6.dp))
                T2SegmentedToggle(
                    options = CameraFxMode.entries.map { it to it.shortRu },
                    selected = SettingsManager.cameraFxMode,
                    onSelect = { SettingsManager.updateCameraFxMode(it) },
                )
                Spacer(modifier = Modifier.height(8.dp))
                T2TacticalButton(
                    text = "ОПТИЧЕСКИЙ ЗУМ: ${if (zoomRatio >= 1.8f) "2×" else "1×"}",
                    isPrimary = zoomRatio >= 1.8f,
                    onClick = onToggleZoom,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (displayMode == DisplayMode.GLASSES_SEETHROUGH) {
                Spacer(modifier = Modifier.height(14.dp))
                T2SectionHeader(title = "КАЛИБРОВКА INMO AIR 3")
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "КАМЕРА ПРИ КАЛИБРОВКЕ",
                        color = T2Colors.TextPrimary,
                        fontFamily = T2Font,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = SettingsManager.showCameraDuringGlassesCalibration,
                        onCheckedChange = { SettingsManager.showCameraDuringGlassesCalibration = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = T2Colors.RedCore,
                            checkedTrackColor = T2Colors.Red,
                            uncheckedTrackColor = T2Colors.SurfaceElevated,
                        ),
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "МАСШТАБ FOV: ${(calibration.fovCrop * 100).toInt()}%",
                    color = T2Colors.TextPrimary,
                    fontFamily = T2Font,
                    fontSize = 11.sp,
                )
                Slider(
                    value = calibration.fovCrop,
                    onValueChange = { onUpdateCalibration(calibration.copy(fovCrop = it)) },
                    valueRange = 0.25f..0.90f,
                    colors = SliderDefaults.colors(thumbColor = T2Colors.Red, activeTrackColor = T2Colors.RedBright),
                )

                Text(
                    text = "СДВИГ X: ${(calibration.offsetX * 100).toInt()}%",
                    color = T2Colors.TextPrimary,
                    fontFamily = T2Font,
                    fontSize = 11.sp,
                )
                Slider(
                    value = calibration.offsetX,
                    onValueChange = { onUpdateCalibration(calibration.copy(offsetX = it)) },
                    valueRange = -0.25f..0.25f,
                    colors = SliderDefaults.colors(thumbColor = T2Colors.Red, activeTrackColor = T2Colors.RedBright),
                )

                Text(
                    text = "СДВИГ Y: ${(calibration.offsetY * 100).toInt()}%",
                    color = T2Colors.TextPrimary,
                    fontFamily = T2Font,
                    fontSize = 11.sp,
                )
                Slider(
                    value = calibration.offsetY,
                    onValueChange = { onUpdateCalibration(calibration.copy(offsetY = it)) },
                    valueRange = -0.25f..0.25f,
                    colors = SliderDefaults.colors(thumbColor = T2Colors.Red, activeTrackColor = T2Colors.RedBright),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            T2TacticalButton(
                text = "ВЫЙТИ ИЗ ПРИЛОЖЕНИЯ",
                isPrimary = false,
                onClick = {
                    onClose()
                    onExitApp()
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (displayMode == DisplayMode.GLASSES_SEETHROUGH) {
                    TextButton(onClick = onResetCalibration) {
                        Text("СБРОС", color = T2Colors.TextMuted, fontFamily = T2Font, fontSize = 11.sp)
                    }
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }
                T2TacticalButton(
                    text = "ГОТОВО",
                    isPrimary = true,
                    onClick = onClose,
                )
            }
        }
    }
}
