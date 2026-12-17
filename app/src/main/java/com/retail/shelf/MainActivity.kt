package com.retail.shelf

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Surface
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.retail.shelf.data.ai.AiEndpointResolver
import com.retail.shelf.data.ai.AiQuickConfigCodec
import com.retail.shelf.data.ai.GeminiManager
import com.retail.shelf.data.media.ShortsRecordService
import com.retail.shelf.data.media.ShortsRecorderState
import com.retail.shelf.domain.game.DeferredMissionChecker
import com.retail.shelf.domain.game.IncomingMissionRepository
import com.retail.shelf.domain.game.MissionEngine
import com.retail.shelf.domain.manager.AppDiagnosticsLog
import com.retail.shelf.domain.manager.SettingsManager
import com.retail.shelf.domain.manager.TargetManager
import com.retail.shelf.presentation.camera.CameraScreen
import com.retail.shelf.presentation.list.ListScreen
import com.retail.shelf.presentation.mission.MissionCompleteScreen
import com.retail.shelf.presentation.theme.T2ChamferCard
import com.retail.shelf.presentation.theme.T2ChamferSmall
import com.retail.shelf.presentation.theme.T2Colors
import com.retail.shelf.presentation.theme.T2Font
import com.retail.shelf.presentation.theme.T2SectionHeader
import com.retail.shelf.presentation.theme.T2TacticalButton
import com.retail.shelf.presentation.theme.T2Theme
import com.retail.shelf.presentation.tutorial.PhonebookTutorialScreen
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var incomingMissionRepository: IncomingMissionRepository

    @Inject
    lateinit var missionEngine: MissionEngine

    @Inject
    lateinit var geminiManager: GeminiManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(Color.BLACK),
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        handleIncomingIntent(intent)
        DeferredMissionChecker.checkInstallReferrerOnce(this, incomingMissionRepository)

        val startDest = if (SettingsManager.hasCompletedTutorial) "scan" else "tutorial"

        setContent {
            T2Theme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = T2Colors.Black,
                ) {
                    val navController = rememberNavController()
                    val pendingMission by incomingMissionRepository.pendingMission.collectAsState()

                    NavHost(navController = navController, startDestination = startDest) {
                        composable("tutorial") {
                            PhonebookTutorialScreen(
                                onStartMission = {
                                    navController.navigate("scan") {
                                        popUpTo("tutorial") { inclusive = true }
                                    }
                                },
                            )
                        }
                        composable("scan") {
                            CameraScreen(
                                onNavigateToList = { navController.navigate("list") },
                                onMissionFinished = {
                                    navController.navigate("mission_complete") {
                                        launchSingleTop = true
                                    }
                                },
                                onExitApp = { exitAppCleanly() },
                            )
                        }
                        composable("list") {
                            ListScreen(
                                navController = navController,
                                onNavigateToTutorial = { navController.navigate("tutorial") },
                                onExitApp = { exitAppCleanly() },
                            )
                        }
                        composable("mission_complete") {
                            MissionCompleteScreen(
                                onNewMission = {
                                    navController.navigate("tutorial") {
                                        popUpTo(0) { inclusive = true }
                                    }
                                },
                                onResumeScan = {
                                    navController.navigate("scan") {
                                        popUpTo("scan") { inclusive = true }
                                    }
                                },
                                onOpenList = {
                                    navController.navigate("list")
                                },
                            )
                        }
                    }

                    pendingMission?.let { pending ->
                        val payload = pending.payload
                        AlertDialog(
                            onDismissRequest = { incomingMissionRepository.dismissPending(this@MainActivity) },
                            containerColor = T2Colors.SurfaceCard,
                            shape = T2ChamferCard,
                            titleContentColor = T2Colors.RedBright,
                            textContentColor = T2Colors.TextPrimary,
                            title = {
                                T2SectionHeader(title = "ВХОДЯЩАЯ ДИРЕКТИВА · ${pending.sourceLabel}")
                            },
                            text = {
                                Column(
                                    modifier = Modifier
                                        .heightIn(max = 360.dp)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = payload.title.uppercase(),
                                        color = T2Colors.RedCore,
                                        fontFamily = T2Font,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                    )
                                    Text(
                                        text = buildString {
                                            append("ОТ: ${payload.sender}")
                                            if (payload.budget > 0f) {
                                                append(" · БЮДЖЕТ ${payload.budget.toInt()} ₽")
                                            }
                                        },
                                        color = T2Colors.TextSecondary,
                                        fontFamily = T2Font,
                                        fontSize = 11.sp,
                                    )
                                    if (payload.note.isNotBlank()) {
                                        Text(
                                            text = "«${payload.note}»",
                                            color = T2Colors.TextPrimary,
                                            fontFamily = T2Font,
                                            fontSize = 11.sp,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(T2Colors.SurfaceElevated, T2ChamferSmall)
                                                .padding(8.dp),
                                        )
                                    }
                                    payload.items.take(12).forEachIndexed { idx, item ->
                                        val qtyStr = if (item.quantity > 1f) " ×${item.quantity.toInt()}" else ""
                                        val priceStr = if (item.price > 0f) " · ~${item.price.toInt()} ₽" else ""
                                        Text(
                                            text = "${idx + 1}. ${item.name}$qtyStr$priceStr",
                                            color = T2Colors.TextPrimary,
                                            fontFamily = T2Font,
                                            fontSize = 11.sp,
                                        )
                                    }
                                    if (payload.items.size > 12) {
                                        Text(
                                            text = "+ ещё ${payload.items.size - 12} поз.",
                                            color = T2Colors.TextMuted,
                                            fontFamily = T2Font,
                                            fontSize = 10.sp,
                                        )
                                    }
                                }
                            },
                            confirmButton = {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    T2TacticalButton(
                                        text = "ПРИНЯТЬ МИССИЮ (${payload.items.size})",
                                        isPrimary = true,
                                        onClick = {
                                            incomingMissionRepository.acceptPending(
                                                context = this@MainActivity,
                                                replaceCurrent = true,
                                                missionEngine = missionEngine,
                                            )
                                            navController.navigate("scan") {
                                                popUpTo(0) { inclusive = false }
                                                launchSingleTop = true
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        TextButton(
                                            onClick = {
                                                incomingMissionRepository.acceptPending(
                                                    context = this@MainActivity,
                                                    replaceCurrent = false,
                                                    missionEngine = missionEngine,
                                                )
                                                navController.navigate("list")
                                            },
                                        ) {
                                            Text("ДОБАВИТЬ К ТЕКУЩЕЙ", color = T2Colors.RedBright, fontFamily = T2Font, fontSize = 10.sp)
                                        }
                                        Spacer(modifier = Modifier.weight(1f))
                                        TextButton(
                                            onClick = { incomingMissionRepository.dismissPending(this@MainActivity) },
                                        ) {
                                            Text("ОТКЛОНИТЬ", color = T2Colors.TextMuted, fontFamily = T2Font, fontSize = 10.sp)
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            DeferredMissionChecker.checkClipboardForMission(this, incomingMissionRepository)
        }
    }

    private fun exitAppCleanly() {
        if (ShortsRecorderState.state.value.isRecording) {
            runCatching {
                startService(
                    Intent(this, ShortsRecordService::class.java).apply {
                        action = ShortsRecordService.ACTION_STOP
                    },
                )
            }
        }
        TargetManager.persist()
        SettingsManager.save()
        finishAffinity()
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val raw = intent?.dataString ?: intent?.getStringExtra(Intent.EXTRA_TEXT)
        if (raw.isNullOrBlank()) return

        if (raw.startsWith(AiQuickConfigCodec.QR_PREFIX)) {
            val cfg = AiQuickConfigCodec.decodeQrPayload(raw)
            val isTrustedBaseUrl = cfg != null && AiEndpointResolver.presets.any {
                it.baseUrl.equals(cfg.baseUrl.trim(), ignoreCase = true)
            }
            if (cfg != null && isTrustedBaseUrl) {
                SettingsManager.updateOfflineOnlyMode(false)
                SettingsManager.updateAiProvider(SettingsManager.AiProvider.CUSTOM)
                SettingsManager.updateCustomAiConfig(
                    baseUrl = cfg.baseUrl,
                    apiKey = cfg.apiKey,
                    visionModel = cfg.visionModel,
                    chatModel = cfg.chatModel,
                )
                geminiManager.clearBlockedGroups()
                AppDiagnosticsLog.record("AI_CFG", "Applied ${cfg.presetId} (${cfg.visionModel})")
                Toast.makeText(
                    this,
                    "AI подключён: ${cfg.presetId} (${cfg.visionModel})",
                    Toast.LENGTH_LONG,
                ).show()
            }
            return
        }

        incomingMissionRepository.submitFromRaw(
            context = this,
            raw = raw,
            sourceLabel = "ССЫЛКА МИССИИ",
            forceShow = true,
        )
    }
}
