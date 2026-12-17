package com.retail.shelf.domain.manager

import android.content.Context
import com.retail.shelf.data.ai.GeminiManager
import com.retail.shelf.data.speech.TtsManager
import com.retail.shelf.domain.game.OfflineAssistantParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ShoppingAssistantManager @Inject constructor(
    private val ttsManager: TtsManager,
    private val soundManager: SoundManager,
    private val geminiManager: GeminiManager
) {
    enum class AssistantState {
        IDLE,
        TARGET_DETECTED,
        AWAITING_CONFIRMATION,
        PROCESSING_PURCHASE,
        BUDGET_EXCEEDED,
        PLANNING_LIST
    }

    private val _state = MutableStateFlow(AssistantState.IDLE)
    val state: StateFlow<AssistantState> = _state.asStateFlow()

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var currentCandidate: TargetManager.TargetItem? = null
    
    val tacticalAdvice = MutableStateFlow<String?>(null)

    private val positiveKeywords = listOf("да", "беру", "покупаю", "конечно", "ага", "давай")
    private val negativeKeywords = listOf("нет", "не надо", "отмена", "стоп", "хватит")

    private val chatHistory = mutableListOf<GeminiManager.ChatMessage>()

    fun processVoiceCommand(command: String) {
        val normalized = command.lowercase()

        if (_state.value == AssistantState.PLANNING_LIST || (_state.value == AssistantState.IDLE && (normalized.startsWith("хочу") || normalized.contains("список") || normalized.contains("нужн") || normalized.contains("добавь")))) {
            
            if (_state.value == AssistantState.IDLE) {
                _state.value = AssistantState.PLANNING_LIST
                chatHistory.clear()
            }

            if (negativeKeywords.any { normalized.contains(it) } && _state.value == AssistantState.PLANNING_LIST) {
                if (normalized.contains("отмена") || normalized.contains("хватит")) {
                     cancelInteraction()
                     return
                }
            }

            scope.launch {
                soundManager.playSound(SoundManager.SoundType.TYPING)
                
                chatHistory.add(GeminiManager.ChatMessage("user", command))
                
                // Using TargetManager.targets to give context to AI if needed, 
                // but mostly we want AI to parse the user request into new items.
                // We need to expose a sendMessage method in GeminiManager that accepts history + context (simplified for T2)
                
                // For T2, GeminiManager.sendMessage might not exist with this signature yet. 
                // I will assume I need to add it or use analyzeText.
                // Re-using the prompt logic from G within GeminiManager for T2 is best.
                // I'll check GeminiManager first or add the method there.
                
                // Assuming GeminiManager.sendMessage(history, items) exists or I'll add it.
                // Let's defer strict type check and implement logic assuming I'll update GeminiManager.
                
                val result = geminiManager.sendChat(chatHistory) // I'll add this method
                
                result.onSuccess { responseText ->
                    chatHistory.add(GeminiManager.ChatMessage("assistant", responseText))
                    
                    var spokenText = responseText
                    
                    try {
                        val jsonStart = responseText.indexOf('[')
                        val jsonEnd = responseText.lastIndexOf(']')
                        
                        if (jsonStart != -1 && jsonEnd > jsonStart) {
                            val jsonStr = responseText.substring(jsonStart, jsonEnd + 1)
                            spokenText = responseText.substring(0, jsonStart).trim()
                            
                            val jsonArray = JSONArray(jsonStr)
                            
                            for (i in 0 until jsonArray.length()) {
                                val itemJson = jsonArray.getJSONObject(i)
                                val name = itemJson.getString("name")
                                val price = itemJson.optDouble("price", 0.0).toFloat()
                                val qty = itemJson.optDouble("quantity", 1.0).toFloat()
                                
                                val deptStr = itemJson.optString("department", "UNKNOWN").uppercase()
                                val department = try { TargetManager.Department.valueOf(deptStr) } catch (e: Exception) { TargetManager.Department.UNKNOWN }

                                val newItem = TargetManager.TargetItem(
                                    name = name, 
                                    quantity = qty, 
                                    estimatedPrice = price, 
                                    department = department
                                )
                                TargetManager.addTarget(newItem)
                            }
                            
                            soundManager.playSound(SoundManager.SoundType.UI_CLICK)
                            ttsManager.speak("Добавлено в список.")
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                    
                    ttsManager.speak(spokenText)
                    reset()
                }.onFailure {
                    val offlineReply = OfflineAssistantParser.parseCommand(command)
                    if (offlineReply.addedItems.isNotEmpty()) {
                        offlineReply.addedItems.forEach { TargetManager.addTarget(it) }
                        soundManager.playSound(SoundManager.SoundType.UI_CLICK)
                        ttsManager.speak("Офлайн: добавлено ${offlineReply.addedItems.size} поз.")
                    } else {
                        ttsManager.speak("Офлайн-режим: назовите товары для списка.")
                    }
                    reset()
                }
            }
            return
        }
    }

    private fun cancelInteraction() {
        scope.launch {
            ttsManager.speak("Отмена.")
            reset()
        }
    }

    fun reset() {
        _state.value = AssistantState.IDLE
        currentCandidate = null
    }
}
