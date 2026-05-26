package com.retail.shelf.domain.manager

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.retail.shelf.domain.model.VisionMode

object SettingsManager {
    // Feature Flags & Settings
    var isBudgetEnabled by mutableStateOf(true)
    var isHumorEnabled by mutableStateOf(false) // Default off for T2 (Professional)
    var isVoiceEnabled by mutableStateOf(true)
    var isVoiceInputEnabled by mutableStateOf(true)
    var isVibrationEnabled by mutableStateOf(true)
    var isArEnabled by mutableStateOf(false) // Disabled for T2 initially
    var isRedFilterEnabled by mutableStateOf(false)

    enum class AiProvider { DEEPSEEK, GROK }
    var aiProvider by mutableStateOf(AiProvider.GROK)

    /** On-device vision: YOLO26n (light) or YOLO26s-seg (full). */
    var visionMode by mutableStateOf(VisionMode.LIGHT)
}
