package com.retail.shelf.domain.manager

import android.content.Context
import android.os.Build
import com.retail.shelf.BuildConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Anonymized in-memory ring buffer + uncaught crash catcher for user bug reports.
 * Never logs API keys, images, or personal text.
 */
object AppDiagnosticsLog {

    private const val PREFS_NAME = "t2_crash_log"
    private const val KEY_LAST_CRASH = "last_crash"
    private const val MAX_EVENTS = 40
    private const val MAX_STACK_FRAMES = 8

    private val lock = Any()
    private val events = ArrayDeque<String>(MAX_EVENTS)
    @Volatile
    private var crashHandlerInstalled = false

    fun record(tag: String, message: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val line = "[$ts] $tag: ${message.take(140)}"
        synchronized(lock) {
            if (events.size >= MAX_EVENTS) events.removeFirst()
            events.addLast(line)
        }
    }

    fun installCrashHandler(context: Context) {
        if (crashHandlerInstalled) return
        crashHandlerInstalled = true
        val appCtx = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val trace = buildString {
                    appendLine("${throwable.javaClass.name}: ${throwable.message?.take(120)}")
                    throwable.stackTrace.take(MAX_STACK_FRAMES).forEach { frame ->
                        appendLine("  at ${frame.className}.${frame.methodName}(${frame.fileName}:${frame.lineNumber})")
                    }
                }.trim()
                appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_LAST_CRASH, trace)
                    .commit()
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun buildAnonymizedReport(context: Context): String {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastCrash = sp.getString(KEY_LAST_CRASH, null)
        val snapshot = synchronized(lock) { events.toList() }
        return formatReport(
            appVersion = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            androidRelease = Build.VERSION.RELEASE ?: "unknown",
            sdkInt = Build.VERSION.SDK_INT,
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            displayMode = SettingsManager.displayMode.name,
            powerProfile = SettingsManager.effectivePowerProfile.name,
            offlineOnly = SettingsManager.isOfflineOnlyMode,
            lastCrash = lastCrash,
            events = snapshot,
        )
    }

    fun formatReport(
        appVersion: String,
        versionCode: Int,
        androidRelease: String,
        sdkInt: Int,
        deviceModel: String,
        displayMode: String,
        powerProfile: String,
        offlineOnly: Boolean,
        lastCrash: String?,
        events: List<String>,
    ): String = buildString {
        appendLine("=== T2 ДИАГНОСТИКА ПОДДЕРЖКИ ===")
        appendLine("Версия: $appVersion ($versionCode)")
        appendLine("Android: $androidRelease (API $sdkInt)")
        appendLine("Устройство: $deviceModel")
        appendLine("Режим: $displayMode · Питание: $powerProfile · Офлайн: $offlineOnly")
        if (!lastCrash.isNullOrBlank()) {
            appendLine()
            appendLine("--- Последний сбой ---")
            appendLine(lastCrash.trim())
        }
        if (events.isNotEmpty()) {
            appendLine()
            appendLine("--- События (без персональных данных) ---")
            events.takeLast(25).forEach { appendLine(it) }
        }
        appendLine()
        append("Опишите проблему выше этой строки и отправьте в поддержку.")
    }

    fun clear(context: Context) {
        synchronized(lock) { events.clear() }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().apply()
    }
}
