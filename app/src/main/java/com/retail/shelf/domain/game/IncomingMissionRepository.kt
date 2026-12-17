package com.retail.shelf.domain.game

import android.content.Context
import com.retail.shelf.domain.manager.SettingsManager
import com.retail.shelf.domain.manager.TargetManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class IncomingMissionRepository @Inject constructor() {

    data class PendingMission(
        val token: String,
        val payload: MissionLinkCodec.SharedMissionPayload,
        val sourceLabel: String,
    )

    private val _pendingMission = MutableStateFlow<PendingMission?>(null)
    val pendingMission: StateFlow<PendingMission?> = _pendingMission.asStateFlow()

    fun submitFromRaw(
        context: Context,
        raw: String?,
        sourceLabel: String,
        forceShow: Boolean = false,
    ): Boolean {
        if (raw.isNullOrBlank()) return false
        val token = MissionLinkCodec.extractToken(raw) ?: return false
        val payload = MissionLinkCodec.decodeToken(token) ?: return false

        val lastHandled = prefs(context).getString(KEY_LAST_HANDLED_TOKEN, null)
        if (!forceShow && token == lastHandled) {
            return false
        }

        _pendingMission.value = PendingMission(
            token = token,
            payload = payload,
            sourceLabel = sourceLabel,
        )
        return true
    }

    fun acceptPending(
        context: Context,
        replaceCurrent: Boolean,
        missionEngine: MissionEngine,
    ) {
        val pending = _pendingMission.value ?: return
        markTokenHandled(context, pending.token)
        _pendingMission.value = null

        val items = pending.payload.items.map {
            TargetManager.TargetItem(
                name = it.name,
                quantity = it.quantity,
                estimatedPrice = it.price,
                department = it.department,
            )
        }
        if (replaceCurrent) {
            val budget = if (pending.payload.budget > 0f) {
                pending.payload.budget
            } else {
                TargetManager.totalBudget
            }
            val preset = MissionPreset(
                id = "shared_${pending.token.take(8)}",
                codename = pending.payload.title.uppercase(),
                subtitle = "ОТ: ${pending.payload.sender}",
                budgetRub = budget,
                items = items,
            )
            missionEngine.startMission(preset, MissionDifficulty.STANDARD)
        } else {
            items.forEach { TargetManager.addTarget(it) }
            if (pending.payload.budget > 0f) {
                TargetManager.updateBudget(pending.payload.budget)
            }
        }
        SettingsManager.updateTutorialCompleted(true)
    }

    fun dismissPending(context: Context) {
        val pending = _pendingMission.value ?: return
        markTokenHandled(context, pending.token)
        _pendingMission.value = null
    }

    private fun markTokenHandled(context: Context, token: String) {
        prefs(context).edit().putString(KEY_LAST_HANDLED_TOKEN, token).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val PREFS_NAME = "t2_incoming_mission"
        private const val KEY_LAST_HANDLED_TOKEN = "last_handled_token"
    }
}
