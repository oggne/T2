package com.retail.shelf.presentation.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.view.Surface
import androidx.camera.view.PreviewView
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.retail.shelf.data.ai.AiQuickConfigCodec
import com.retail.shelf.data.ai.GeminiManager
import com.retail.shelf.data.ar.HeadMotionTracker
import com.retail.shelf.data.navigation.AriadneMapEngine
import com.retail.shelf.data.navigation.AriadneUiState
import com.retail.shelf.data.speech.TtsManager
import com.retail.shelf.data.vision.AppearanceSignature
import com.retail.shelf.data.vision.BarcodeProductRepository
import com.retail.shelf.data.vision.ContactSheetBuilder
import com.retail.shelf.data.vision.ObjectTrackerAndMatcher
import com.retail.shelf.data.vision.OutfitScanner
import com.retail.shelf.data.vision.PriceHistoryStore
import com.retail.shelf.data.vision.PriceTagParser
import com.retail.shelf.data.vision.ShelfSetOfMarkScanner
import com.retail.shelf.data.vision.ShrinkflationAndBioAnalyzer
import com.retail.shelf.data.vision.VisionAnalyzer
import com.retail.shelf.data.vision.VisionEngine
import com.retail.shelf.domain.game.CyborgQuips
import com.retail.shelf.domain.game.MissionEngine
import com.retail.shelf.domain.game.MissionPhase
import com.retail.shelf.domain.game.MissionState
import com.retail.shelf.domain.manager.DisplayMode
import com.retail.shelf.domain.manager.PowerProfile
import com.retail.shelf.domain.manager.SettingsManager
import com.retail.shelf.domain.manager.ShoppingAssistantManager
import com.retail.shelf.domain.manager.SoundManager
import com.retail.shelf.domain.manager.TargetManager
import com.retail.shelf.domain.manager.ThermalPolicy
import com.retail.shelf.domain.manager.VoiceInputManager
import com.retail.shelf.domain.model.TrackedShelfItem
import com.retail.shelf.domain.model.VisionFrameResult
import com.retail.shelf.domain.model.VisionMode
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import javax.inject.Inject
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

@HiltViewModel
class CameraViewModel @Inject constructor(
    @param:ApplicationContext private val appContext: Context,
    private val cameraManager: CameraManager,
    private val visionAnalyzer: VisionAnalyzer,
    private val visionEngine: VisionEngine,
    private val tracker: ObjectTrackerAndMatcher,
    private val barcodeRepo: BarcodeProductRepository,
    private val geminiManager: GeminiManager,
    private val ttsManager: TtsManager,
    private val soundManager: SoundManager,
    private val shoppingAssistantManager: ShoppingAssistantManager,
    private val missionEngine: MissionEngine,
    private val ariadneMapEngine: AriadneMapEngine,
    val voiceInputManager: VoiceInputManager,
    val headMotionTracker: HeadMotionTracker,
) : ViewModel() {

    data class ScanCardUi(
        val productName: String,
        val brand: String = "",
        val variant: String = "",
        val size: String = "",
        val price: Float? = null,
        val plannedPrice: Float? = null,
        val matchedTarget: TargetManager.TargetItem? = null,
        val trackId: Int? = null,
        val unitPriceText: String? = null,
        val isShrinkflated: Boolean = false,
        val bestValueSavingsPct: Int? = null,
        val bioBadge: String? = null,
        val barcode: String? = null,
        val isOfflineResult: Boolean = false,
        val errorMessage: String? = null,
        val unitPricePerBase: Float? = null,
        val baseUnit: ShrinkflationAndBioAnalyzer.BaseUnit? = null,
        val priceHistoryBadge: String? = null,
        val isPriceFavorable: Boolean = false,
    )

    val visionResult: StateFlow<VisionFrameResult?> = visionAnalyzer.visionResult
    val thermalLevel: StateFlow<ThermalPolicy.ThermalLevel> = visionAnalyzer.thermalLevel
    val missionState: StateFlow<MissionState> = missionEngine.state
    val ariadneState: StateFlow<AriadneUiState> = ariadneMapEngine.state

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scanCard = MutableStateFlow<ScanCardUi?>(null)
    val scanCard: StateFlow<ScanCardUi?> = _scanCard.asStateFlow()

    private val _selectedTrackId = MutableStateFlow<Int?>(null)
    val selectedTrackId: StateFlow<Int?> = _selectedTrackId.asStateFlow()

    private val _zoomRatio = MutableStateFlow(1.0f)
    val zoomRatio: StateFlow<Float> = _zoomRatio.asStateFlow()

    private val _isTorchEnabled = MutableStateFlow(false)
    val isTorchEnabled: StateFlow<Boolean> = _isTorchEnabled.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _outfitReport = MutableStateFlow<OutfitScanner.OutfitScanReport?>(null)
    val outfitReport: StateFlow<OutfitScanner.OutfitScanReport?> = _outfitReport.asStateFlow()

    private val _pinnedCompareItem = MutableStateFlow<PriceHistoryStore.ComparedProduct?>(null)
    val pinnedCompareItem: StateFlow<PriceHistoryStore.ComparedProduct?> = _pinnedCompareItem.asStateFlow()

    private val _shelfComparison = MutableStateFlow<PriceHistoryStore.ShelfComparisonResult?>(null)
    val shelfComparison: StateFlow<PriceHistoryStore.ShelfComparisonResult?> = _shelfComparison.asStateFlow()

    private val _shelfFoundCards = MutableStateFlow<List<ScanCardUi>>(emptyList())
    val shelfFoundCards: StateFlow<List<ScanCardUi>> = _shelfFoundCards.asStateFlow()

    private val announcedTrackIds = HashSet<Int>()
    private var playedBootSound = false
    private var lastDisplayRotation: Int? = null
    private var lastImportedQrConfig: String? = null
    private var dwellAnchorYaw = 0f
    private var dwellAnchorPitch = 0f
    private var dwellStartMs = 0L
    private var lastAutoScanMs = 0L
    private var lastAutoScanYaw = 0f
    private var lastAutoScanPitch = 0f
    private var identifyInFlight = false
    private var lastIdentifyMs = 0L
    private var stillSinceMs = 0L
    private var stillAnchorYaw = 0f
    private var stillAnchorPitch = 0f

    init {
        viewModelScope.launch {
            visionResult.collectLatest { frame ->
                if (frame != null) {
                    val qrRaw = frame.barcodes
                        .firstOrNull { it.rawValue.startsWith(AiQuickConfigCodec.QR_PREFIX) }
                        ?.rawValue
                    if (qrRaw != null && qrRaw != lastImportedQrConfig) {
                        AiQuickConfigCodec.decodeQrPayload(qrRaw)?.let { cfg ->
                            lastImportedQrConfig = qrRaw
                            SettingsManager.updateOfflineOnlyMode(false)
                            SettingsManager.updateAiProvider(SettingsManager.AiProvider.CUSTOM)
                            SettingsManager.updateCustomAiConfig(
                                baseUrl = cfg.baseUrl,
                                apiKey = cfg.apiKey,
                                visionModel = cfg.visionModel,
                                chatModel = cfg.chatModel,
                            )
                            geminiManager.clearBlockedGroups("CUSTOM")
                            soundManager.playSound(SoundManager.SoundType.SUCCESS)
                            soundManager.playHaptic(SoundManager.HapticPattern.ACQUIRE)
                            _statusBanner.value = "AI ПОДКЛЮЧЁН ПО QR (${cfg.presetId})"
                        }
                    }

                    val ocrTexts = frame.textBlocks.map { it.text }
                    val objLabels = frame.trackedItems.map { it.displayName } +
                        frame.objects.flatMap { it.labels }
                    val neededDepts = TargetManager.targets.map { it.department }.toSet()
                    val isExtraction = missionEngine.state.value.phase == MissionPhase.EXTRACTION

                    ariadneMapEngine.onVisionContext(
                        ocrTexts = ocrTexts,
                        objectLabels = objLabels,
                        neededDepts = neededDepts,
                        isExtractionMode = isExtraction,
                    )

                    if (ariadneMapEngine.state.value.revisitWarning) {
                        missionEngine.onRevisitClearedZone()
                    }

                    val now = System.currentTimeMillis()
                    if (!SettingsManager.isAutoIdentifyEnabled &&
                        SettingsManager.isAutoShelfScanEnabled &&
                        !_isScanning.value &&
                        TargetManager.targets.isNotEmpty() &&
                        !SettingsManager.isOfflineOnlyMode &&
                        hasNetworkInternet() &&
                        geminiManager.hasAvailableVisionProvider() &&
                        headMotionTracker.isTrackingActive()
                    ) {
                        if (dwellStartMs == 0L || headMotionTracker.getAngularDeltaDegSince(dwellAnchorYaw, dwellAnchorPitch) > 2.5f) {
                            val (y, p) = headMotionTracker.getOrientationSnapshot()
                            dwellAnchorYaw = y
                            dwellAnchorPitch = p
                            dwellStartMs = now
                        } else if (now - dwellStartMs >= 1000L &&
                            now - lastAutoScanMs >= 7000L &&
                            (lastAutoScanMs == 0L || headMotionTracker.getAngularDeltaDegSince(lastAutoScanYaw, lastAutoScanPitch) >= 18f)
                        ) {
                            val (y, p) = headMotionTracker.getOrientationSnapshot()
                            lastAutoScanMs = now
                            lastAutoScanYaw = y
                            lastAutoScanPitch = p
                            dwellStartMs = now
                            performFullShelfScan(isAutoTriggered = true)
                        }
                    }

                    maybeAutoIdentify(now)
                }

                val targets = frame?.trackedItems?.filter { it.matchedTarget != null }.orEmpty()
                val newTarget = targets.firstOrNull { it.trackId !in announcedTrackIds }
                if (newTarget != null) {
                    announcedTrackIds.add(newTarget.trackId)
                    soundManager.playSound(SoundManager.SoundType.LOCK_ON)
                    soundManager.playHaptic(SoundManager.HapticPattern.LOCK_ON)
                    val tName = newTarget.matchedTarget?.name ?: newTarget.displayName
                    if (SettingsManager.isVoiceEnabled) {
                        val priceText = newTarget.detectedPrice?.let { ", ${it.toInt()} рублей" } ?: ""
                        ttsManager.speak("Цель найдена: $tName$priceText")
                    }
                    if (_scanCard.value == null && _outfitReport.value == null) {
                        publishScanCard(
                            ScanCardUi(
                                productName = newTarget.displayName,
                                brand = newTarget.brand.orEmpty(),
                                size = newTarget.packageSizeText.orEmpty(),
                                price = newTarget.detectedPrice,
                                plannedPrice = newTarget.matchedTarget?.estimatedPrice?.takeIf { it > 0f },
                                matchedTarget = newTarget.matchedTarget,
                                trackId = newTarget.trackId,
                                unitPriceText = newTarget.unitPriceText,
                                isShrinkflated = newTarget.isShrinkflated,
                                bestValueSavingsPct = newTarget.bestValueSavingsPct,
                                bioBadge = newTarget.bioBadge,
                                barcode = newTarget.barcode,
                            ),
                        )
                    }
                }
            }
        }

        viewModelScope.launch {
            voiceInputManager.recognitionState.collectLatest { text ->
                if (!text.isNullOrBlank() && !text.startsWith("ERROR")) {
                    handleVisorVoiceCommand(text)
                    voiceInputManager.clearState()
                }
            }
        }
    }

    fun startCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView?,
        displayMode: DisplayMode,
        displayRotation: Int = Surface.ROTATION_0,
        forcePreview: Boolean = false,
    ) {
        if (lastDisplayRotation != null && lastDisplayRotation != displayRotation) {
            tracker.clear()
        }
        lastDisplayRotation = displayRotation
        val profile = SettingsManager.effectivePowerProfile
        val lowPower = profile == PowerProfile.ECO_GLASSES
        headMotionTracker.setDisplayRotation(displayRotation)
        headMotionTracker.start(lowPower = lowPower)
        missionEngine.ensureActiveMissionIfNeeded()
        ariadneMapEngine.startSession(lowPower = lowPower)
        if (!playedBootSound) {
            playedBootSound = true
            soundManager.playSound(SoundManager.SoundType.BOOT_OPTICS)
        }
        cameraManager.startCamera(
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            headless = (displayMode == DisplayMode.GLASSES_SEETHROUGH && !forcePreview),
            targetRotation = displayRotation,
            targetFpsMin = profile.targetFpsMin,
            targetFpsMax = profile.targetFpsMax,
        )
    }

    fun stopSensorsAndCamera() {
        headMotionTracker.stop()
        ariadneMapEngine.stopSession()
        cameraManager.stopCamera()
        _isTorchEnabled.value = false
    }

    fun toggleTorch() {
        val desired = !_isTorchEnabled.value
        val applied = cameraManager.setTorchEnabled(desired)
        if (applied) {
            _isTorchEnabled.value = desired
            soundManager.playSound(SoundManager.SoundType.UI_CLICK)
        } else if (desired) {
            _statusBanner.value = "Вспышка недоступна в текущем режиме"
        }
    }

    fun toggleZoom() {
        val next = if (_zoomRatio.value >= 1.8f) 1.0f else 2.0f
        _zoomRatio.value = next
        cameraManager.setZoomRatio(next)
        soundManager.playSound(SoundManager.SoundType.UI_CLICK)
    }

    fun setVisionMode(mode: VisionMode) {
        visionAnalyzer.setMode(mode)
        soundManager.playSound(SoundManager.SoundType.UI_CLICK)
    }

    fun toggleDisplayMode() {
        val next = if (SettingsManager.displayMode == DisplayMode.PHONE_PASSTHROUGH) {
            DisplayMode.GLASSES_SEETHROUGH
        } else {
            DisplayMode.PHONE_PASSTHROUGH
        }
        SettingsManager.updateDisplayMode(next)
        soundManager.playSound(SoundManager.SoundType.UI_CLICK)
    }

    fun onTapTrackedItem(item: TrackedShelfItem) {
        _selectedTrackId.value = item.trackId
        if (item.isPerson) {
            if (SettingsManager.isOutfitScanEnabled) {
                triggerOutfitScan(item)
            }
            return
        }
        _outfitReport.value = null
        soundManager.playSound(SoundManager.SoundType.SCAN_BEEP)
        soundManager.playHaptic(SoundManager.HapticPattern.TAP)
        if (item.matchedTarget != null || item.aiVerified || item.barcode != null) {
            publishScanCard(
                ScanCardUi(
                    productName = item.displayName,
                    brand = item.brand.orEmpty(),
                    size = item.packageSizeText.orEmpty(),
                    price = item.detectedPrice,
                    plannedPrice = item.matchedTarget?.estimatedPrice?.takeIf { it > 0f },
                    matchedTarget = item.matchedTarget,
                    trackId = item.trackId,
                    unitPriceText = item.unitPriceText,
                    isShrinkflated = item.isShrinkflated,
                    bestValueSavingsPct = item.bestValueSavingsPct,
                    bioBadge = item.bioBadge,
                    barcode = item.barcode,
                ),
            )
            val quip = when {
                item.bestValueSavingsPct != null -> CyborgQuips.bestValueAlert(item.bestValueSavingsPct)
                item.isShrinkflated && item.unitPriceText != null -> CyborgQuips.shrinkflationAlert(item.unitPriceText)
                else -> null
            }
            if (quip != null && SettingsManager.isVoiceEnabled) {
                ttsManager.speak(quip)
            }
        } else {
            performAiCropScan(item = item)
        }
    }

    private fun triggerOutfitScan(item: TrackedShelfItem) {
        _scanCard.value = null
        val ratio = if (item.boundingBox.height() > 0f) item.boundingBox.width() / item.boundingBox.height() else 0.55f
        val report = OutfitScanner.analyzePerson(item.trackId, ratio)
        _outfitReport.value = report
        soundManager.playSound(SoundManager.SoundType.OUTFIT_SCAN)
        soundManager.playHaptic(SoundManager.HapticPattern.OUTFIT_SCAN)
        if (SettingsManager.isVoiceEnabled) {
            ttsManager.speak(report.voiceLine)
        }
    }

    fun clearOutfitReport() {
        _outfitReport.value = null
        _selectedTrackId.value = null
    }

    fun onTapEmptySpace(tap: Offset, canvasSize: Size) {
        _selectedTrackId.value = null
        performAiCropScan(tapOffset = tap, canvasSize = canvasSize)
    }

    fun selectShelfCard(card: ScanCardUi) {
        _scanCard.value = card
        _selectedTrackId.value = card.trackId
        soundManager.playSound(SoundManager.SoundType.UI_CLICK)
    }

    fun performCenterAction() {
        val currentFrame = visionResult.value
        val locked = currentFrame?.trackedItems?.firstOrNull { it.matchedTarget != null }
        val card = _scanCard.value
        if (card?.matchedTarget != null) {
            acquireTarget(card.matchedTarget, card.price)
            return
        }
        if (missionEngine.state.value.phase == MissionPhase.EXTRACTION && card == null && locked == null) {
            completeExtraction()
            return
        }
        if (locked != null) {
            onTapTrackedItem(locked)
            return
        }
        if (TargetManager.targets.isNotEmpty() &&
            !SettingsManager.isOfflineOnlyMode &&
            hasNetworkInternet() &&
            geminiManager.hasAvailableVisionProvider()
        ) {
            identifyPendingBatch(force = true)
        } else {
            performAiCropScan()
        }
    }

    private fun maybeAutoIdentify(now: Long) {
        if (!SettingsManager.isAutoIdentifyEnabled) return
        if (identifyInFlight || _isScanning.value) return
        if (TargetManager.targets.isEmpty() || SettingsManager.isOfflineOnlyMode) return
        if (now - lastIdentifyMs < 2500L) return

        if (headMotionTracker.isTrackingActive()) {
            if (stillSinceMs == 0L || headMotionTracker.getAngularDeltaDegSince(stillAnchorYaw, stillAnchorPitch) > 2.5f) {
                val (y, p) = headMotionTracker.getOrientationSnapshot()
                stillAnchorYaw = y
                stillAnchorPitch = p
                stillSinceMs = now
                return
            }
            if (now - stillSinceMs < 600L) return
        }

        if (!hasNetworkInternet() || !geminiManager.hasAvailableVisionProvider()) return
        identifyPendingBatch(force = false)
    }

    fun identifyPendingBatch(force: Boolean) {
        if (identifyInFlight) return
        val frame = visionResult.value
        if (frame == null) {
            if (force) performFullShelfScan(isAutoTriggered = false)
            return
        }
        var rawPending = tracker.pendingUnknownTracks(frame.frameWidth, frame.frameHeight, 9)
        if (rawPending.isEmpty() && force && frame.trackedItems.any { it.matchedTarget == null && !it.isPerson }) {
            tracker.resetCheckedNonTargetsForRescan()
            rawPending = tracker.pendingUnknownTracks(frame.frameWidth, frame.frameHeight, 9)
        }
        if (rawPending.isEmpty()) {
            if (force) performFullShelfScan(isAutoTriggered = false)
            return
        }

        val bitmap = visionEngine.getLatestFrameSnapshot()
        if (bitmap == null) {
            if (force) performAiCropScan()
            return
        }

        val scaledPending = if (frame.frameWidth > 0 && frame.frameHeight > 0 &&
            (bitmap.width != frame.frameWidth || bitmap.height != frame.frameHeight)
        ) {
            val sx = bitmap.width.toFloat() / frame.frameWidth.toFloat()
            val sy = bitmap.height.toFloat() / frame.frameHeight.toFloat()
            rawPending.map { snap ->
                snap.copy(
                    box = ObjectTrackerAndMatcher.Box2D(
                        left = snap.box.left * sx,
                        top = snap.box.top * sy,
                        right = snap.box.right * sx,
                        bottom = snap.box.bottom * sy,
                    ),
                )
            }
        } else {
            rawPending
        }

        val ids = scaledPending.map { it.trackId }
        tracker.markQueued(ids)
        identifyInFlight = true
        lastIdentifyMs = System.currentTimeMillis()
        if (force) {
            soundManager.playSound(SoundManager.SoundType.SCAN_BEEP)
        }

        viewModelScope.launch {
            var sheetBitmap: Bitmap? = null
            try {
                val sheet = withContext(Dispatchers.Default) {
                    ContactSheetBuilder.render(bitmap, scaledPending)
                }
                if (sheet == null) {
                    tracker.releaseQueued(ids, 15_000L)
                    return@launch
                }
                sheetBitmap = sheet.bitmap
                val targetsSnapshot = TargetManager.targets.toList()
                val prompt = ContactSheetBuilder.buildIdentifyPrompt(targetsSnapshot, sheet.slotTrackIds)
                val result = geminiManager.identifyContactSheet(sheet.bitmap, prompt)

                result.onSuccess { rawJson ->
                    val parsed = ShelfSetOfMarkScanner.parseShelfResponse(rawJson)
                    val liveTargets = TargetManager.targets.toList()
                    val slotSet = sheet.slotTrackIds.toHashSet()
                    val seenIds = HashSet<Int>()
                    val newCards = mutableListOf<ScanCardUi>()

                    for (item in parsed.items) {
                        val id = item.markId ?: continue
                        if (id !in slotSet || !seenIds.add(id)) continue

                        val cleanName = item.productName
                            .takeUnless { it.equals("null", true) }
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }
                        val targetHint = item.matchedTargetName
                            .takeUnless { it.equals("null", true) || it.equals("none", true) }
                            ?.trim()
                            .orEmpty()
                        val matched = if (targetHint.isNotEmpty()) {
                            liveTargets.firstOrNull { it.name.equals(targetHint, ignoreCase = true) }
                                ?: PriceTagParser.matchTarget(
                                    listOfNotNull(cleanName, item.brand.ifBlank { null }, item.variant.ifBlank { null }, targetHint),
                                    liveTargets,
                                    null,
                                )
                        } else if (cleanName != null) {
                            PriceTagParser.matchDirectNameOnly(cleanName, liveTargets)
                        } else {
                            null
                        }

                        tracker.applyIdentification(
                            trackId = id,
                            productName = cleanName,
                            brand = item.brand.ifBlank { null },
                            sizeText = item.size.ifBlank { null },
                            price = item.price,
                            matchedTarget = matched,
                        )

                        if (matched != null) {
                            val displayName = cleanName ?: matched.name
                            val measure = listOfNotNull(item.size, displayName).firstNotNullOfOrNull {
                                ShrinkflationAndBioAnalyzer.extractPackageMeasure(it)
                            }
                            val unitInfo = if (item.price != null && item.price > 0f && measure != null) {
                                ShrinkflationAndBioAnalyzer.computeUnitPrice(item.price, measure)
                            } else null

                            val card = enrichScanCard(
                                ScanCardUi(
                                    productName = displayName,
                                    brand = item.brand,
                                    variant = item.variant,
                                    size = item.size,
                                    price = item.price,
                                    plannedPrice = matched.estimatedPrice.takeIf { it > 0f },
                                    matchedTarget = matched,
                                    trackId = id,
                                    unitPriceText = unitInfo?.formatted,
                                    isShrinkflated = unitInfo?.measure?.isShrinkflated == true,
                                    unitPricePerBase = unitInfo?.pricePerBaseUnit,
                                    baseUnit = unitInfo?.measure?.baseUnit,
                                ),
                            )
                            newCards.add(card)
                            if (card.price != null && card.price > 0f) {
                                PriceHistoryStore.recordPrice(
                                    name = card.productName,
                                    priceRub = card.price,
                                    barcode = card.barcode,
                                    unitInfo = unitInfo,
                                )
                            }
                        }
                    }

                    for (id in sheet.slotTrackIds) {
                        if (id !in seenIds) {
                            tracker.applyIdentification(
                                trackId = id,
                                productName = null,
                                brand = null,
                                sizeText = null,
                                price = null,
                                matchedTarget = null,
                            )
                        }
                    }

                    if (newCards.isNotEmpty()) {
                        val newIds = newCards.mapNotNull { it.trackId }.toHashSet()
                        _shelfFoundCards.value = newCards + _shelfFoundCards.value.filter { it.trackId !in newIds }
                        if (_scanCard.value == null) {
                            val first = newCards.first()
                            _selectedTrackId.value = first.trackId
                            publishScanCard(first)
                        }
                        soundManager.playSound(SoundManager.SoundType.LOCK_ON)
                        soundManager.playHaptic(SoundManager.HapticPattern.LOCK_ON)
                        _statusBanner.value = "ОПОЗНАНО ЦЕЛЕЙ: ${newCards.size}"
                    } else if (force) {
                        _statusBanner.value = "Целей из списка нет"
                    }
                }.onFailure { err ->
                    tracker.releaseQueued(ids, 15_000L)
                    if (force) {
                        _statusBanner.value = err.message ?: "Ошибка распознавания"
                    }
                }
            } catch (t: Throwable) {
                tracker.releaseQueued(ids, 15_000L)
                if (force) {
                    _statusBanner.value = t.message ?: "Ошибка распознавания"
                }
            } finally {
                if (sheetBitmap != null && !sheetBitmap.isRecycled) sheetBitmap.recycle()
                if (!bitmap.isRecycled) bitmap.recycle()
                identifyInFlight = false
            }
        }
    }

    fun performFullShelfScan(isAutoTriggered: Boolean = false) {
        if (_isScanning.value) return

        viewModelScope.launch {
            _isScanning.value = true
            if (!isAutoTriggered) {
                soundManager.playSound(SoundManager.SoundType.SCAN_BEEP)
            }

            val (startYaw, startPitch) = headMotionTracker.getOrientationSnapshot()
            val liveFrame = visionEngine.getLatestFrameSnapshot()
            if (liveFrame == null) {
                _isScanning.value = false
                if (!isAutoTriggered) performAiCropScan()
                return@launch
            }

            var annotated: Bitmap? = null
            try {
                val trackedNow = visionResult.value?.trackedItems.orEmpty()
                val appearances = trackedNow.associate { t ->
                    t.trackId to AppearanceSignature.extractFromBitmap(
                        bitmap = liveFrame,
                        left = t.boundingBox.left,
                        top = t.boundingBox.top,
                        right = t.boundingBox.right,
                        bottom = t.boundingBox.bottom,
                    )
                }
                val candidates = ShelfSetOfMarkScanner.selectShelfCandidatesFromTracked(
                    items = trackedNow,
                    frameW = liveFrame.width,
                    frameH = liveFrame.height,
                    appearances = appearances,
                    maxCandidates = 12,
                )
                annotated = ShelfSetOfMarkScanner.renderAnnotatedShelfBitmap(liveFrame, candidates)
                val targetNames = TargetManager.targets.map { it.name }
                val result = geminiManager.analyzeFullShelf(annotated, targetNames, candidates.size)

                result.onSuccess { rawJson ->
                    val parsed = ShelfSetOfMarkScanner.parseShelfResponse(rawJson)
                    val movedSignificantly = headMotionTracker.getAngularDeltaDegSince(startYaw, startPitch) > 7.5f
                    val targetsSnapshot = TargetManager.targets.toList()
                    val usedTrackIds = HashSet<Int>()
                    val foundCards = mutableListOf<ScanCardUi>()

                    for (item in parsed.items) {
                        val matchedTarget = targetsSnapshot.firstOrNull {
                            it.name.equals(item.matchedTargetName, ignoreCase = true)
                        } ?: PriceTagParser.matchTarget(
                            listOfNotNull(item.productName, item.brand, item.variant, item.matchedTargetName),
                            targetsSnapshot,
                            null,
                        )
                        if (targetsSnapshot.isNotEmpty() && matchedTarget == null) continue

                        val cand = item.markId?.let { id -> candidates.firstOrNull { it.markId == id } }
                        val resolvedTrackId = cand?.trackId
                        if (resolvedTrackId != null && !usedTrackIds.add(resolvedTrackId)) continue

                        val resolvedBox = cand?.box?.toRectF()
                            ?: item.normBox?.let { nb ->
                                ShelfSetOfMarkScanner.mapNormBoxToFrame(nb, liveFrame.width, liveFrame.height).toRectF()
                            }
                        val resolvedAppearance = cand?.appearance
                            ?: resolvedBox?.let { r ->
                                AppearanceSignature.extractFromBitmap(liveFrame, r.left, r.top, r.right, r.bottom)
                            }

                        if (resolvedBox != null) {
                            tracker.injectAiIdentification(
                                targetBox = resolvedBox,
                                productName = item.productName,
                                brand = item.brand.ifBlank { null },
                                price = item.price,
                                matchedTarget = matchedTarget,
                                sizeText = item.size.ifBlank { null },
                                sourceTrackId = resolvedTrackId,
                                expectedAppearance = resolvedAppearance,
                                cameraMovedSignificantly = movedSignificantly,
                                allowNewAppearanceLockedTrack = (resolvedTrackId == null),
                            )
                        }

                        val measure = listOfNotNull(item.size, item.productName).firstNotNullOfOrNull {
                            ShrinkflationAndBioAnalyzer.extractPackageMeasure(it)
                        }
                        val unitInfo = if (item.price != null && item.price > 0f && measure != null) {
                            ShrinkflationAndBioAnalyzer.computeUnitPrice(item.price, measure)
                        } else null

                        val card = enrichScanCard(
                            ScanCardUi(
                                productName = item.productName,
                                brand = item.brand,
                                variant = item.variant,
                                size = item.size,
                                price = item.price,
                                plannedPrice = matchedTarget?.estimatedPrice?.takeIf { it > 0f },
                                matchedTarget = matchedTarget,
                                trackId = resolvedTrackId,
                                unitPriceText = unitInfo?.formatted,
                                isShrinkflated = unitInfo?.measure?.isShrinkflated == true,
                                unitPricePerBase = unitInfo?.pricePerBaseUnit,
                                baseUnit = unitInfo?.measure?.baseUnit,
                            ),
                        )
                        foundCards.add(card)
                        if (card.price != null && card.price > 0f) {
                            PriceHistoryStore.recordPrice(
                                name = card.productName,
                                priceRub = card.price,
                                barcode = card.barcode,
                                unitInfo = unitInfo,
                            )
                        }
                    }

                    _shelfFoundCards.value = foundCards
                    if (foundCards.isNotEmpty()) {
                        val primary = foundCards.first()
                        _selectedTrackId.value = primary.trackId
                        publishScanCard(primary)
                        soundManager.playSound(SoundManager.SoundType.LOCK_ON)
                        soundManager.playHaptic(SoundManager.HapticPattern.LOCK_ON)

                        val summaryNames = foundCards.take(3).joinToString(", ") { it.matchedTarget?.name ?: it.productName }
                        _statusBanner.value = if (movedSignificantly) {
                            "Найдено (камера сдвинулась): $summaryNames"
                        } else if (foundCards.size >= 2) {
                            "На полке найдено ${foundCards.size}: $summaryNames"
                        } else {
                            "Найдено на полке: $summaryNames"
                        }

                        if (SettingsManager.isVoiceEnabled) {
                            ttsManager.speak("Найдено на полке: $summaryNames")
                        }
                    } else if (!isAutoTriggered) {
                        val hint = parsed.shelfSummary?.takeIf { it.isNotBlank() }
                        _statusBanner.value = hint?.let { "$it — товаров из списка нет" }
                            ?: "На этой полке нет товаров из списка"
                        soundManager.playSound(SoundManager.SoundType.UI_CLICK)
                    }
                }.onFailure { err ->
                    if (!isAutoTriggered) {
                        soundManager.playSound(SoundManager.SoundType.ERROR)
                        soundManager.playHaptic(SoundManager.HapticPattern.ERROR)
                        _scanCard.value = ScanCardUi(
                            productName = "Ошибка скана полки",
                            errorMessage = err.message,
                        )
                    }
                }
            } finally {
                if (annotated != null && !annotated.isRecycled) annotated.recycle()
                if (!liveFrame.isRecycled) liveFrame.recycle()
                _isScanning.value = false
            }
        }
    }

    fun performAiCropScan(
        item: TrackedShelfItem? = null,
        tapOffset: Offset? = null,
        canvasSize: Size? = null,
    ) {
        if (_isScanning.value) return

        viewModelScope.launch {
            _isScanning.value = true
            soundManager.playSound(SoundManager.SoundType.SCAN_BEEP)

            val (startYaw, startPitch) = headMotionTracker.getOrientationSnapshot()
            val liveFrame = visionEngine.getLatestFrameSnapshot()
            if (liveFrame != null) {
                val resolvedItem = item ?: if (tapOffset == null) {
                    findCenterTrackedItem(liveFrame.width, liveFrame.height)
                } else {
                    null
                }
                val cropRect = computeCropRect(
                    frameW = liveFrame.width,
                    frameH = liveFrame.height,
                    item = resolvedItem,
                    tapOffset = tapOffset,
                    canvasSize = canvasSize,
                )
                val cropped = Bitmap.createBitmap(
                    liveFrame,
                    cropRect.left.toInt(),
                    cropRect.top.toInt(),
                    cropRect.width().toInt().coerceAtLeast(1),
                    cropRect.height().toInt().coerceAtLeast(1),
                )
                if (cropped !== liveFrame && !liveFrame.isRecycled) liveFrame.recycle()
                val cropAppearance = AppearanceSignature.extractFromWholeBitmap(cropped)
                runAiAnalysis(
                    bitmap = cropped,
                    sourceRect = cropRect,
                    anchorTrackId = resolvedItem?.trackId,
                    cropAppearance = cropAppearance,
                    startYawDeg = startYaw,
                    startPitchDeg = startPitch,
                )
            } else {
                cameraManager.takePhoto(
                    appContext,
                    onImageCaptured = { bitmap ->
                        viewModelScope.launch {
                            val rect = RectF(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())
                            val cropAppearance = AppearanceSignature.extractFromWholeBitmap(bitmap)
                            runAiAnalysis(
                                bitmap = bitmap,
                                sourceRect = rect,
                                anchorTrackId = item?.trackId,
                                cropAppearance = cropAppearance,
                                startYawDeg = startYaw,
                                startPitchDeg = startPitch,
                            )
                        }
                    },
                    onError = { e ->
                        _scanCard.value = ScanCardUi(
                            productName = "Ошибка камеры",
                            errorMessage = e.message,
                        )
                        _isScanning.value = false
                    },
                )
            }
        }
    }

    private fun findCenterTrackedItem(frameW: Int, frameH: Int): TrackedShelfItem? {
        val items = visionResult.value?.trackedItems?.filter { !it.isPerson }.orEmpty()
        if (items.isEmpty()) return null
        val cx = frameW * 0.5f
        val cy = frameH * 0.5f
        val containing = items.filter { it.boundingBox.contains(cx, cy) }
        if (containing.isNotEmpty()) {
            return containing.minByOrNull { it.boundingBox.width() * it.boundingBox.height() }
        }
        val maxDist = min(frameW, frameH) * 0.18f
        return items
            .map { it to hypot((it.boundingBox.centerX() - cx).toDouble(), (it.boundingBox.centerY() - cy).toDouble()).toFloat() }
            .filter { it.second <= maxDist }
            .minByOrNull { it.second }
            ?.first
    }

    private suspend fun runAiAnalysis(
        bitmap: Bitmap,
        sourceRect: RectF,
        anchorTrackId: Int? = null,
        cropAppearance: FloatArray? = null,
        startYawDeg: Float = 0f,
        startPitchDeg: Float = 0f,
    ) {
        try {
            val offline = visionEngine.analyzeCropOffline(bitmap)
            val instantOfflineMatch = offline.barcode != null &&
                (offline.matchedTarget != null || !offline.productName.startsWith("Штрихкод"))
            val allowCloud = !SettingsManager.isOfflineOnlyMode &&
                hasNetworkInternet() &&
                geminiManager.hasAvailableVisionProvider()

            if (!allowCloud || instantOfflineMatch) {
                if (offline.hasStrongSignal) {
                    publishOfflineCard(
                        offline = offline,
                        sourceRect = sourceRect,
                        anchorTrackId = anchorTrackId,
                        cropAppearance = cropAppearance,
                        startYawDeg = startYawDeg,
                        startPitchDeg = startPitchDeg,
                    )
                    return
                }
                if (!allowCloud) {
                    soundManager.playSound(SoundManager.SoundType.ERROR)
                    soundManager.playHaptic(SoundManager.HapticPattern.ERROR)
                    _scanCard.value = ScanCardUi(
                        productName = "Офлайн-скан не распознан",
                        isOfflineResult = true,
                        errorMessage = when {
                            SettingsManager.isOfflineOnlyMode ->
                                "Офлайн-режим: наведите ближе на ценник, название или штрихкод."
                            !hasNetworkInternet() ->
                                "Нет сети. Наведите ближе на ценник, название или штрихкод."
                            else ->
                                "Офлайн-скан: наведите ближе на ценник, название или штрихкод."
                        },
                    )
                    return
                }
            }

            val targetNames = TargetManager.targets.map { it.name }
            val result = geminiManager.analyzeProductCrop(bitmap, targetNames)
            result.onSuccess { jsonString ->
                try {
                    val json = JSONObject(jsonString)
                    val name = json.optString("product_name", "Товар").ifBlank { "Товар" }
                    val brand = json.optString("brand", "").takeUnless { it.equals("Неизвестно", true) }.orEmpty()
                    val variant = json.optString("variant", "").takeUnless { it.equals("Стандарт", true) }.orEmpty()
                    val size = json.optString("size", "").takeUnless { it.equals("Неизвестно", true) }.orEmpty()
                    val priceVal = json.optDouble("price", 0.0).toFloat().takeIf { it > 0f } ?: offline.price
                    val matchedName = json.optString("matched_target", "").trim()

                    val matchedTarget = TargetManager.targets.firstOrNull {
                        it.name.equals(matchedName, ignoreCase = true)
                    } ?: PriceTagParser.matchTarget(
                        listOfNotNull(name, brand, variant),
                        TargetManager.targets.toList(),
                        offline.barcode,
                    )

                    val measure = listOfNotNull(size, name).firstNotNullOfOrNull {
                        ShrinkflationAndBioAnalyzer.extractPackageMeasure(it)
                    }
                    val unitInfo = if (priceVal != null && priceVal > 0f && measure != null) {
                        ShrinkflationAndBioAnalyzer.computeUnitPrice(priceVal, measure)
                    } else null

                    val movedSignificantly = headMotionTracker.getAngularDeltaDegSince(startYawDeg, startPitchDeg) > 6.0f
                    val anchored = tracker.injectAiIdentification(
                        targetBox = sourceRect,
                        productName = name,
                        brand = brand.ifBlank { null },
                        price = priceVal,
                        matchedTarget = matchedTarget,
                        sizeText = size.ifBlank { null },
                        sourceTrackId = anchorTrackId,
                        expectedAppearance = cropAppearance,
                        cameraMovedSignificantly = movedSignificantly,
                    )
                    if (!anchored && movedSignificantly) {
                        _statusBanner.value = "Скан по прошлому кадру — камера сдвинулась"
                    }

                    publishScanCard(
                        ScanCardUi(
                            productName = name,
                            brand = brand,
                            variant = variant,
                            size = size,
                            price = priceVal,
                            plannedPrice = matchedTarget?.estimatedPrice?.takeIf { it > 0f },
                            matchedTarget = matchedTarget,
                            unitPriceText = unitInfo?.formatted,
                            isShrinkflated = unitInfo?.measure?.isShrinkflated == true,
                            barcode = offline.barcode,
                            unitPricePerBase = unitInfo?.pricePerBaseUnit,
                            baseUnit = unitInfo?.measure?.baseUnit,
                        ),
                    )

                    if (matchedTarget != null) {
                        soundManager.playSound(SoundManager.SoundType.LOCK_ON)
                        soundManager.playHaptic(SoundManager.HapticPattern.LOCK_ON)
                    } else {
                        soundManager.playSound(SoundManager.SoundType.UI_CLICK)
                    }

                    if (SettingsManager.isVoiceEnabled) {
                        val speak = buildString {
                            append(name)
                            if (brand.isNotBlank()) append(", $brand")
                            if (size.isNotBlank()) append(", $size")
                            if (priceVal != null) append(", ${priceVal.toInt()} рублей")
                            if (unitInfo?.measure?.isShrinkflated == true) {
                                CyborgQuips.shrinkflationAlert(unitInfo.formatted)?.let { append(". $it") }
                            }
                            if (matchedTarget != null) append(". Совпадает со списком!")
                        }
                        ttsManager.speak(speak)
                    }
                } catch (_: Exception) {
                    if (offline.hasStrongSignal) {
                        publishOfflineCard(
                            offline = offline,
                            sourceRect = sourceRect,
                            anchorTrackId = anchorTrackId,
                            cropAppearance = cropAppearance,
                            startYawDeg = startYawDeg,
                            startPitchDeg = startPitchDeg,
                        )
                    } else {
                        _scanCard.value = ScanCardUi(productName = jsonString.take(160))
                    }
                }
            }.onFailure { err ->
                if (offline.hasStrongSignal) {
                    publishOfflineCard(
                        offline = offline,
                        sourceRect = sourceRect,
                        anchorTrackId = anchorTrackId,
                        cropAppearance = cropAppearance,
                        startYawDeg = startYawDeg,
                        startPitchDeg = startPitchDeg,
                    )
                } else {
                    soundManager.playSound(SoundManager.SoundType.ERROR)
                    soundManager.playHaptic(SoundManager.HapticPattern.ERROR)
                    _scanCard.value = ScanCardUi(
                        productName = "Ошибка AI-анализа",
                        errorMessage = err.message,
                    )
                }
            }
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
            _isScanning.value = false
        }
    }

    private fun publishOfflineCard(
        offline: VisionEngine.OfflineCropResult,
        sourceRect: RectF,
        anchorTrackId: Int? = null,
        cropAppearance: FloatArray? = null,
        startYawDeg: Float = 0f,
        startPitchDeg: Float = 0f,
    ) {
        if (offline.barcode != null || offline.matchedTarget != null) {
            val movedSignificantly = headMotionTracker.getAngularDeltaDegSince(startYawDeg, startPitchDeg) > 6.0f
            val anchored = tracker.injectAiIdentification(
                targetBox = sourceRect,
                productName = offline.productName,
                brand = offline.brand.ifBlank { null },
                price = offline.price,
                matchedTarget = offline.matchedTarget,
                sizeText = offline.size.ifBlank { null },
                sourceTrackId = anchorTrackId,
                expectedAppearance = cropAppearance,
                cameraMovedSignificantly = movedSignificantly,
            )
            if (!anchored && movedSignificantly) {
                _statusBanner.value = "Скан по прошлому кадру — камера сдвинулась"
            }
        }

        publishScanCard(
            ScanCardUi(
                productName = offline.productName,
                brand = offline.brand,
                size = offline.size,
                price = offline.price,
                matchedTarget = offline.matchedTarget,
                unitPriceText = offline.unitPriceText,
                isShrinkflated = offline.isShrinkflated,
                bioBadge = offline.bioBadge,
                barcode = offline.barcode,
                isOfflineResult = true,
            ),
        )

        if (offline.matchedTarget != null) {
            soundManager.playSound(SoundManager.SoundType.LOCK_ON)
            soundManager.playHaptic(SoundManager.HapticPattern.LOCK_ON)
        } else {
            soundManager.playSound(SoundManager.SoundType.UI_CLICK)
        }

        if (SettingsManager.isVoiceEnabled) {
            val speak = buildString {
                append(offline.productName)
                if (offline.brand.isNotBlank()) append(", ${offline.brand}")
                offline.price?.let { append(", ${it.toInt()} рублей") }
                if (offline.matchedTarget != null) append(". Совпадает со списком!")
            }
            ttsManager.speak(speak)
        }
    }

    private fun hasNetworkInternet(): Boolean = runCatching {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching false
        val network = cm.activeNetwork ?: return@runCatching false
        val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)

    fun acquireTarget(target: TargetManager.TargetItem, actualPrice: Float? = null) {
        val activeCard = _scanCard.value
        val trackedBarcode = activeCard?.barcode
            ?: visionResult.value?.trackedItems?.firstOrNull {
                it.trackId == activeCard?.trackId || it.matchedTarget?.id == target.id
            }?.barcode
        if (!trackedBarcode.isNullOrBlank()) {
            barcodeRepo.learnOfflineProduct(
                barcode = trackedBarcode,
                name = target.name,
                brand = activeCard?.brand,
                quantity = activeCard?.size,
            )
        }

        val recordedRealPrice = actualPrice ?: activeCard?.price
        if (recordedRealPrice != null && recordedRealPrice > 0f) {
            val unitInfo = activeCard?.size?.let {
                ShrinkflationAndBioAnalyzer.extractPackageMeasure(it)
            }?.let { ShrinkflationAndBioAnalyzer.computeUnitPrice(recordedRealPrice, it) }
            PriceHistoryStore.recordPrice(
                name = activeCard?.productName?.takeIf { it.isNotBlank() } ?: target.name,
                priceRub = recordedRealPrice,
                barcode = trackedBarcode ?: target.barcode,
                unitInfo = unitInfo,
            )
        }

        val result = TargetManager.acquireTarget(target, actualPrice)
        tracker.purgeNonTargets()
        missionEngine.onTargetAcquired(result.budgetExceeded)

        soundManager.playSound(SoundManager.SoundType.SUCCESS)
        soundManager.playHaptic(SoundManager.HapticPattern.ACQUIRE)

        val remainingShelf = _shelfFoundCards.value.filter { it.matchedTarget?.id != target.id }
        _shelfFoundCards.value = remainingShelf
        if (remainingShelf.isNotEmpty()) {
            val next = remainingShelf.first()
            _scanCard.value = next
            _selectedTrackId.value = next.trackId
        } else {
            _scanCard.value = null
            _selectedTrackId.value = null
        }

        val isExtraction = missionEngine.state.value.phase == MissionPhase.EXTRACTION
        val overAmount = (TargetManager.spentBudget - TargetManager.totalBudget).toInt().coerceAtLeast(1)
        val msg = when {
            isExtraction -> "Все цели собраны — следуйте к выходу!"
            result.budgetExceeded -> "Куплено: ${target.name} (лимит +$overAmount ₽)"
            else -> "В корзине: ${target.name}"
        }
        _statusBanner.value = msg

        if (SettingsManager.isVoiceEnabled) {
            val spoken = when {
                isExtraction -> CyborgQuips.extractionStarted()
                    ?: "Все цели собраны. Следуйте по нити Ариадны к выходу."
                result.budgetExceeded -> CyborgQuips.budgetExceeded(overAmount)
                    ?: "Куплено ${target.name}. Внимание, бюджет превышен."
                else -> "Куплено: ${target.name}"
            }
            ttsManager.speak(spoken)
        }
    }

    fun completeExtraction() {
        missionEngine.finishMission(reachedExit = true, timedOut = false)
    }

    fun abortMissionEarly() {
        missionEngine.finishMission(reachedExit = false, timedOut = false)
    }

    fun addScannedProductToList(card: ScanCardUi) {
        val price = card.price ?: 0f
        if (price > 0f) {
            val unitInfo = listOfNotNull(card.size, card.productName)
                .firstNotNullOfOrNull { ShrinkflationAndBioAnalyzer.extractPackageMeasure(it) }
                ?.let { ShrinkflationAndBioAnalyzer.computeUnitPrice(price, it) }
            PriceHistoryStore.recordPrice(
                name = card.productName,
                priceRub = price,
                barcode = card.barcode,
                unitInfo = unitInfo,
            )
        }
        TargetManager.addTarget(
            name = card.productName,
            price = price,
        )
        soundManager.playSound(SoundManager.SoundType.UI_CLICK)
        _statusBanner.value = "Добавлено: ${card.productName}"
        _scanCard.value = null
    }

    fun pinCardForComparison(card: ScanCardUi) {
        val enriched = enrichScanCard(card)
        val item = toComparedProduct(enriched)
        val existing = _pinnedCompareItem.value
        if (existing == null) {
            _pinnedCompareItem.value = item
            _shelfComparison.value = null
            soundManager.playSound(SoundManager.SoundType.SCAN_BEEP)
            _statusBanner.value = "Закреплено: ${item.name} — наведите на 2-й товар"
        } else {
            val result = PriceHistoryStore.compareTwoProducts(existing, item)
            _shelfComparison.value = result
            soundManager.playSound(SoundManager.SoundType.SUCCESS)
            _statusBanner.value = result.verdictRu
        }
    }

    fun clearComparison() {
        _pinnedCompareItem.value = null
        _shelfComparison.value = null
    }

    private fun enrichScanCard(raw: ScanCardUi): ScanCardUi {
        val price = raw.price
        var unitText = raw.unitPriceText
        var unitPricePerBase = raw.unitPricePerBase
        var baseUnit = raw.baseUnit
        var isShrink = raw.isShrinkflated

        if (price != null && price > 0f && (unitPricePerBase == null || baseUnit == null)) {
            val measure = listOfNotNull(raw.size, raw.productName)
                .firstNotNullOfOrNull { ShrinkflationAndBioAnalyzer.extractPackageMeasure(it) }
            if (measure != null) {
                val info = ShrinkflationAndBioAnalyzer.computeUnitPrice(price, measure)
                unitText = unitText ?: info.formatted
                unitPricePerBase = info.pricePerBaseUnit
                baseUnit = measure.baseUnit
                isShrink = isShrink || measure.isShrinkflated
            }
        }

        val verdict = if (price != null && price > 0f && raw.errorMessage == null) {
            PriceHistoryStore.evaluateForItem(
                name = raw.productName,
                priceRub = price,
                barcode = raw.barcode,
            )
        } else {
            null
        }
        val favorable = verdict != null &&
            (verdict.kind == PriceHistoryStore.PriceVerdictKind.BEST_EVER ||
                verdict.kind == PriceHistoryStore.PriceVerdictKind.CHEAPER)

        return raw.copy(
            unitPriceText = unitText,
            unitPricePerBase = unitPricePerBase,
            baseUnit = baseUnit,
            isShrinkflated = isShrink,
            priceHistoryBadge = verdict?.badgeText,
            isPriceFavorable = favorable,
        )
    }

    private fun toComparedProduct(card: ScanCardUi): PriceHistoryStore.ComparedProduct =
        PriceHistoryStore.ComparedProduct(
            name = card.productName,
            priceRub = card.price,
            sizeText = card.size,
            unitPricePerBase = card.unitPricePerBase,
            baseUnit = card.baseUnit,
            unitPriceFormatted = card.unitPriceText,
        )

    private fun publishScanCard(raw: ScanCardUi) {
        val enriched = enrichScanCard(raw)
        if (enriched.price != null && enriched.price > 0f && enriched.errorMessage == null) {
            val unitInfo = if (enriched.unitPricePerBase != null && enriched.baseUnit != null) {
                val measure = listOfNotNull(enriched.size, enriched.productName)
                    .firstNotNullOfOrNull { ShrinkflationAndBioAnalyzer.extractPackageMeasure(it) }
                measure?.let { ShrinkflationAndBioAnalyzer.computeUnitPrice(enriched.price, it) }
            } else {
                null
            }
            PriceHistoryStore.recordPrice(
                name = enriched.productName,
                priceRub = enriched.price,
                barcode = enriched.barcode,
                unitInfo = unitInfo,
            )
        }
        val pinned = _pinnedCompareItem.value
        if (pinned != null && enriched.errorMessage == null && enriched.price != null && enriched.price > 0f) {
            _shelfComparison.value = PriceHistoryStore.compareTwoProducts(pinned, toComparedProduct(enriched))
        }
        _scanCard.value = enriched
    }

    fun clearScanCard() {
        _scanCard.value = null
        _selectedTrackId.value = null
        _shelfFoundCards.value = emptyList()
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun toggleVoiceCommand() {
        if (voiceInputManager.isListening.value) {
            voiceInputManager.stopListening()
        } else {
            voiceInputManager.init()
            voiceInputManager.startListening()
            soundManager.playSound(SoundManager.SoundType.UI_CLICK)
        }
    }

    private fun handleVisorVoiceCommand(command: String) {
        val norm = command.lowercase()
        val confirmWords = listOf("беру", "покупаю", "в корзину", "да", "готово", "подтвердить")
        if (confirmWords.any { norm.contains(it) }) {
            val activeTarget = _scanCard.value?.matchedTarget
                ?: visionResult.value?.trackedItems?.firstOrNull { it.matchedTarget != null }?.matchedTarget
            if (activeTarget != null) {
                val price = _scanCard.value?.price
                    ?: visionResult.value?.trackedItems?.firstOrNull { it.matchedTarget?.id == activeTarget.id }?.detectedPrice
                acquireTarget(activeTarget, price)
                return
            }
        }
        if (norm.contains("выход") || norm.contains("финал") || norm.contains("закончить")) {
            if (missionEngine.state.value.phase == MissionPhase.EXTRACTION) {
                completeExtraction()
            } else {
                abortMissionEarly()
            }
            return
        }
        if (norm.contains("одежд") || norm.contains("куртк") || norm.contains("ботинк")) {
            val person = visionResult.value?.trackedItems?.firstOrNull { it.isPerson }
            if (person != null) {
                triggerOutfitScan(person)
            } else {
                _statusBanner.value = "Наведите визор на человека для анализа одежды"
            }
            return
        }
        if (norm.contains("скан") || norm.contains("что это")) {
            performAiCropScan()
            return
        }
        shoppingAssistantManager.processVoiceCommand(command)
        _statusBanner.value = "Команда: $command"
    }

    private fun computeCropRect(
        frameW: Int,
        frameH: Int,
        item: TrackedShelfItem?,
        tapOffset: Offset?,
        canvasSize: Size?,
    ): RectF {
        if (item != null) {
            val padX = item.boundingBox.width() * 0.12f
            val padY = item.boundingBox.height() * 0.12f
            return RectF(
                (item.boundingBox.left - padX).coerceAtLeast(0f),
                (item.boundingBox.top - padY).coerceAtLeast(0f),
                (item.boundingBox.right + padX).coerceAtMost(frameW.toFloat()),
                (item.boundingBox.bottom + padY).coerceAtMost(frameH.toFloat()),
            )
        }

        if (tapOffset != null && canvasSize != null && canvasSize.width > 0f && canvasSize.height > 0f) {
            val scale = max(canvasSize.width / frameW.toFloat(), canvasSize.height / frameH.toFloat())
            val offX = (canvasSize.width - frameW * scale) / 2f
            val offY = (canvasSize.height - frameH * scale) / 2f
            val fx = ((tapOffset.x - offX) / scale).coerceIn(0f, frameW.toFloat())
            val fy = ((tapOffset.y - offY) / scale).coerceIn(0f, frameH.toFloat())
            val halfW = frameW * 0.24f
            val halfH = frameH * 0.24f
            return RectF(
                (fx - halfW).coerceAtLeast(0f),
                (fy - halfH).coerceAtLeast(0f),
                (fx + halfW).coerceAtMost(frameW.toFloat()),
                (fy + halfH).coerceAtMost(frameH.toFloat()),
            )
        }

        val cx = frameW / 2f
        val cy = frameH / 2f
        val halfW = frameW * 0.25f
        val halfH = frameH * 0.25f
        return RectF(
            (cx - halfW).coerceAtLeast(0f),
            (cy - halfH).coerceAtLeast(0f),
            (cx + halfW).coerceAtMost(frameW.toFloat()),
            (cy + halfH).coerceAtMost(frameH.toFloat()),
        )
    }

    override fun onCleared() {
        headMotionTracker.stop()
        ariadneMapEngine.stopSession()
        super.onCleared()
    }
}
