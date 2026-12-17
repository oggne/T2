package com.retail.shelf.presentation.mission

import android.content.res.Configuration
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.retail.shelf.R
import com.retail.shelf.data.navigation.AriadneMapEngine
import com.retail.shelf.data.navigation.StoreMapStore
import com.retail.shelf.data.speech.TtsManager
import com.retail.shelf.domain.game.MissionEngine
import com.retail.shelf.domain.game.MissionOutcome
import com.retail.shelf.domain.game.PilotProfileManager
import com.retail.shelf.domain.manager.DisplayMode
import com.retail.shelf.domain.manager.SettingsManager
import com.retail.shelf.domain.manager.SoundManager
import com.retail.shelf.presentation.theme.T2ChamferCard
import com.retail.shelf.presentation.theme.T2ChamferSmall
import com.retail.shelf.presentation.theme.T2Colors
import com.retail.shelf.presentation.theme.T2Font
import com.retail.shelf.presentation.theme.T2SectionHeader
import com.retail.shelf.presentation.theme.T2TacticalButton
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

@HiltViewModel
class MissionCompleteViewModel @Inject constructor(
    private val missionEngine: MissionEngine,
    private val ariadneMapEngine: AriadneMapEngine,
    private val soundManager: SoundManager,
    private val ttsManager: TtsManager,
) : ViewModel() {
    val missionState = missionEngine.state
    val ariadneState = ariadneMapEngine.state

    fun playVictoryFinale() {
        soundManager.playSound(SoundManager.SoundType.MOLTEN_FINALE)
        soundManager.playHaptic(SoundManager.HapticPattern.EXTRACTION)
        ttsManager.speakTerminatorCatchphrase()
    }

    fun playFailureCue() {
        soundManager.playSound(SoundManager.SoundType.ERROR)
        soundManager.playHaptic(SoundManager.HapticPattern.ERROR)
    }

    fun saveCurrentStoreMap(storeName: String) {
        StoreMapStore.saveStore(storeName, ariadneMapEngine.exportMapSnapshot())
        soundManager.playSound(SoundManager.SoundType.UI_CLICK)
    }

    fun resumeHunting() {
        missionEngine.resumeHunting()
    }

    fun resetMission() {
        missionEngine.resetMission()
    }
}

@Composable
fun MissionCompleteScreen(
    onNewMission: () -> Unit,
    onResumeScan: () -> Unit,
    onOpenList: () -> Unit,
    viewModel: MissionCompleteViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val state by viewModel.missionState.collectAsState()
    val ariadneState by viewModel.ariadneState.collectAsState()
    val summary = state.summary
    val outcome = summary?.outcome ?: MissionOutcome.PERFECT_VICTORY

    var showSaveMapDialog by remember { mutableStateOf(false) }
    var mapSavedNotice by remember { mutableStateOf<String?>(null) }

    val isGlasses = SettingsManager.displayMode == DisplayMode.GLASSES_SEETHROUGH
    val rootBg = if (isGlasses) T2Colors.Black else T2Colors.Obsidian
    val cardBg = if (isGlasses) T2Colors.GlassGlasses else T2Colors.SurfaceCard

    LaunchedEffect(outcome) {
        when (outcome) {
            MissionOutcome.PERFECT_VICTORY -> viewModel.playVictoryFinale()
            MissionOutcome.FAILED -> viewModel.playFailureCue()
            MissionOutcome.PARTIAL_SUCCESS -> Unit
        }
    }

    val headerSection: @Composable () -> Unit = {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = summary?.codename ?: "ОПЕРАЦИЯ ЗАВЕРШЕНА",
                    color = T2Colors.TextMuted,
                    fontFamily = T2Font,
                    fontSize = 10.sp,
                    letterSpacing = 1.2.sp,
                )
                Text(
                    text = when (outcome) {
                        MissionOutcome.PERFECT_VICTORY -> "МИССИЯ ВЫПОЛНЕНА"
                        MissionOutcome.PARTIAL_SUCCESS -> "ЧАСТИЧНЫЙ УСПЕХ"
                        MissionOutcome.FAILED -> "ПРИКРЫТИЕ ПОД УГРОЗОЙ"
                    },
                    color = if (outcome == MissionOutcome.FAILED) T2Colors.RedBright else T2Colors.RedCore,
                    fontFamily = T2Font,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (isLandscape) 18.sp else 20.sp,
                )
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(T2Colors.Red, T2ChamferSmall),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = summary?.rank?.name ?: "S",
                    color = T2Colors.Black,
                    fontFamily = T2Font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 24.sp,
                )
            }
        }
    }

    val statsAndMissingSection: @Composable () -> Unit = {
        summary?.let { s ->
            Surface(
                color = cardBg,
                shape = T2ChamferCard,
                border = BorderStroke(0.9.dp, T2Colors.RedHairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    T2SectionHeader(title = "ОТЧЁТ СИСТЕМЫ")
                    val timeStr = "%02d:%02d".format(s.elapsedSeconds / 60, s.elapsedSeconds % 60)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatTile("ЦЕЛИ", "${s.acquiredCount} / ${s.totalCount}", Modifier.weight(1f))
                        StatTile("ВРЕМЯ", timeStr, Modifier.weight(1f))
                        StatTile("ДИСТАНЦИЯ", "${s.distanceMeters.toInt()} М", Modifier.weight(1f))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatTile("ПОТРАЧЕНО", "${s.spentBudget.toInt()} ₽", Modifier.weight(1f))
                        StatTile("ОТДЕЛЫ", "${s.departmentsVisited}", Modifier.weight(1f))
                        StatTile("ПРИКРЫТИЕ", "${s.coverIntegrity}%", Modifier.weight(1f))
                    }
                    val pilotProfile = PilotProfileManager.profile
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(T2Colors.SurfaceElevated, T2ChamferSmall)
                            .border(0.7.dp, T2Colors.RedHairline, T2ChamferSmall)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${pilotProfile.rank.code} ${pilotProfile.rank.titleRu}",
                            color = T2Colors.RedCore,
                            fontFamily = T2Font,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                        )
                        Text(
                            text = "+${s.xpEarned} XP · ВСЕГО ${pilotProfile.totalXp}",
                            color = T2Colors.RedBright,
                            fontFamily = T2Font,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                        )
                    }
                    mapSavedNotice?.let { savedName ->
                        Text(
                            text = "КАРТА БАЗЫ СОХРАНЕНА: $savedName",
                            color = T2Colors.RedBright,
                            fontFamily = T2Font,
                            fontSize = 10.sp,
                        )
                    }
                }
            }

            if (s.missingItems.isNotEmpty()) {
                Surface(
                    color = cardBg,
                    shape = T2ChamferSmall,
                    border = BorderStroke(0.8.dp, T2Colors.RedHairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        T2SectionHeader(title = "НЕ ДОБЫТО (${s.missingItems.size})")
                        Spacer(modifier = Modifier.height(6.dp))
                        s.missingItems.forEach { item ->
                            Text(
                                text = "• ${item.name.uppercase()} (${item.department.titleRu})",
                                color = T2Colors.TextSecondary,
                                fontFamily = T2Font,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    val actionsSection: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                summary?.let { s ->
                    T2TacticalButton(
                        text = "ПОДЕЛИТЬСЯ ДОСЬЕ",
                        isPrimary = false,
                        onClick = {
                            MissionDossierRenderer.renderAndShareDossier(
                                context = context,
                                summary = s,
                                mapNodes = ariadneState.nodes,
                                mapEdges = ariadneState.edges,
                                exitPath = ariadneState.shortestExitPath,
                            )
                        },
                        leadingIcon = {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                T2TacticalButton(
                    text = "КАРТА БАЗЫ",
                    isPrimary = false,
                    onClick = { showSaveMapDialog = true },
                    leadingIcon = {
                        Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(14.dp))
                    },
                    modifier = Modifier.weight(1f),
                )
            }

            if (outcome != MissionOutcome.PERFECT_VICTORY && (summary?.missingItems?.isNotEmpty() == true)) {
                T2TacticalButton(
                    text = if (outcome == MissionOutcome.PARTIAL_SUCCESS) "ДОСОБРАТЬ ОСТАВШЕЕСЯ" else "ПЕРЕЗАГРУЗИТЬ ОПЕРАЦИЮ",
                    isPrimary = true,
                    onClick = {
                        viewModel.resumeHunting()
                        onResumeScan()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                T2TacticalButton(
                    text = "НОВАЯ МИССИЯ",
                    isPrimary = outcome == MissionOutcome.PERFECT_VICTORY,
                    onClick = {
                        viewModel.resetMission()
                        onNewMission()
                    },
                    modifier = Modifier.weight(1f),
                )
                T2TacticalButton(
                    text = "СПИСОК",
                    isPrimary = false,
                    onClick = onOpenList,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    if (isLandscape) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(rootBg)
                .statusBarsPadding()
                .navigationBarsPadding()
                .displayCutoutPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(0.45f)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (outcome == MissionOutcome.PERFECT_VICTORY) {
                    MoltenMetalThumbsUpScene(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "«Я ВЕРНУСЬ ЗА СДАЧЕЙ»",
                        color = Color(0xFFFFA834),
                        fontFamily = T2Font,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        letterSpacing = 2.5.sp,
                    )
                } else if (outcome == MissionOutcome.FAILED) {
                    FailedGlitchBanner()
                } else {
                    Surface(
                        color = cardBg,
                        shape = T2ChamferCard,
                        border = BorderStroke(1.dp, T2Colors.RedBright),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "СБОР ЦЕЛЕЙ НЕ ЗАВЕРШЁН",
                                color = T2Colors.RedCore,
                                fontFamily = T2Font,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                letterSpacing = 1.2.sp,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "СОБРАНО ${summary?.acquiredCount ?: 0} ИЗ ${summary?.totalCount ?: 0}. МОЖНО ВЕРНУТЬСЯ В ВИЗОР.",
                                color = T2Colors.TextSecondary,
                                fontFamily = T2Font,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(0.55f)
                    .fillMaxHeight(),
            ) {
                headerSection()
                Spacer(modifier = Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    statsAndMissingSection()
                }
                Spacer(modifier = Modifier.height(8.dp))
                actionsSection()
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(rootBg)
                .statusBarsPadding()
                .navigationBarsPadding()
                .displayCutoutPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            headerSection()
            Spacer(modifier = Modifier.height(12.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (outcome == MissionOutcome.PERFECT_VICTORY) {
                    MoltenMetalThumbsUpScene()
                    Text(
                        text = "«Я ВЕРНУСЬ ЗА СДАЧЕЙ»",
                        color = Color(0xFFFFA834),
                        fontFamily = T2Font,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        letterSpacing = 2.5.sp,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                } else if (outcome == MissionOutcome.FAILED) {
                    FailedGlitchBanner()
                }
                statsAndMissingSection()
            }
            Spacer(modifier = Modifier.height(10.dp))
            actionsSection()
        }
    }

    if (showSaveMapDialog) {
        var storeNameDraft by remember {
            mutableStateOf(StoreMapStore.activeStoreName ?: "МАГАЗИН #${StoreMapStore.savedStoreNames.size + 1}")
        }
        AlertDialog(
            onDismissRequest = { showSaveMapDialog = false },
            containerColor = T2Colors.SurfaceCard,
            shape = T2ChamferCard,
            titleContentColor = T2Colors.RedBright,
            textContentColor = T2Colors.TextPrimary,
            title = { T2SectionHeader(title = "СОХРАНИТЬ КАРТУ БАЗЫ") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Нить Ариадны сохранит найденные отделы для мгновенной навигации при следующем визите.",
                        color = T2Colors.TextSecondary,
                        fontFamily = T2Font,
                        fontSize = 11.sp,
                    )
                    OutlinedTextField(
                        value = storeNameDraft,
                        onValueChange = { storeNameDraft = it },
                        singleLine = true,
                        textStyle = TextStyle(color = T2Colors.TextPrimary, fontFamily = T2Font),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = T2Colors.RedBright,
                            unfocusedBorderColor = T2Colors.RedHairline,
                        ),
                    )
                }
            },
            confirmButton = {
                T2TacticalButton(
                    text = "СОХРАНИТЬ",
                    isPrimary = true,
                    onClick = {
                        val clean = storeNameDraft.trim()
                        if (clean.isNotEmpty()) {
                            viewModel.saveCurrentStoreMap(clean)
                            mapSavedNotice = clean.uppercase()
                        }
                        showSaveMapDialog = false
                    },
                )
            },
            dismissButton = {
                TextButton(onClick = { showSaveMapDialog = false }) {
                    Text("ОТМЕНА", color = T2Colors.TextMuted, fontFamily = T2Font)
                }
            },
        )
    }
}

@Composable
private fun MoltenMetalThumbsUpScene(
    modifier: Modifier = Modifier
        .fillMaxWidth()
        .height(280.dp),
) {
    var startSink by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        startSink = true
    }

    val sinkProgress by animateFloatAsState(
        targetValue = if (startSink) 0.56f else 0.0f,
        animationSpec = tween(durationMillis = 5500, easing = FastOutSlowInEasing),
        label = "handSink",
    )

    val infinite = rememberInfiniteTransition(label = "molten")
    val emberPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "emberPhase",
    )
    val wavePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
        label = "wavePhase",
    )

    val embers = remember {
        List(28) { idx ->
            Triple(
                ((idx * 37) % 100) / 100f,
                ((idx * 53) % 100) / 100f,
                2.5f + (idx % 4) * 1.4f,
            )
        }
    }

    Box(
        modifier = modifier
            .clipToBounds()
            .background(Color.Black, T2ChamferCard)
            .border(1.dp, Color(0x88FF6A00), T2ChamferCard),
    ) {
        // Sinking T-800 chrome hand
        Image(
            painter = painterResource(id = R.drawable.t2_thumbs_up_hand),
            contentDescription = "Кибер-рука с жестом большой палец вверх",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .size(230.dp)
                .offset { IntOffset(0, (sinkProgress * 150.dp.toPx()).roundToInt()) },
        )

        // Animated molten steel pool + rising embers drawn in front of lower arm
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val poolTop = h * 0.67f

            // Ambient heat glow rising from pool
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color(0x33FF4500),
                        Color(0xCCFF6D00),
                    ),
                    startY = h * 0.35f,
                    endY = poolTop + 12f,
                ),
            )

            // Liquid molten steel surface wave
            val wavePath = Path().apply {
                moveTo(0f, h)
                lineTo(0f, poolTop)
                val steps = 28
                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    val x = t * w
                    val y = poolTop + sin(t * 9f + wavePhase) * 4.dp.toPx()
                    lineTo(x, y)
                }
                lineTo(w, h)
                close()
            }

            drawPath(
                path = wavePath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFFFFF3A1),
                        Color(0xFFFF8C00),
                        Color(0xFFD9230F),
                        Color(0xFF4A0600),
                    ),
                    startY = poolTop - 6f,
                    endY = h,
                ),
            )

            // Rising glowing embers
            for ((rx, offset, radius) in embers) {
                val cycle = (emberPhase + offset) % 1f
                val ex = rx * w + sin(cycle * 6f + rx * 10f) * 14f
                val ey = poolTop - cycle * (h * 0.62f)
                val alpha = (1f - cycle).coerceIn(0f, 1f)
                drawCircle(
                    color = Color(0xFFFFB74D).copy(alpha = alpha),
                    radius = radius,
                    center = Offset(ex, ey),
                )
            }
        }
    }
}

@Composable
private fun FailedGlitchBanner() {
    val infinite = rememberInfiniteTransition(label = "glitch")
    val flicker by infinite.animateFloat(
        initialValue = 0.3f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(240, easing = LinearEasing), RepeatMode.Reverse),
        label = "flicker",
    )
    Surface(
        color = T2Colors.Red.copy(alpha = 0.18f),
        shape = T2ChamferCard,
        border = BorderStroke(1.2.dp, T2Colors.RedBright.copy(alpha = flicker)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "TERMINATION PROTOCOL INTERRUPTED",
                color = T2Colors.RedCore,
                fontFamily = T2Font,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                letterSpacing = 1.4.sp,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "ЛИМИТ ВРЕМЕНИ ИЛИ ПРИКРЫТИЕ НАРУШЕНО",
                color = T2Colors.TextSecondary,
                fontFamily = T2Font,
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(T2Colors.SurfaceElevated, T2ChamferSmall)
            .border(0.7.dp, T2Colors.RedSubtle, T2ChamferSmall)
            .padding(horizontal = 8.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            color = T2Colors.TextMuted,
            fontFamily = T2Font,
            fontSize = 9.sp,
            letterSpacing = 0.8.sp,
            maxLines = 1,
        )
        Text(
            text = value,
            color = T2Colors.RedCore,
            fontFamily = T2Font,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            maxLines = 1,
        )
    }
}
