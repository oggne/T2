package com.retail.shelf.domain.game

import android.content.ClipboardManager
import android.content.Context
import android.util.Log
import com.android.installreferrer.api.InstallReferrerClient
import com.android.installreferrer.api.InstallReferrerStateListener

/**
 * Handles deferred deep-linking for incoming missions before app install:
 * 1) Google Play Install Referrer API (checked once on first launch).
 * 2) Clipboard fallback (T2MISSION:<token> copied from the static web page or messenger).
 */
object DeferredMissionChecker {

    private const val TAG = "DeferredMissionChecker"
    private const val PREFS_NAME = "t2_incoming_mission"
    private const val KEY_REFERRER_CHECKED = "referrer_checked"

    fun checkInstallReferrerOnce(context: Context, repo: IncomingMissionRepository) {
        val appCtx = context.applicationContext
        val sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (sp.getBoolean(KEY_REFERRER_CHECKED, false)) return

        runCatching {
            val client = InstallReferrerClient.newBuilder(appCtx).build()
            client.startConnection(object : InstallReferrerStateListener {
                override fun onInstallReferrerSetupFinished(responseCode: Int) {
                    runCatching {
                        if (responseCode == InstallReferrerClient.InstallReferrerResponse.OK) {
                            val referrer = client.installReferrer?.installReferrer
                            if (!referrer.isNullOrBlank()) {
                                repo.submitFromRaw(appCtx, referrer, "УСТАНОВКА ПО ССЫЛКЕ")
                            }
                        }
                    }.onFailure { err ->
                        Log.w(TAG, "Referrer read failed: ${err.message}")
                    }
                    sp.edit().putBoolean(KEY_REFERRER_CHECKED, true).apply()
                    runCatching { client.endConnection() }
                }

                override fun onInstallReferrerServiceDisconnected() {
                    // Wait for next attempt if referrer wasn't read yet
                }
            })
        }.onFailure { err ->
            Log.d(TAG, "InstallReferrer unavailable (non-Play device): ${err.message}")
            sp.edit().putBoolean(KEY_REFERRER_CHECKED, true).apply()
        }
    }

    fun checkClipboardForMission(context: Context, repo: IncomingMissionRepository) {
        runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            if (!cm.hasPrimaryClip()) return
            val clip = cm.primaryClip ?: return
            if (clip.itemCount <= 0) return
            val raw = clip.getItemAt(0).coerceToText(context)?.toString() ?: return
            if (!raw.contains("T2MISSION:", ignoreCase = false) &&
                !raw.contains("t2mission://", ignoreCase = true) &&
                !raw.contains("m=z") &&
                !raw.contains("m=u")
            ) {
                return
            }
            repo.submitFromRaw(context, raw, "БУФЕР ОБМЕНА")
        }
    }
}
