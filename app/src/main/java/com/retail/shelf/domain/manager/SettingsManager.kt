package com.retail.shelf.domain.manager

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.retail.shelf.data.vision.ShelfProductDetector
import com.retail.shelf.domain.model.VisionMode
import com.retail.shelf.presentation.theme.T2Colors
import com.retail.shelf.presentation.theme.VisorPalette

enum class DisplayMode {
    PHONE_PASSTHROUGH,
    GLASSES_SEETHROUGH;

    val displayName: String
        get() = when (this) {
            PHONE_PASSTHROUGH -> "ТЕЛЕФОН"
            GLASSES_SEETHROUGH -> "ОЧКИ AR"
        }
}

enum class CameraFxMode(val titleRu: String, val shortRu: String) {
    NORMAL("ОБЫЧНЫЙ", "НОРМА"),
    T2_RED_VISOR("ВИЗОР T2", "T2 КРАСН"),
    CV_EDGES("КОНТУРЫ CV", "ГРАНИ CV"),
}

enum class DetectorBackend(val shortRu: String) {
    COCO_YOLO26("COCO"),
    HYBRID("ГИБРИД"),
    SHELF_SKU110K("ПОЛКА"),
}

data class GlassesCalibration(
    val fovCrop: Float = 0.42f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
)

object SettingsManager {
    private const val PREFS_NAME = "t2_settings"
    private const val KEY_DISPLAY_MODE = "display_mode"
    private const val KEY_VISION_MODE = "vision_mode"
    private const val KEY_FOV_CROP = "fov_crop"
    private const val KEY_OFFSET_X = "offset_x"
    private const val KEY_OFFSET_Y = "offset_y"
    private const val KEY_SOUND = "sound_enabled"
    private const val KEY_VOICE = "voice_enabled"
    private const val KEY_VOICE_INPUT = "voice_input_enabled"
    private const val KEY_VIBRATION = "vibration_enabled"
    private const val KEY_BUDGET = "budget_enabled"
    private const val KEY_HUMOR = "humor_enabled"
    private const val KEY_CYBORG_QUIPS = "cyborg_quips_enabled"
    private const val KEY_VISOR_PALETTE = "visor_palette"
    private const val KEY_POWER_PROFILE = "power_profile_override"
    private const val KEY_CAMERA_FX = "camera_fx_mode"
    private const val KEY_CV_TELEMETRY = "cv_telemetry_enabled"
    private const val KEY_TUTORIAL_DONE = "tutorial_completed"
    private const val KEY_AI_PROVIDER = "ai_provider"
    private const val KEY_OFFLINE_ONLY = "offline_only_mode"
    private const val KEY_CUSTOM_AI_URL = "custom_ai_base_url"
    private const val KEY_CUSTOM_AI_KEY = "custom_ai_api_key"
    private const val KEY_CUSTOM_AI_VISION_MODEL = "custom_ai_vision_model"
    private const val KEY_CUSTOM_AI_CHAT_MODEL = "custom_ai_chat_model"
    private const val KEY_MISSION_WEB_URL = "mission_share_web_url"
    private const val KEY_OUTFIT_SCAN = "outfit_scan_enabled"
    private const val KEY_AUTO_SHELF_SCAN = "auto_shelf_scan_enabled"
    private const val KEY_DETECTOR_BACKEND = "detector_backend_v3"
    private const val KEY_AUTO_IDENTIFY = "auto_identify_enabled"
    private const val KEY_SHOW_ALL_CONTOURS = "show_all_contours_enabled"
    const val DEFAULT_MISSION_WEB_URL = "https://oggne.github.io/T2/mission/"

    private var prefs: SharedPreferences? = null
    private var appContext: Context? = null

    var displayMode by mutableStateOf(DisplayMode.PHONE_PASSTHROUGH)
    var calibration by mutableStateOf(GlassesCalibration())
    var visionMode by mutableStateOf(VisionMode.FULL)

    var isBudgetEnabled by mutableStateOf(true)
    var isHumorEnabled by mutableStateOf(false)
    var isCyborgQuipsEnabled by mutableStateOf(true)
    var visorPalette by mutableStateOf(VisorPalette.T800_CRIMSON)
    var powerProfileOverride by mutableStateOf<PowerProfile?>(null)
    var cameraFxMode by mutableStateOf(CameraFxMode.NORMAL)
    var isCvTelemetryEnabled by mutableStateOf(false)
    var hasCompletedTutorial by mutableStateOf(false)
    // In-memory debug/calibration aid so real INMO Air 3 always boots pure transparent #000000
    var showCameraDuringGlassesCalibration by mutableStateOf(false)

    val effectivePowerProfile: PowerProfile
        get() = powerProfileOverride ?: when (displayMode) {
            DisplayMode.GLASSES_SEETHROUGH -> PowerProfile.ECO_GLASSES
            DisplayMode.PHONE_PASSTHROUGH -> PowerProfile.BALANCED
        }
    var isSoundEnabled by mutableStateOf(true)
    var isVoiceEnabled by mutableStateOf(true)
    var isVoiceInputEnabled by mutableStateOf(true)
    var isVibrationEnabled by mutableStateOf(true)
    var isArEnabled by mutableStateOf(false)
    var isRedFilterEnabled by mutableStateOf(false)

    enum class AiProvider(val shortRu: String) {
        AUTO_RF("АВТО РФ"),
        CUSTOM("СВОЙ"),
        QWEN("QWEN"),
        HUNYUAN("HUNYUAN"),
        GEMINI("GEMINI"),
        GROK("GROK"),
    }

    var aiProvider by mutableStateOf(AiProvider.AUTO_RF)
    var isOfflineOnlyMode by mutableStateOf(false)
    var customAiBaseUrl by mutableStateOf("")
    var customAiApiKey by mutableStateOf("")
    var customAiVisionModel by mutableStateOf("qwen-vl-max")
    var customAiChatModel by mutableStateOf("deepseek-chat")
    var missionShareWebUrl by mutableStateOf(DEFAULT_MISSION_WEB_URL)
    var isOutfitScanEnabled by mutableStateOf(false)
    var isAutoShelfScanEnabled by mutableStateOf(false)
    var detectorBackend by mutableStateOf(DetectorBackend.COCO_YOLO26)
    var isAutoIdentifyEnabled by mutableStateOf(true)
    var isShowAllContoursEnabled by mutableStateOf(true)

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        val sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp

        displayMode = sp.getString(KEY_DISPLAY_MODE, null)?.let { name ->
            runCatching { DisplayMode.valueOf(name) }.getOrNull()
        } ?: DisplayMode.PHONE_PASSTHROUGH

        visionMode = sp.getString(KEY_VISION_MODE, null)?.let { name ->
            runCatching { VisionMode.valueOf(name) }.getOrNull()
        } ?: VisionMode.FULL

        calibration = GlassesCalibration(
            fovCrop = sp.getFloat(KEY_FOV_CROP, 0.42f).coerceIn(0.20f, 1.0f),
            offsetX = sp.getFloat(KEY_OFFSET_X, 0f).coerceIn(-0.35f, 0.35f),
            offsetY = sp.getFloat(KEY_OFFSET_Y, 0f).coerceIn(-0.35f, 0.35f),
        )

        isSoundEnabled = sp.getBoolean(KEY_SOUND, true)
        isVoiceEnabled = sp.getBoolean(KEY_VOICE, true)
        isVoiceInputEnabled = sp.getBoolean(KEY_VOICE_INPUT, true)
        isVibrationEnabled = sp.getBoolean(KEY_VIBRATION, true)
        isBudgetEnabled = sp.getBoolean(KEY_BUDGET, true)
        isHumorEnabled = sp.getBoolean(KEY_HUMOR, false)
        isCyborgQuipsEnabled = sp.getBoolean(KEY_CYBORG_QUIPS, true)
        visorPalette = sp.getString(KEY_VISOR_PALETTE, null)?.let { name ->
            runCatching { VisorPalette.valueOf(name) }.getOrNull()
        } ?: VisorPalette.T800_CRIMSON
        powerProfileOverride = sp.getString(KEY_POWER_PROFILE, null)?.let { name ->
            runCatching { PowerProfile.valueOf(name) }.getOrNull()
        }
        cameraFxMode = sp.getString(KEY_CAMERA_FX, null)?.let { name ->
            runCatching { CameraFxMode.valueOf(name) }.getOrNull()
        } ?: CameraFxMode.NORMAL
        isCvTelemetryEnabled = sp.getBoolean(KEY_CV_TELEMETRY, false)
        T2Colors.activePalette = visorPalette
        hasCompletedTutorial = sp.getBoolean(KEY_TUTORIAL_DONE, false)
        aiProvider = sp.getString(KEY_AI_PROVIDER, null)?.let { name ->
            runCatching { AiProvider.valueOf(name) }.getOrNull()
        } ?: AiProvider.AUTO_RF
        isOfflineOnlyMode = sp.getBoolean(KEY_OFFLINE_ONLY, false)
        customAiBaseUrl = sp.getString(KEY_CUSTOM_AI_URL, "").orEmpty()
        val legacyPlainKey = sp.getString(KEY_CUSTOM_AI_KEY, "").orEmpty()
        val secureKey = SecureKeyStore.loadApiKey(ctx)
        if (secureKey.isBlank() && legacyPlainKey.isNotBlank()) {
            SecureKeyStore.saveApiKey(ctx, legacyPlainKey)
            customAiApiKey = legacyPlainKey
        } else {
            customAiApiKey = secureKey
        }
        if (sp.contains(KEY_CUSTOM_AI_KEY)) {
            sp.edit().remove(KEY_CUSTOM_AI_KEY).apply()
        }
        customAiVisionModel = sp.getString(KEY_CUSTOM_AI_VISION_MODEL, "qwen-vl-max")
            ?.ifBlank { "qwen-vl-max" } ?: "qwen-vl-max"
        customAiChatModel = sp.getString(KEY_CUSTOM_AI_CHAT_MODEL, "deepseek-chat")
            ?.ifBlank { "deepseek-chat" } ?: "deepseek-chat"
        missionShareWebUrl = sp.getString(KEY_MISSION_WEB_URL, DEFAULT_MISSION_WEB_URL)
            ?.ifBlank { DEFAULT_MISSION_WEB_URL } ?: DEFAULT_MISSION_WEB_URL
        isOutfitScanEnabled = sp.getBoolean(KEY_OUTFIT_SCAN, false)
        isAutoShelfScanEnabled = sp.getBoolean(KEY_AUTO_SHELF_SCAN, false)
        detectorBackend = sp.getString(KEY_DETECTOR_BACKEND, null)?.let { name ->
            runCatching { DetectorBackend.valueOf(name) }.getOrNull()
        } ?: DetectorBackend.COCO_YOLO26
        isAutoIdentifyEnabled = sp.getBoolean(KEY_AUTO_IDENTIFY, true)
        isShowAllContoursEnabled = sp.getBoolean(KEY_SHOW_ALL_CONTOURS, true)
    }

    fun updateDetectorBackend(backend: DetectorBackend) {
        if (backend == DetectorBackend.HYBRID || backend == DetectorBackend.SHELF_SKU110K) {
            appContext?.let { ShelfProductDetector.resetCrashGuard(it) }
        }
        detectorBackend = backend
        save()
    }

    fun updateAutoIdentifyEnabled(enabled: Boolean) {
        isAutoIdentifyEnabled = enabled
        save()
    }

    fun updateShowAllContoursEnabled(enabled: Boolean) {
        isShowAllContoursEnabled = enabled
        save()
    }

    fun updateAutoShelfScanEnabled(enabled: Boolean) {
        isAutoShelfScanEnabled = enabled
        save()
    }

    fun updateOutfitScanEnabled(enabled: Boolean) {
        isOutfitScanEnabled = enabled
        save()
    }

    fun clearAllSettings(context: Context) {
        SecureKeyStore.clear(context)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().clear().apply()
        customAiBaseUrl = ""
        customAiApiKey = ""
        customAiVisionModel = "qwen-vl-max"
        customAiChatModel = "deepseek-chat"
        missionShareWebUrl = DEFAULT_MISSION_WEB_URL
        isOutfitScanEnabled = false
        isAutoShelfScanEnabled = false
        detectorBackend = DetectorBackend.COCO_YOLO26
        isAutoIdentifyEnabled = true
        isShowAllContoursEnabled = true
        isOfflineOnlyMode = false
        aiProvider = AiProvider.AUTO_RF
        init(context)
    }

    fun updateMissionShareWebUrl(url: String) {
        missionShareWebUrl = url.trim()
        save()
    }

    fun updateAiProvider(provider: AiProvider) {
        aiProvider = provider
        save()
    }

    fun updateOfflineOnlyMode(enabled: Boolean) {
        isOfflineOnlyMode = enabled
        save()
    }

    fun updateCustomAiConfig(
        baseUrl: String = customAiBaseUrl,
        apiKey: String = customAiApiKey,
        visionModel: String = customAiVisionModel,
        chatModel: String = customAiChatModel,
    ) {
        customAiBaseUrl = baseUrl
        customAiApiKey = apiKey
        customAiVisionModel = visionModel
        customAiChatModel = chatModel
        save()
    }

    fun clearCustomAiConfig() {
        customAiBaseUrl = ""
        customAiApiKey = ""
        customAiVisionModel = "qwen-vl-max"
        customAiChatModel = "deepseek-chat"
        save()
    }

    fun updateTutorialCompleted(done: Boolean) {
        hasCompletedTutorial = done
        save()
    }

    fun updateDisplayMode(mode: DisplayMode) {
        displayMode = mode
        save()
    }

    fun updateVisionMode(mode: VisionMode) {
        visionMode = mode
        save()
    }

    fun updateCalibration(newCalibration: GlassesCalibration) {
        calibration = newCalibration.copy(
            fovCrop = newCalibration.fovCrop.coerceIn(0.20f, 1.0f),
            offsetX = newCalibration.offsetX.coerceIn(-0.35f, 0.35f),
            offsetY = newCalibration.offsetY.coerceIn(-0.35f, 0.35f),
        )
        save()
    }

    fun resetCalibration() {
        updateCalibration(GlassesCalibration())
    }

    fun updateSoundEnabled(enabled: Boolean) {
        isSoundEnabled = enabled
        save()
    }

    fun updateVoiceEnabled(enabled: Boolean) {
        isVoiceEnabled = enabled
        save()
    }

    fun updateVibrationEnabled(enabled: Boolean) {
        isVibrationEnabled = enabled
        save()
    }

    fun updateBudgetEnabled(enabled: Boolean) {
        isBudgetEnabled = enabled
        save()
    }

    fun updateCyborgQuipsEnabled(enabled: Boolean) {
        isCyborgQuipsEnabled = enabled
        save()
    }

    fun updateVisorPalette(palette: VisorPalette) {
        visorPalette = palette
        T2Colors.activePalette = palette
        save()
    }

    fun updatePowerProfile(profile: PowerProfile?) {
        powerProfileOverride = profile
        save()
    }

    fun updateCameraFxMode(mode: CameraFxMode) {
        cameraFxMode = mode
        save()
    }

    fun updateCvTelemetryEnabled(enabled: Boolean) {
        isCvTelemetryEnabled = enabled
        save()
    }

    fun save() {
        prefs?.edit()?.apply {
            putString(KEY_DISPLAY_MODE, displayMode.name)
            putString(KEY_VISION_MODE, visionMode.name)
            putFloat(KEY_FOV_CROP, calibration.fovCrop)
            putFloat(KEY_OFFSET_X, calibration.offsetX)
            putFloat(KEY_OFFSET_Y, calibration.offsetY)
            putBoolean(KEY_SOUND, isSoundEnabled)
            putBoolean(KEY_VOICE, isVoiceEnabled)
            putBoolean(KEY_VOICE_INPUT, isVoiceInputEnabled)
            putBoolean(KEY_VIBRATION, isVibrationEnabled)
            putBoolean(KEY_BUDGET, isBudgetEnabled)
            putBoolean(KEY_HUMOR, isHumorEnabled)
            putBoolean(KEY_CYBORG_QUIPS, isCyborgQuipsEnabled)
            putString(KEY_VISOR_PALETTE, visorPalette.name)
            if (powerProfileOverride != null) {
                putString(KEY_POWER_PROFILE, powerProfileOverride!!.name)
            } else {
                remove(KEY_POWER_PROFILE)
            }
            putString(KEY_CAMERA_FX, cameraFxMode.name)
            putBoolean(KEY_CV_TELEMETRY, isCvTelemetryEnabled)
            putBoolean(KEY_TUTORIAL_DONE, hasCompletedTutorial)
            putString(KEY_AI_PROVIDER, aiProvider.name)
            putBoolean(KEY_OFFLINE_ONLY, isOfflineOnlyMode)
            putString(KEY_CUSTOM_AI_URL, customAiBaseUrl)
            remove(KEY_CUSTOM_AI_KEY)
            putString(KEY_CUSTOM_AI_VISION_MODEL, customAiVisionModel)
            putString(KEY_CUSTOM_AI_CHAT_MODEL, customAiChatModel)
            putString(KEY_MISSION_WEB_URL, missionShareWebUrl)
            putBoolean(KEY_OUTFIT_SCAN, isOutfitScanEnabled)
            putBoolean(KEY_AUTO_SHELF_SCAN, isAutoShelfScanEnabled)
            putString(KEY_DETECTOR_BACKEND, detectorBackend.name)
            putBoolean(KEY_AUTO_IDENTIFY, isAutoIdentifyEnabled)
            putBoolean(KEY_SHOW_ALL_CONTOURS, isShowAllContoursEnabled)
            apply()
        }
        SecureKeyStore.saveApiKey(appContext, customAiApiKey)
    }
}
