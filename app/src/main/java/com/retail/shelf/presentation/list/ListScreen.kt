package com.retail.shelf.presentation.list

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import com.retail.shelf.data.ai.AiEndpointResolver
import com.retail.shelf.data.ai.AiQuickConfigCodec
import com.retail.shelf.data.ai.GeminiManager
import com.retail.shelf.data.navigation.StoreMapStore
import com.retail.shelf.data.vision.PriceHistoryStore
import com.retail.shelf.data.vision.PriceTagParser
import com.retail.shelf.domain.game.MissionLinkCodec
import com.retail.shelf.domain.game.OfflineAssistantParser
import com.retail.shelf.domain.game.PilotProfileManager
import com.retail.shelf.domain.game.ShoppingListImporter
import com.retail.shelf.domain.game.WeeklyGroceryPlanner
import com.retail.shelf.domain.manager.AppDiagnosticsLog
import com.retail.shelf.domain.manager.CameraFxMode
import com.retail.shelf.domain.manager.DisplayMode
import com.retail.shelf.domain.manager.PowerProfile
import com.retail.shelf.domain.manager.SettingsManager
import com.retail.shelf.domain.manager.TargetManager
import com.retail.shelf.domain.manager.VoiceInputManager
import com.retail.shelf.domain.model.VisionMode
import com.retail.shelf.presentation.theme.T2ChamferCard
import com.retail.shelf.presentation.theme.T2ChamferSmall
import com.retail.shelf.presentation.theme.T2Colors
import com.retail.shelf.presentation.theme.T2Font
import com.retail.shelf.presentation.theme.T2SectionHeader
import com.retail.shelf.presentation.theme.T2SegmentedToggle
import com.retail.shelf.presentation.theme.T2TacticalButton
import com.retail.shelf.presentation.theme.VisorPalette
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ListScreen(
    navController: NavController,
    onNavigateToTutorial: () -> Unit = { navController.navigate("tutorial") },
    onExitApp: () -> Unit = {},
) {
    val context = LocalContext.current
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val targets = TargetManager.targets
    val completed = TargetManager.completedTargets
    val totalBudget = TargetManager.totalBudget
    val spentBudget = TargetManager.spentBudget
    val isGlasses = SettingsManager.displayMode == DisplayMode.GLASSES_SEETHROUGH

    var showSettingsDialog by remember { mutableStateOf(false) }
    var showBudgetDialog by remember { mutableStateOf(false) }
    var showAssistantDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var showShareMissionDialog by remember { mutableStateOf(false) }
    var showExitConfirmDialog by remember { mutableStateOf(false) }
    var showWeeklyPlannerDialog by remember { mutableStateOf(false) }
    var showPriceHistoryDialog by remember { mutableStateOf(false) }

    var newItemName by remember { mutableStateOf("") }
    var newItemPrice by remember { mutableStateOf("") }

    val voiceInputManager = remember { VoiceInputManager(context) }
    val isListening by voiceInputManager.isListening.collectAsState()
    val recognitionResult by voiceInputManager.recognitionState.collectAsState()

    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val audioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            hasAudioPermission = granted
            if (granted) {
                voiceInputManager.init()
                voiceInputManager.startListening()
            }
        },
    )

    LaunchedEffect(Unit) { voiceInputManager.init() }
    DisposableEffect(Unit) { onDispose { voiceInputManager.destroy() } }

    LaunchedEffect(recognitionResult) {
        val currentResult = recognitionResult
        if (currentResult != null && !currentResult.startsWith("ERROR")) {
            newItemName = currentResult
            voiceInputManager.clearState()
        }
    }

    val priceHistoryRevision = PriceHistoryStore.revision
    val forecast = WeeklyGroceryPlanner.computeBudgetForecast(
        targets = targets,
        spentBudget = spentBudget,
        totalBudget = totalBudget,
        budgetEnabled = SettingsManager.isBudgetEnabled,
    )
    val plannedSum = forecast.pendingEstimatedRub
    val projectedTotal = forecast.projectedTotalRub
    val isOverBudget = forecast.isProjectedOverBudget
    val totalCount = targets.size + completed.size
    val progress = if (totalCount > 0) completed.size.toFloat() / totalCount.toFloat() else 0f

    val geminiManager = remember { GeminiManager() }
    val coroutineScope = rememberCoroutineScope()
    var chatHistory by remember { mutableStateOf(listOf<GeminiManager.ChatMessage>()) }
    var chatInput by remember { mutableStateOf("") }
    var isAiLoading by remember { mutableStateOf(false) }
    val chatListState = rememberLazyListState()

    LaunchedEffect(chatHistory.size) {
        if (chatHistory.isNotEmpty()) {
            chatListState.animateScrollToItem(chatHistory.size - 1)
        }
    }

    val addManualItem = {
        val trimmed = newItemName.trim()
        if (trimmed.isNotEmpty()) {
            val price = newItemPrice.replace(",", ".").toFloatOrNull() ?: 0f
            TargetManager.addTarget(trimmed, price = price)
            newItemName = ""
            newItemPrice = ""
        }
    }

    val rootBg = if (isGlasses) T2Colors.Black else T2Colors.Obsidian
    val cardBg = if (isGlasses) T2Colors.GlassGlasses else T2Colors.SurfaceCard

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(rootBg),
    ) {
        // Subtle atmospheric top crimson glow in phone mode only (transparent #000000 on glasses)
        if (!isGlasses) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            T2Colors.Red.copy(alpha = 0.09f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.5f, 0f),
                        radius = size.width * 0.95f,
                    ),
                )
            }
        }

        val telemetryCard: @Composable () -> Unit = {
            Surface(
                color = cardBg,
                shape = T2ChamferCard,
                border = BorderStroke(0.9.dp, T2Colors.RedHairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .drawBehind {
                            drawLine(
                                color = T2Colors.RedBright,
                                start = Offset(0f, 12.dp.toPx()),
                                end = Offset(0f, size.height - 6.dp.toPx()),
                                strokeWidth = 3.dp.toPx(),
                            )
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "T2 // СПИСОК ЦЕЛЕЙ",
                                color = T2Colors.TextSecondary,
                                fontFamily = T2Font,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                letterSpacing = 1.4.sp,
                            )
                            Text(
                                text = "ВЫПОЛНЕНО ${completed.size} ИЗ $totalCount",
                                color = T2Colors.RedCore,
                                fontFamily = T2Font,
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp,
                                letterSpacing = 1.sp,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(T2ChamferSmall)
                                    .background(T2Colors.SurfaceElevated, T2ChamferSmall)
                                    .border(0.8.dp, T2Colors.RedHairline, T2ChamferSmall)
                                    .clickable { showShareMissionDialog = true },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = "Отправить миссию",
                                    tint = T2Colors.RedBright,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(T2ChamferSmall)
                                    .background(T2Colors.SurfaceElevated, T2ChamferSmall)
                                    .border(0.8.dp, T2Colors.RedHairline, T2ChamferSmall)
                                    .clickable { showImportDialog = true },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentPaste,
                                    contentDescription = "Импорт списка",
                                    tint = T2Colors.RedBright,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            T2TacticalButton(
                                text = "МИССИИ",
                                isPrimary = false,
                                onClick = onNavigateToTutorial,
                            )
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(T2ChamferSmall)
                                    .background(T2Colors.SurfaceElevated, T2ChamferSmall)
                                    .border(0.8.dp, T2Colors.RedHairline, T2ChamferSmall)
                                    .clickable { showSettingsDialog = true },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Settings,
                                    contentDescription = "Настройки",
                                    tint = T2Colors.RedBright,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(T2ChamferSmall)
                                    .background(T2Colors.SurfaceElevated, T2ChamferSmall)
                                    .border(0.8.dp, T2Colors.RedHairline, T2ChamferSmall)
                                    .clickable { showExitConfirmDialog = true },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PowerSettingsNew,
                                    contentDescription = "Выход из приложения",
                                    tint = T2Colors.RedBright,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    val segments = 16
                    val filled = (progress * segments).roundToInt()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        for (i in 0 until segments) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(4.dp)
                                    .background(if (i < filled) T2Colors.RedBright else T2Colors.RedSubtle),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TelemetryCell(
                            label = "ЛИМИТ",
                            value = if (SettingsManager.isBudgetEnabled) "${totalBudget.toInt()} ₽" else "ВЫКЛ",
                            highlight = isOverBudget,
                            modifier = Modifier
                                .weight(1f)
                                .clickable(enabled = SettingsManager.isBudgetEnabled) { showBudgetDialog = true },
                        )
                        TelemetryCell(
                            label = "ПРОГНОЗ",
                            value = "${projectedTotal.toInt()} ₽",
                            highlight = isOverBudget,
                            modifier = Modifier.weight(1f),
                        )
                        TelemetryCell(
                            label = if (SettingsManager.isBudgetEnabled) "ОСТАТОК" else "В КОРЗИНЕ",
                            value = if (SettingsManager.isBudgetEnabled) {
                                "${forecast.remainingAfterPlanRub.toInt()} ₽"
                            } else {
                                "${spentBudget.toInt()} ₽"
                            },
                            highlight = isOverBudget,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    if (spentBudget > 0f || plannedSum > 0f) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "В КОРЗИНЕ: ${spentBudget.toInt()} ₽ · ОСТАЛОСЬ КУПИТЬ: ~${plannedSum.toInt()} ₽",
                            color = T2Colors.TextSecondary,
                            fontFamily = T2Font,
                            fontSize = 10.sp,
                            letterSpacing = 0.6.sp,
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        T2TacticalButton(
                            text = "НА НЕДЕЛЮ",
                            isPrimary = false,
                            onClick = { showWeeklyPlannerDialog = true },
                            modifier = Modifier.weight(1f),
                        )
                        T2TacticalButton(
                            text = "ЦЕНЫ И ЧЕКИ",
                            isPrimary = false,
                            onClick = { showPriceHistoryDialog = true },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    if (isOverBudget) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "ПРЕВЫШЕНИЕ БЮДЖЕТА: +${(projectedTotal - totalBudget).toInt()} ₽",
                            color = T2Colors.RedCore,
                            fontFamily = T2Font,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            letterSpacing = 1.0.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(T2Colors.Red.copy(alpha = 0.25f), T2ChamferSmall)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }

                    val pilot = PilotProfileManager.profile
                    val activeStore = StoreMapStore.activeStoreName
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(T2ChamferSmall)
                            .background(T2Colors.SurfaceElevated.copy(alpha = 0.7f), T2ChamferSmall)
                            .border(0.7.dp, T2Colors.RedSubtle, T2ChamferSmall)
                            .clickable { showPriceHistoryDialog = true }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${pilot.rank.code} ${pilot.rank.titleRu} · ${pilot.totalXp} XP",
                            color = T2Colors.TextSecondary,
                            fontFamily = T2Font,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = activeStore?.let { "МАГАЗИН: $it" } ?: "МАГАЗИН: ${PriceHistoryStore.activeStoreName}",
                            color = T2Colors.RedBright,
                            fontFamily = T2Font,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        val quickAddBar: @Composable () -> Unit = {
            Surface(
                color = cardBg,
                shape = T2ChamferSmall,
                border = BorderStroke(0.8.dp, T2Colors.RedHairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BasicTextField(
                        value = newItemName,
                        onValueChange = { newItemName = it },
                        singleLine = true,
                        cursorBrush = SolidColor(T2Colors.RedBright),
                        textStyle = TextStyle(color = T2Colors.TextPrimary, fontFamily = T2Font, fontSize = 14.sp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { addManualItem() }),
                        decorationBox = { inner ->
                            Box(modifier = Modifier.padding(vertical = 6.dp)) {
                                if (newItemName.isEmpty()) {
                                    Text("ДОБАВИТЬ ТОВАР...", color = T2Colors.TextMuted, fontFamily = T2Font, fontSize = 12.sp)
                                }
                                inner()
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )

                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(22.dp)
                            .background(T2Colors.RedHairline),
                    )

                    BasicTextField(
                        value = newItemPrice,
                        onValueChange = { newItemPrice = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' } },
                        singleLine = true,
                        cursorBrush = SolidColor(T2Colors.RedBright),
                        textStyle = TextStyle(color = T2Colors.RedCore, fontFamily = T2Font, fontSize = 13.sp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { addManualItem() }),
                        decorationBox = { inner ->
                            Box(modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp)) {
                                if (newItemPrice.isEmpty()) {
                                    Text("₽", color = T2Colors.TextMuted, fontFamily = T2Font, fontSize = 13.sp)
                                }
                                inner()
                            }
                        },
                        modifier = Modifier.width(56.dp),
                    )

                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(T2ChamferSmall)
                            .background(if (isListening) T2Colors.Red else T2Colors.SurfaceElevated, T2ChamferSmall)
                            .border(0.8.dp, if (isListening) T2Colors.RedCore else T2Colors.RedHairline, T2ChamferSmall)
                            .clickable {
                                if (isListening) {
                                    voiceInputManager.stopListening()
                                } else if (hasAudioPermission) {
                                    voiceInputManager.startListening()
                                } else {
                                    audioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = "Голос",
                            tint = if (isListening) T2Colors.Black else T2Colors.RedBright,
                            modifier = Modifier.size(16.dp),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(T2ChamferSmall)
                            .background(T2Colors.Red, T2ChamferSmall)
                            .clickable { addManualItem() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Добавить",
                            tint = T2Colors.Black,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        val targetLazyList: @Composable (Modifier) -> Unit = { listMod ->
            LazyColumn(
                modifier = listMod,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (targets.isEmpty()) {
                    item {
                        Surface(
                            color = cardBg,
                            shape = T2ChamferSmall,
                            border = BorderStroke(0.8.dp, T2Colors.RedSubtle),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "СПИСОК ПУСТ — ДОБАВЬТЕ ТОВАРЫ ИЛИ СПРОСИТЕ AI-АССИСТЕНТА",
                                color = T2Colors.TextMuted,
                                fontFamily = T2Font,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                    }
                }

                itemsIndexed(targets, key = { _, item -> item.id }) { index, item ->
                    Surface(
                        color = cardBg,
                        shape = T2ChamferSmall,
                        border = BorderStroke(0.8.dp, T2Colors.RedHairline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .drawBehind {
                                    drawLine(
                                        color = T2Colors.RedBright,
                                        start = Offset(0f, 6.dp.toPx()),
                                        end = Offset(0f, size.height - 2.dp.toPx()),
                                        strokeWidth = 2.5.dp.toPx(),
                                    )
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                val qtyLabel = if (item.quantity > 1f) " ×${item.quantity.toInt()}" else ""
                                Text(
                                    text = "${index + 1}. ${item.name.uppercase()}$qtyLabel",
                                    fontFamily = T2Font,
                                    fontWeight = FontWeight.Bold,
                                    color = T2Colors.TextPrimary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = item.department.titleRu,
                                    fontFamily = T2Font,
                                    color = T2Colors.TextMuted,
                                    fontSize = 10.sp,
                                    letterSpacing = 0.9.sp,
                                )
                                val historyVerdict = remember(item.id, item.estimatedPrice, priceHistoryRevision) {
                                    if (item.estimatedPrice > 0f) {
                                        PriceHistoryStore.evaluateForItem(
                                            name = item.name,
                                            priceRub = item.estimatedPrice,
                                            barcode = item.barcode,
                                        )
                                    } else {
                                        null
                                    }
                                }
                                historyVerdict?.let { hv ->
                                    val isGood = hv.kind == PriceHistoryStore.PriceVerdictKind.BEST_EVER ||
                                        hv.kind == PriceHistoryStore.PriceVerdictKind.CHEAPER
                                    Text(
                                        text = hv.badgeText,
                                        fontFamily = T2Font,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isGood) Color(0xFF8CFF9A) else T2Colors.RedBright,
                                        fontSize = 9.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            Text(
                                text = if (item.estimatedPrice > 0f) "${item.estimatedPrice.toInt()} ₽" else "—",
                                fontFamily = T2Font,
                                fontWeight = FontWeight.Bold,
                                color = T2Colors.RedCore,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 10.dp),
                            )

                            IconButton(
                                onClick = {
                                    if (item.estimatedPrice > 0f) {
                                        PriceHistoryStore.recordPrice(
                                            name = item.name,
                                            priceRub = item.estimatedPrice,
                                            barcode = item.barcode,
                                        )
                                    }
                                    TargetManager.acquireTarget(item)
                                },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(Icons.Default.Check, contentDescription = "Куплено", tint = T2Colors.RedBright, modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = { TargetManager.removeTarget(item) },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Удалить", tint = T2Colors.TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                if (completed.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            T2SectionHeader(
                                title = "В КОРЗИНЕ (${completed.size})",
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { TargetManager.clearCompleted() }) {
                                Text("ОЧИСТИТЬ", color = T2Colors.RedBright, fontFamily = T2Font, fontSize = 10.sp, letterSpacing = 1.sp)
                            }
                        }
                    }

                    itemsIndexed(completed, key = { _, item -> "done_${item.id}" }) { _, item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(T2Colors.Surface.copy(alpha = 0.55f), T2ChamferSmall)
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = item.name.uppercase(),
                                modifier = Modifier.weight(1f),
                                fontFamily = T2Font,
                                color = T2Colors.TextMuted,
                                textDecoration = TextDecoration.LineThrough,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (item.estimatedPrice > 0f) "${item.estimatedPrice.toInt()} ₽" else "—",
                                fontFamily = T2Font,
                                color = T2Colors.TextMuted,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 8.dp),
                            )
                            IconButton(
                                onClick = { TargetManager.restoreTarget(item) },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = "Вернуть", tint = T2Colors.TextSecondary, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }
        }

        val actionDock: @Composable () -> Unit = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                T2TacticalButton(
                    text = "ВИЗОР T2",
                    isPrimary = true,
                    onClick = { navController.navigate("scan") { popUpTo("scan") { inclusive = true } } },
                    modifier = Modifier.weight(1f),
                )
                T2TacticalButton(
                    text = "AI-АССИСТЕНТ",
                    isPrimary = false,
                    onClick = {
                        showAssistantDialog = true
                        chatHistory = emptyList()
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (isLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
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
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        telemetryCard()
                        quickAddBar()
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    actionDock()
                }

                Column(
                    modifier = Modifier
                        .weight(0.55f)
                        .fillMaxHeight(),
                ) {
                    T2SectionHeader(title = "АКТИВНЫЕ ЦЕЛИ", trailing = "${targets.size} ПОЗ.")
                    Spacer(modifier = Modifier.height(8.dp))
                    targetLazyList(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .displayCutoutPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                telemetryCard()
                Spacer(modifier = Modifier.height(12.dp))
                quickAddBar()
                Spacer(modifier = Modifier.height(14.dp))
                T2SectionHeader(title = "АКТИВНЫЕ ЦЕЛИ", trailing = "${targets.size} ПОЗ.")
                Spacer(modifier = Modifier.height(8.dp))
                targetLazyList(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(10.dp))
                actionDock()
            }
        }

        // Budget Dialog
        if (showBudgetDialog) {
            var budgetDraft by remember { mutableStateOf(totalBudget.toInt().toString()) }
            AlertDialog(
                onDismissRequest = { showBudgetDialog = false },
                containerColor = T2Colors.SurfaceCard,
                shape = T2ChamferCard,
                titleContentColor = T2Colors.RedBright,
                textContentColor = T2Colors.TextPrimary,
                title = { T2SectionHeader(title = "БЮДЖЕТ ПОКУПОК") },
                text = {
                    OutlinedTextField(
                        value = budgetDraft,
                        onValueChange = { budgetDraft = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Лимит (₽)", fontFamily = T2Font) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = T2Colors.RedBright,
                            unfocusedBorderColor = T2Colors.RedHairline,
                        ),
                    )
                },
                confirmButton = {
                    T2TacticalButton(
                        text = "СОХРАНИТЬ",
                        isPrimary = true,
                        onClick = {
                            budgetDraft.toFloatOrNull()?.let { TargetManager.updateBudget(it) }
                            showBudgetDialog = false
                        },
                    )
                },
                dismissButton = {
                    TextButton(onClick = { showBudgetDialog = false }) {
                        Text("ОТМЕНА", color = T2Colors.TextMuted, fontFamily = T2Font)
                    }
                },
            )
        }

        // AI Assistant Dialog
        if (showAssistantDialog) {
            AlertDialog(
                onDismissRequest = { showAssistantDialog = false },
                containerColor = T2Colors.SurfaceCard,
                shape = T2ChamferCard,
                titleContentColor = T2Colors.RedBright,
                textContentColor = T2Colors.TextPrimary,
                title = { T2SectionHeader(title = "КИБЕРСЕТЬ // АССИСТЕНТ") },
                text = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        LazyColumn(
                            state = chatListState,
                            modifier = Modifier
                                .heightIn(min = 120.dp, max = 260.dp)
                                .fillMaxWidth()
                                .background(T2Colors.Black, T2ChamferSmall)
                                .border(0.8.dp, T2Colors.RedHairline, T2ChamferSmall)
                                .padding(10.dp),
                        ) {
                            if (chatHistory.isEmpty()) {
                                item {
                                    Text(
                                        text = "НАПРИМЕР: «ДОБАВЬ 2 БУТЫЛКИ МОЛОКА И СЫР»",
                                        color = T2Colors.TextMuted,
                                        fontFamily = T2Font,
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                            itemsIndexed(chatHistory) { _, msg ->
                                val isUser = msg.role == "user"
                                Text(
                                    text = "${if (isUser) "ВЫ" else "T2"}: ${msg.content}",
                                    color = if (isUser) T2Colors.TextPrimary else T2Colors.RedBright,
                                    fontFamily = T2Font,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(vertical = 4.dp),
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = chatInput,
                                onValueChange = { chatInput = it },
                                placeholder = { Text("ЗАПРОС...", color = T2Colors.TextMuted, fontFamily = T2Font) },
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = T2Colors.RedBright,
                                    unfocusedBorderColor = T2Colors.RedHairline,
                                ),
                                textStyle = TextStyle(color = T2Colors.TextPrimary, fontFamily = T2Font, fontSize = 13.sp),
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(T2ChamferSmall)
                                    .background(T2Colors.Red, T2ChamferSmall)
                                    .clickable {
                                        val userMsg = chatInput.trim()
                                        if (userMsg.isNotEmpty() && !isAiLoading) {
                                            chatInput = ""
                                            isAiLoading = true
                                            val newHistory = chatHistory + GeminiManager.ChatMessage("user", userMsg)
                                            chatHistory = newHistory

                                            coroutineScope.launch {
                                                if (SettingsManager.isOfflineOnlyMode || !geminiManager.hasAvailableChatProvider()) {
                                                    val offlineReply = OfflineAssistantParser.parseCommand(userMsg)
                                                    offlineReply.addedItems.forEach { TargetManager.addTarget(it) }
                                                    chatHistory = chatHistory + GeminiManager.ChatMessage("assistant", offlineReply.replyText)
                                                } else {
                                                    val result = geminiManager.sendChat(newHistory)
                                                    result.onSuccess { response ->
                                                        val parsedText = extractAndAddItemsFromAi(response)
                                                        chatHistory = chatHistory + GeminiManager.ChatMessage("assistant", parsedText)
                                                    }.onFailure { err ->
                                                        val offlineReply = OfflineAssistantParser.parseCommand(userMsg)
                                                        if (offlineReply.addedItems.isNotEmpty()) {
                                                            offlineReply.addedItems.forEach { TargetManager.addTarget(it) }
                                                            chatHistory = chatHistory + GeminiManager.ChatMessage(
                                                                "assistant",
                                                                "${offlineReply.replyText}\n(Облачный AI недоступен: ${err.message})",
                                                            )
                                                        } else {
                                                            chatHistory = chatHistory + GeminiManager.ChatMessage(
                                                                "assistant",
                                                                "Офлайн-подсказка: перечислите товары через запятую (например: «Молоко 2, хлеб 60р»).\nОблачный AI: ${err.message}",
                                                            )
                                                        }
                                                    }
                                                }
                                                isAiLoading = false
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isAiLoading) {
                                    CircularProgressIndicator(color = T2Colors.Black, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                                } else {
                                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Отправить", tint = T2Colors.Black, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { showAssistantDialog = false }) {
                        Text("ЗАКРЫТЬ", color = T2Colors.RedBright, fontFamily = T2Font)
                    }
                },
            )
        }

        // Import List Dialog (Messenger / Clipboard)
        if (showImportDialog) {
            var importDraft by remember { mutableStateOf("") }
            val parsedPreview = remember(importDraft) { ShoppingListImporter.parseRawList(importDraft) }
            AlertDialog(
                onDismissRequest = { showImportDialog = false },
                containerColor = T2Colors.SurfaceCard,
                shape = T2ChamferCard,
                titleContentColor = T2Colors.RedBright,
                textContentColor = T2Colors.TextPrimary,
                title = { T2SectionHeader(title = "ИМПОРТ СПИСКА ИЗ ТЕКСТА") },
                text = {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 380.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        T2TacticalButton(
                            text = "ВСТАВИТЬ ИЗ БУФЕРА",
                            isPrimary = false,
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                val clipText = cm?.primaryClip?.takeIf { it.itemCount > 0 }
                                    ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                if (clipText.isNotBlank()) {
                                    importDraft = clipText
                                }
                            },
                            leadingIcon = {
                                Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(14.dp))
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = importDraft,
                            onValueChange = { importDraft = it },
                            placeholder = {
                                Text("Например:\n- Молоко x2\n- Хлеб 60р\n- Сметана", color = T2Colors.TextMuted, fontFamily = T2Font, fontSize = 11.sp)
                            },
                            minLines = 3,
                            maxLines = 6,
                            textStyle = TextStyle(color = T2Colors.TextPrimary, fontFamily = T2Font, fontSize = 12.sp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = T2Colors.RedBright,
                                unfocusedBorderColor = T2Colors.RedHairline,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (parsedPreview.isNotEmpty()) {
                            Text(
                                text = "РАСПОЗНАНО ПОЗИЦИЙ: ${parsedPreview.size}",
                                color = T2Colors.RedBright,
                                fontFamily = T2Font,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                            )
                            parsedPreview.take(6).forEach { item ->
                                val qtyStr = if (item.quantity > 1f) " ×${item.quantity.toInt()}" else ""
                                Text(
                                    text = "• ${item.name.uppercase()}$qtyStr (${item.department.titleRu})",
                                    color = T2Colors.TextSecondary,
                                    fontFamily = T2Font,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        T2TacticalButton(
                            text = "ЗАМЕНИТЬ",
                            isPrimary = false,
                            onClick = {
                                if (parsedPreview.isNotEmpty()) {
                                    TargetManager.targets.clear()
                                    parsedPreview.forEach { TargetManager.addTarget(it) }
                                    showImportDialog = false
                                }
                            },
                        )
                        T2TacticalButton(
                            text = "ДОБАВИТЬ",
                            isPrimary = true,
                            onClick = {
                                if (parsedPreview.isNotEmpty()) {
                                    parsedPreview.forEach { TargetManager.addTarget(it) }
                                    showImportDialog = false
                                }
                            },
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showImportDialog = false }) {
                        Text("ОТМЕНА", color = T2Colors.TextMuted, fontFamily = T2Font)
                    }
                },
            )
        }

        // Share Mission Dialog ("Отправить миссию мужу")
        if (showShareMissionDialog) {
            var senderDraft by remember { mutableStateOf("Жена") }
            var titleDraft by remember { mutableStateOf("Миссия: Продукты") }
            var noteDraft by remember { mutableStateOf("") }
            var webUrlDraft by remember { mutableStateOf(SettingsManager.missionShareWebUrl) }
            var copyNotice by remember { mutableStateOf<String?>(null) }

            val activeItems = (targets + completed).distinctBy { it.name.lowercase() }
            val buildPayload = {
                MissionLinkCodec.SharedMissionPayload(
                    title = titleDraft.trim().ifBlank { "Миссия: Продукты" },
                    sender = senderDraft.trim().ifBlank { "Жена" },
                    note = noteDraft.trim(),
                    budget = if (SettingsManager.isBudgetEnabled) totalBudget else 0f,
                    items = activeItems.map { item ->
                        MissionLinkCodec.SharedMissionItem(
                            name = item.name,
                            quantity = item.quantity,
                            price = item.estimatedPrice,
                            department = item.department,
                        )
                    },
                )
            }

            AlertDialog(
                onDismissRequest = { showShareMissionDialog = false },
                containerColor = T2Colors.SurfaceCard,
                shape = T2ChamferCard,
                titleContentColor = T2Colors.RedBright,
                textContentColor = T2Colors.TextPrimary,
                title = { T2SectionHeader(title = "ОТПРАВИТЬ МИССИЮ (${activeItems.size})") },
                text = {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        T2AiConfigField(
                            value = senderDraft,
                            label = "Отправитель (например: Жена)",
                            onValueChange = { senderDraft = it },
                        )
                        T2AiConfigField(
                            value = titleDraft,
                            label = "Название миссии",
                            onValueChange = { titleDraft = it },
                        )
                        T2AiConfigField(
                            value = noteDraft,
                            label = "Комментарий (необязательно)",
                            onValueChange = { noteDraft = it },
                        )
                        T2AiConfigField(
                            value = webUrlDraft,
                            label = "Веб-ссылка (опционально, GitHub Pages)",
                            onValueChange = {
                                webUrlDraft = it
                                SettingsManager.updateMissionShareWebUrl(it)
                            },
                        )
                        Text(
                            text = if (webUrlDraft.trim().startsWith("http", ignoreCase = true)) {
                                "Ссылка откроет веб-страницу со списком и кнопкой скачивания/запуска."
                            } else {
                                "Без своего домена отправится ссылка t2mission:// + код T2MISSION для импорта из буфера."
                            },
                            color = T2Colors.TextMuted,
                            fontFamily = T2Font,
                            fontSize = 10.sp,
                        )
                        copyNotice?.let { notice ->
                            Text(
                                text = notice,
                                color = T2Colors.RedCore,
                                fontFamily = T2Font,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                            )
                        }
                    }
                },
                confirmButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        T2TacticalButton(
                            text = "КОПИРОВАТЬ",
                            isPrimary = false,
                            onClick = {
                                if (activeItems.isEmpty()) {
                                    copyNotice = "Список пуст — добавьте хотя бы 1 товар."
                                    return@T2TacticalButton
                                }
                                val msg = MissionLinkCodec.buildShareMessage(buildPayload(), webUrlDraft)
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("T2 Mission", msg))
                                copyNotice = "Скопировано (${activeItems.size} поз.). Вставьте в Telegram/WhatsApp."
                            },
                        )
                        T2TacticalButton(
                            text = "ОТПРАВИТЬ",
                            isPrimary = true,
                            onClick = {
                                if (activeItems.isEmpty()) {
                                    copyNotice = "Список пуст — добавьте хотя бы 1 товар."
                                    return@T2TacticalButton
                                }
                                val msg = MissionLinkCodec.buildShareMessage(buildPayload(), webUrlDraft)
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, titleDraft.trim().ifBlank { "Миссия T2" })
                                    putExtra(Intent.EXTRA_TEXT, msg)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Отправить миссию"))
                                showShareMissionDialog = false
                            },
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showShareMissionDialog = false }) {
                        Text("ЗАКРЫТЬ", color = T2Colors.TextMuted, fontFamily = T2Font)
                    }
                },
            )
        }

        // Settings Dialog
        if (showSettingsDialog) {
            var aiTestResult by remember { mutableStateOf<String?>(null) }
            var isTestingAi by remember { mutableStateOf(false) }
            val diagnostics = remember(
                showSettingsDialog,
                aiTestResult,
                SettingsManager.customAiBaseUrl,
                SettingsManager.customAiApiKey,
                SettingsManager.isOfflineOnlyMode,
            ) { geminiManager.getProviderDiagnostics() }
            AlertDialog(
                onDismissRequest = { showSettingsDialog = false },
                containerColor = T2Colors.SurfaceCard,
                shape = T2ChamferCard,
                titleContentColor = T2Colors.RedBright,
                textContentColor = T2Colors.TextPrimary,
                title = { T2SectionHeader(title = "КОНФИГУРАЦИЯ T2") },
                text = {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 440.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("РЕЖИМ ВЫВОДА", color = T2Colors.TextMuted, fontFamily = T2Font, fontSize = 10.sp, letterSpacing = 1.1.sp)
                        T2SegmentedToggle(
                            options = listOf(
                                DisplayMode.PHONE_PASSTHROUGH to "ТЕЛЕФОН",
                                DisplayMode.GLASSES_SEETHROUGH to "ОЧКИ AR",
                            ),
                            selected = SettingsManager.displayMode,
                            onSelect = { SettingsManager.updateDisplayMode(it) },
                        )

                        Text("ПРОФИЛЬ ЗРЕНИЯ", color = T2Colors.TextMuted, fontFamily = T2Font, fontSize = 10.sp, letterSpacing = 1.1.sp)
                        T2SegmentedToggle(
                            options = listOf(
                                VisionMode.FULL to "3D КОНТУР",
                                VisionMode.LIGHT to "ЛЁГКИЙ",
                            ),
                            selected = SettingsManager.visionMode,
                            onSelect = { SettingsManager.updateVisionMode(it) },
                        )

                        Text("РЕЖИМ ПИТАНИЯ", color = T2Colors.TextMuted, fontFamily = T2Font, fontSize = 10.sp, letterSpacing = 1.1.sp)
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

                        Text("ОПТИКА КАМЕРЫ (ТЕЛЕФОН)", color = T2Colors.TextMuted, fontFamily = T2Font, fontSize = 10.sp, letterSpacing = 1.1.sp)
                        T2SegmentedToggle(
                            options = CameraFxMode.entries.map { it to it.shortRu },
                            selected = SettingsManager.cameraFxMode,
                            onSelect = { SettingsManager.updateCameraFxMode(it) },
                        )

                        SettingsSwitchRow("CV-ТЕЛЕМЕТРИЯ (ДАЛЬНОМЕР/АКЦИИ)", SettingsManager.isCvTelemetryEnabled) {
                            SettingsManager.updateCvTelemetryEnabled(it)
                        }

                        Text("ПАЛИТРА ВИЗОРА", color = T2Colors.TextMuted, fontFamily = T2Font, fontSize = 10.sp, letterSpacing = 1.1.sp)
                        T2SegmentedToggle(
                            options = VisorPalette.entries.map { it to it.shortRu },
                            selected = SettingsManager.visorPalette,
                            onSelect = { SettingsManager.updateVisorPalette(it) },
                        )

                        SettingsSwitchRow("ЗВУКОВЫЕ СИГНАЛЫ", SettingsManager.isSoundEnabled) {
                            SettingsManager.updateSoundEnabled(it)
                        }
                        SettingsSwitchRow("ОЗВУЧКА TTS", SettingsManager.isVoiceEnabled) {
                            SettingsManager.updateVoiceEnabled(it)
                        }
                        SettingsSwitchRow("ПРОТОКОЛ КИБОРГ (РЕПЛИКИ)", SettingsManager.isCyborgQuipsEnabled) {
                            SettingsManager.updateCyborgQuipsEnabled(it)
                        }
                        SettingsSwitchRow("ШУТОЧНЫЙ СКАН ОДЕЖДЫ", SettingsManager.isOutfitScanEnabled) {
                            SettingsManager.updateOutfitScanEnabled(it)
                        }
                        SettingsSwitchRow("ВИБРООТКЛИК", SettingsManager.isVibrationEnabled) {
                            SettingsManager.updateVibrationEnabled(it)
                        }
                        SettingsSwitchRow("КОНТРОЛЬ БЮДЖЕТА", SettingsManager.isBudgetEnabled) {
                            SettingsManager.updateBudgetEnabled(it)
                        }

                        val savedStores = StoreMapStore.savedStoreNames
                        if (savedStores.isNotEmpty()) {
                            T2SectionHeader(title = "КАРТЫ БАЗ (${savedStores.size})")
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(T2ChamferSmall)
                                    .background(
                                        if (StoreMapStore.activeStoreName == null) T2Colors.RedSubtle else T2Colors.SurfaceElevated,
                                        T2ChamferSmall,
                                    )
                                    .clickable { StoreMapStore.selectStore(null) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "НОВАЯ РАЗВЕДКА (БЕЗ КАРТЫ)",
                                    color = T2Colors.TextPrimary,
                                    fontFamily = T2Font,
                                    fontSize = 10.sp,
                                )
                            }
                            savedStores.forEach { storeName ->
                                val isActive = StoreMapStore.activeStoreName == storeName
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(T2ChamferSmall)
                                        .background(
                                            if (isActive) T2Colors.RedSubtle else T2Colors.SurfaceElevated,
                                            T2ChamferSmall,
                                        )
                                        .border(
                                            0.7.dp,
                                            if (isActive) T2Colors.RedBright else T2Colors.RedHairline,
                                            T2ChamferSmall,
                                        )
                                        .clickable { StoreMapStore.selectStore(storeName) }
                                        .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = storeName,
                                        color = if (isActive) T2Colors.RedCore else T2Colors.TextPrimary,
                                        fontFamily = T2Font,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(
                                        onClick = { StoreMapStore.deleteStore(storeName) },
                                        modifier = Modifier.size(26.dp),
                                    ) {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = "Удалить карту",
                                            tint = T2Colors.TextMuted,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                            }
                        }

                        T2SectionHeader(title = "AI-АССИСТЕНТ")
                        var showAdvancedAi by remember { mutableStateOf(false) }
                        var showQrShareDialog by remember { mutableStateOf(false) }
                        val activePreset = AiEndpointResolver.presets.firstOrNull {
                            SettingsManager.customAiBaseUrl.equals(it.baseUrl, ignoreCase = true)
                        }
                        val isCustomOther = !SettingsManager.isOfflineOnlyMode && activePreset == null &&
                            SettingsManager.customAiBaseUrl.isNotBlank()

                        val cardOptions = buildList {
                            add(Triple("OFFLINE", "ТОЛЬКО ОФЛАЙН", "Без ключа и сети"))
                            AiEndpointResolver.presets.forEach { p ->
                                add(Triple(p.id, p.label, p.subtitleRu))
                            }
                            add(Triple("CUSTOM_URL", "СВОЙ URL", "Ollama / VPS"))
                        }

                        cardOptions.chunked(2).forEach { rowCards ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                rowCards.forEach { (id, title, sub) ->
                                    val selected = when (id) {
                                        "OFFLINE" -> SettingsManager.isOfflineOnlyMode
                                        "CUSTOM_URL" -> isCustomOther || (showAdvancedAi && !SettingsManager.isOfflineOnlyMode && activePreset == null)
                                        else -> !SettingsManager.isOfflineOnlyMode && activePreset?.id == id
                                    }
                                    AiProviderCard(
                                        title = title,
                                        subtitle = sub,
                                        selected = selected,
                                        onClick = {
                                            aiTestResult = null
                                            when (id) {
                                                "OFFLINE" -> {
                                                    SettingsManager.updateOfflineOnlyMode(true)
                                                    showAdvancedAi = false
                                                }
                                                "CUSTOM_URL" -> {
                                                    SettingsManager.updateOfflineOnlyMode(false)
                                                    SettingsManager.updateAiProvider(SettingsManager.AiProvider.CUSTOM)
                                                    geminiManager.clearBlockedGroups("CUSTOM")
                                                    if (activePreset != null) {
                                                        SettingsManager.updateCustomAiConfig(baseUrl = "")
                                                    }
                                                    showAdvancedAi = true
                                                }
                                                else -> {
                                                    val preset = AiEndpointResolver.presets.first { it.id == id }
                                                    SettingsManager.updateOfflineOnlyMode(false)
                                                    SettingsManager.updateAiProvider(SettingsManager.AiProvider.CUSTOM)
                                                    geminiManager.clearBlockedGroups("CUSTOM")
                                                    SettingsManager.updateCustomAiConfig(
                                                        baseUrl = preset.baseUrl,
                                                        visionModel = preset.visionModel,
                                                        chatModel = preset.chatModel,
                                                    )
                                                    showAdvancedAi = false
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }

                        if (!SettingsManager.isOfflineOnlyMode) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(modifier = Modifier.weight(1f)) {
                                    T2AiConfigField(
                                        value = SettingsManager.customAiApiKey,
                                        label = "API-ключ",
                                        isSecret = true,
                                        onValueChange = {
                                            geminiManager.clearBlockedGroups("CUSTOM")
                                            SettingsManager.updateCustomAiConfig(apiKey = it)
                                        },
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(T2ChamferSmall)
                                        .background(T2Colors.RedSubtle, T2ChamferSmall)
                                        .border(0.8.dp, T2Colors.RedBright, T2ChamferSmall)
                                        .clickable {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            val pasted = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                                            if (pasted.isNotEmpty()) {
                                                val qrCfg = AiQuickConfigCodec.decodeQrPayload(pasted)
                                                if (qrCfg != null) {
                                                    SettingsManager.updateOfflineOnlyMode(false)
                                                    SettingsManager.updateAiProvider(SettingsManager.AiProvider.CUSTOM)
                                                    SettingsManager.updateCustomAiConfig(
                                                        baseUrl = qrCfg.baseUrl,
                                                        apiKey = qrCfg.apiKey,
                                                        visionModel = qrCfg.visionModel,
                                                        chatModel = qrCfg.chatModel,
                                                    )
                                                } else {
                                                    val detected = AiQuickConfigCodec.detectPresetByKey(pasted)
                                                    SettingsManager.updateOfflineOnlyMode(false)
                                                    SettingsManager.updateAiProvider(SettingsManager.AiProvider.CUSTOM)
                                                    if (detected != null && (!detected.isAmbiguous || activePreset == null)) {
                                                        SettingsManager.updateCustomAiConfig(
                                                            baseUrl = detected.preset.baseUrl,
                                                            apiKey = pasted,
                                                            visionModel = detected.preset.visionModel,
                                                            chatModel = detected.preset.chatModel,
                                                        )
                                                    } else {
                                                        SettingsManager.updateCustomAiConfig(apiKey = pasted)
                                                    }
                                                }
                                                geminiManager.clearBlockedGroups("CUSTOM")
                                                if (!isTestingAi) {
                                                    isTestingAi = true
                                                    aiTestResult = null
                                                    coroutineScope.launch {
                                                        aiTestResult = geminiManager.testAiConnectivity()
                                                        isTestingAi = false
                                                    }
                                                }
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "ВСТАВИТЬ",
                                        color = T2Colors.RedCore,
                                        fontFamily = T2Font,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp,
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                val helpUrl = activePreset?.keyHelpUrl ?: "https://proxyapi.ru/cabinet"
                                T2PresetChip(
                                    label = "ГДЕ ВЗЯТЬ КЛЮЧ?",
                                    selected = false,
                                    onClick = {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(helpUrl)))
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                T2PresetChip(
                                    label = if (isTestingAi) "ПРОВЕРКА..." else "ПРОВЕРИТЬ",
                                    selected = isTestingAi,
                                    onClick = {
                                        if (!isTestingAi) {
                                            isTestingAi = true
                                            aiTestResult = null
                                            coroutineScope.launch {
                                                aiTestResult = geminiManager.testAiConnectivity()
                                                isTestingAi = false
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }

                            aiTestResult?.let { msg ->
                                Text(
                                    text = msg,
                                    color = if (msg.startsWith("✅")) Color(0xFF8CFF9A) else T2Colors.RedBright,
                                    fontFamily = T2Font,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                T2PresetChip(
                                    label = "QR ДЛЯ ОЧКОВ",
                                    selected = false,
                                    onClick = { showQrShareDialog = true },
                                    modifier = Modifier.weight(1f),
                                )
                                T2PresetChip(
                                    label = "СКАНИРОВАТЬ QR",
                                    selected = false,
                                    onClick = {
                                        showSettingsDialog = false
                                        navController.popBackStack()
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }

                            TextButton(
                                onClick = { showAdvancedAi = !showAdvancedAi },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = if (showAdvancedAi) "▾ СКРЫТЬ РАСШИРЕННЫЕ НАСТРОЙКИ" else "▸ РАСШИРЕННЫЕ НАСТРОЙКИ (URL / МОДЕЛИ)",
                                    color = T2Colors.TextMuted,
                                    fontFamily = T2Font,
                                    fontSize = 10.sp,
                                )
                            }

                            if (showAdvancedAi) {
                                T2AiConfigField(
                                    value = SettingsManager.customAiBaseUrl,
                                    label = "Base URL (OpenAI /v1 или native:gemini)",
                                    onValueChange = {
                                        geminiManager.clearBlockedGroups("CUSTOM")
                                        SettingsManager.updateCustomAiConfig(baseUrl = it)
                                    },
                                )
                                T2AiConfigField(
                                    value = SettingsManager.customAiVisionModel,
                                    label = "Vision Model",
                                    onValueChange = { SettingsManager.updateCustomAiConfig(visionModel = it) },
                                )
                                T2AiConfigField(
                                    value = SettingsManager.customAiChatModel,
                                    label = "Chat Model",
                                    onValueChange = { SettingsManager.updateCustomAiConfig(chatModel = it) },
                                )
                                T2PresetChip(
                                    label = "СБРОСИТЬ НАСТРОЙКИ AI",
                                    selected = false,
                                    onClick = {
                                        geminiManager.clearBlockedGroups("CUSTOM")
                                        SettingsManager.clearCustomAiConfig()
                                        aiTestResult = null
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                diagnostics.forEach { d ->
                                    val statusLabel = when {
                                        !d.configured -> "НЕ ЗАДАН"
                                        d.billingBlocked && !d.lastError.isNullOrBlank() -> "БЛОК (${d.lastError.take(28)})"
                                        d.billingBlocked -> "БЛОК / КВОТА"
                                        else -> "ГОТОВ"
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(T2Colors.SurfaceElevated, T2ChamferSmall)
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(d.name, color = T2Colors.TextPrimary, fontFamily = T2Font, fontSize = 10.sp)
                                        Text(
                                            statusLabel,
                                            color = if (d.configured && !d.billingBlocked) T2Colors.RedBright else T2Colors.TextMuted,
                                            fontFamily = T2Font,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp,
                                        )
                                    }
                                }
                            }
                        }

                        if (showQrShareDialog) {
                            val qrCfg = AiQuickConfigCodec.QrAiConfig(
                                presetId = activePreset?.id ?: "CUSTOM",
                                baseUrl = SettingsManager.customAiBaseUrl.ifBlank { "https://api.proxyapi.ru/openai/v1" },
                                apiKey = SettingsManager.customAiApiKey,
                                visionModel = SettingsManager.customAiVisionModel,
                                chatModel = SettingsManager.customAiChatModel,
                            )
                            val qrBitmap = remember(qrCfg) {
                                QrBitmapGenerator.generate(AiQuickConfigCodec.encodeQrPayload(qrCfg), sizePx = 512)
                            }
                            AlertDialog(
                                onDismissRequest = { showQrShareDialog = false },
                                containerColor = T2Colors.SurfaceCard,
                                shape = T2ChamferCard,
                                title = { T2SectionHeader(title = "QR ДЛЯ ОЧКОВ (${qrCfg.presetId})") },
                                text = {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        qrBitmap?.let { bmp ->
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = "QR конфигурации AI",
                                                modifier = Modifier
                                                    .size(220.dp)
                                                    .background(Color.White, T2ChamferSmall)
                                                    .padding(6.dp),
                                            )
                                        }
                                        Text(
                                            text = "Наведите камеру очков INMO Air 3 (или на телефоне нажмите «Сканировать QR») — ключ перенесётся за 1 секунду без ввода.",
                                            color = T2Colors.TextPrimary,
                                            fontFamily = T2Font,
                                            fontSize = 11.sp,
                                        )
                                        Text(
                                            text = "Внимание: QR содержит ваш API-ключ. Не показывайте посторонним.",
                                            color = T2Colors.RedBright,
                                            fontFamily = T2Font,
                                            fontSize = 10.sp,
                                        )
                                    }
                                },
                                confirmButton = {
                                    T2TacticalButton(
                                        text = "ЗАКРЫТЬ",
                                        isPrimary = true,
                                        onClick = { showQrShareDialog = false },
                                    )
                                },
                            )
                        }

                        TextButton(onClick = { SettingsManager.resetCalibration() }) {
                            Text("СБРОСИТЬ КАЛИБРОВКУ ОЧКОВ", color = T2Colors.TextMuted, fontFamily = T2Font, fontSize = 10.sp)
                        }

                        var showPrivacyDialog by remember { mutableStateOf(false) }
                        var showConfirmWipeDialog by remember { mutableStateOf(false) }
                        T2SectionHeader(title = "ПОДДЕРЖКА И ПРИВАТНОСТЬ")
                        T2TacticalButton(
                            text = "СООБЩИТЬ О БАГЕ (ДИАГНОСТИКА)",
                            isPrimary = false,
                            onClick = {
                                val report = AppDiagnosticsLog.buildAnonymizedReport(context)
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "T2 Визор — отчёт о проблеме")
                                    putExtra(Intent.EXTRA_TEXT, report)
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "Отправить диагностику"))
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        T2TacticalButton(
                            text = "ПОЛИТИКА КОНФИДЕНЦИАЛЬНОСТИ",
                            isPrimary = false,
                            onClick = { showPrivacyDialog = true },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextButton(onClick = { showConfirmWipeDialog = true }) {
                            Text(
                                "УДАЛИТЬ ВСЕ ЛОКАЛЬНЫЕ ДАННЫЕ",
                                color = T2Colors.RedBright,
                                fontFamily = T2Font,
                                fontSize = 10.sp,
                            )
                        }

                        T2TacticalButton(
                            text = "ВЫЙТИ ИЗ ПРИЛОЖЕНИЯ",
                            isPrimary = false,
                            onClick = {
                                showSettingsDialog = false
                                showExitConfirmDialog = true
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )

                        if (showPrivacyDialog) {
                            AlertDialog(
                                onDismissRequest = { showPrivacyDialog = false },
                                containerColor = T2Colors.SurfaceCard,
                                shape = T2ChamferCard,
                                title = { T2SectionHeader(title = "ПОЛИТИКА КОНФИДЕНЦИАЛЬНОСТИ") },
                                text = {
                                    Column(
                                        modifier = Modifier
                                            .heightIn(max = 320.dp)
                                            .verticalScroll(rememberScrollState()),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "1. Камера и 152-ФЗ: видеопоток, YOLO, OCR и штрихкоды обрабатываются локально на устройстве. Лица и биометрия не распознаются и не сохраняются.",
                                            color = T2Colors.TextPrimary,
                                            fontFamily = T2Font,
                                            fontSize = 11.sp,
                                        )
                                        Text(
                                            text = "2. Облачный AI: включается только при наличии вашего API-ключа и отключении режима «Только офлайн». Ключ зашифрован в Android Keystore и исключён из бэкапов.",
                                            color = T2Colors.TextPrimary,
                                            fontFamily = T2Font,
                                            fontSize = 11.sp,
                                        )
                                        Text(
                                            text = "3. Запись Shorts (ст. 152.1 ГК РФ): видео пишется только по нажатию REC и сохраняется локально в Movies/T2Shorts.",
                                            color = T2Colors.TextPrimary,
                                            fontFamily = T2Font,
                                            fontSize = 11.sp,
                                        )
                                    }
                                },
                                confirmButton = {
                                    T2TacticalButton(
                                        text = "ПОНЯТНО",
                                        isPrimary = true,
                                        onClick = { showPrivacyDialog = false },
                                    )
                                },
                            )
                        }

                        if (showConfirmWipeDialog) {
                            AlertDialog(
                                onDismissRequest = { showConfirmWipeDialog = false },
                                containerColor = T2Colors.SurfaceCard,
                                shape = T2ChamferCard,
                                title = { T2SectionHeader(title = "СБРОС ДАННЫХ") },
                                text = {
                                    Text(
                                        text = "Удалить списки, сохранённые карты магазинов, кэш штрихкодов, профиль пилота, логи сбоев и API-ключ?",
                                        color = T2Colors.TextPrimary,
                                        fontFamily = T2Font,
                                        fontSize = 12.sp,
                                    )
                                },
                                confirmButton = {
                                    T2TacticalButton(
                                        text = "УДАЛИТЬ ВСЁ",
                                        isPrimary = true,
                                        onClick = {
                                            TargetManager.clearTerminatorTargets()
                                            TargetManager.clearCompleted()
                                            StoreMapStore.clearAllStores()
                                            PilotProfileManager.resetProfile()
                                            WeeklyGroceryPlanner.clear(context)
                                            PriceHistoryStore.clear(context)
                                            SettingsManager.clearAllSettings(context)
                                            AppDiagnosticsLog.clear(context)
                                            context.applicationContext.getSharedPreferences("t2_barcode_cache", Context.MODE_PRIVATE).edit().clear().apply()
                                            context.applicationContext.getSharedPreferences("t2_incoming_mission", Context.MODE_PRIVATE).edit().clear().apply()
                                            showConfirmWipeDialog = false
                                            showSettingsDialog = false
                                        },
                                    )
                                },
                                dismissButton = {
                                    TextButton(onClick = { showConfirmWipeDialog = false }) {
                                        Text("ОТМЕНА", color = T2Colors.TextMuted, fontFamily = T2Font)
                                    }
                                },
                            )
                        }
                    }
                },
                confirmButton = {
                    T2TacticalButton(
                        text = "ГОТОВО",
                        isPrimary = true,
                        onClick = { showSettingsDialog = false },
                    )
                },
            )
        }

        // Weekly Grocery Planner Dialog
        if (showWeeklyPlannerDialog) {
            var selectedHousehold by remember { mutableStateOf(WeeklyGroceryPlanner.HouseholdSize.COUPLE) }
            var replaceCurrentList by remember { mutableStateOf(true) }
            val lastBasket = remember(showWeeklyPlannerDialog) { WeeklyGroceryPlanner.loadLastWeeklyBasket() }

            val applyWeeklyList: (List<TargetManager.TargetItem>, Float) -> Unit = { items, suggestedBudget ->
                if (replaceCurrentList) {
                    TargetManager.clearTerminatorTargets()
                    TargetManager.clearCompleted()
                    TargetManager.updateBudget(suggestedBudget)
                } else if (TargetManager.totalBudget < suggestedBudget) {
                    TargetManager.updateBudget(TargetManager.totalBudget + suggestedBudget)
                }
                items.forEach { TargetManager.addTarget(it) }
                WeeklyGroceryPlanner.saveLastWeeklyBasket(TargetManager.targets.toList(), TargetManager.totalBudget)
                showWeeklyPlannerDialog = false
            }

            AlertDialog(
                onDismissRequest = { showWeeklyPlannerDialog = false },
                containerColor = T2Colors.SurfaceCard,
                shape = T2ChamferCard,
                title = { T2SectionHeader(title = "ЗАКУПКА НА НЕДЕЛЮ") },
                text = {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "РАЗМЕР СЕМЬИ (МАСШТАБ КОЛИЧЕСТВА И БЮДЖЕТА)",
                            color = T2Colors.TextMuted,
                            fontFamily = T2Font,
                            fontSize = 10.sp,
                            letterSpacing = 0.8.sp,
                        )
                        T2SegmentedToggle(
                            options = WeeklyGroceryPlanner.HouseholdSize.entries.map { it to it.labelRu },
                            selected = selectedHousehold,
                            onSelect = { selectedHousehold = it },
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            T2PresetChip(
                                label = "ЗАМЕНИТЬ СПИСОК",
                                selected = replaceCurrentList,
                                onClick = { replaceCurrentList = true },
                                modifier = Modifier.weight(1f),
                            )
                            T2PresetChip(
                                label = "ДОБАВИТЬ К ТЕКУЩЕМУ",
                                selected = !replaceCurrentList,
                                onClick = { replaceCurrentList = false },
                                modifier = Modifier.weight(1f),
                            )
                        }

                        if (lastBasket != null) {
                            val (lastItems, lastBudget) = lastBasket
                            T2TacticalButton(
                                text = "ПОВТОРИТЬ ПРОШЛУЮ НЕДЕЛЮ (${lastItems.size} ПОЗ. · ${lastBudget.toInt()} ₽)",
                                isPrimary = true,
                                onClick = { applyWeeklyList(lastItems, lastBudget) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        Text(
                            text = "ГОТОВЫЕ НЕДЕЛЬНЫЕ НАБОРЫ",
                            color = T2Colors.TextMuted,
                            fontFamily = T2Font,
                            fontSize = 10.sp,
                            letterSpacing = 0.8.sp,
                        )

                        WeeklyGroceryPlanner.presets.forEach { preset ->
                            val (builtItems, recBudget) = remember(preset.id, selectedHousehold) {
                                WeeklyGroceryPlanner.buildWeeklyPlan(preset, selectedHousehold)
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(T2ChamferSmall)
                                    .background(T2Colors.SurfaceElevated, T2ChamferSmall)
                                    .border(0.8.dp, T2Colors.RedHairline, T2ChamferSmall)
                                    .clickable { applyWeeklyList(builtItems, recBudget) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = preset.titleRu.uppercase(),
                                        color = T2Colors.RedCore,
                                        fontFamily = T2Font,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                    )
                                    Text(
                                        text = "${builtItems.size} ПОЗ. · ~${recBudget.toInt()} ₽",
                                        color = T2Colors.RedBright,
                                        fontFamily = T2Font,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp,
                                    )
                                }
                                Text(
                                    text = preset.subtitleRu,
                                    color = T2Colors.TextMuted,
                                    fontFamily = T2Font,
                                    fontSize = 10.sp,
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showWeeklyPlannerDialog = false }) {
                        Text("ЗАКРЫТЬ", color = T2Colors.TextMuted, fontFamily = T2Font)
                    }
                },
            )
        }

        // Price Memory & Weekly Spend History Dialog
        if (showPriceHistoryDialog) {
            val weeklySpent = remember(priceHistoryRevision, showPriceHistoryDialog) {
                PriceHistoryStore.weeklySpentTotal()
            }
            val weeklyTrips = remember(priceHistoryRevision, showPriceHistoryDialog) {
                PriceHistoryStore.weeklyTripCount()
            }
            val receipts = remember(priceHistoryRevision, showPriceHistoryDialog) {
                PriceHistoryStore.recentReceipts(8)
            }
            val bestPrices = remember(priceHistoryRevision, showPriceHistoryDialog) {
                PriceHistoryStore.cheapestPricesSummary(14)
            }
            val dateFmt = remember { SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()) }

            AlertDialog(
                onDismissRequest = { showPriceHistoryDialog = false },
                containerColor = T2Colors.SurfaceCard,
                shape = T2ChamferCard,
                title = { T2SectionHeader(title = "БЮДЖЕТ И ПАМЯТЬ ЦЕН") },
                text = {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 430.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "ТЕКУЩИЙ МАГАЗИН (ДЛЯ СРАВНЕНИЯ ЦЕН)",
                            color = T2Colors.TextMuted,
                            fontFamily = T2Font,
                            fontSize = 10.sp,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PriceHistoryStore.DEFAULT_STORES.chunked(3).forEach { rowStores ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    rowStores.forEach { store ->
                                        T2PresetChip(
                                            label = store,
                                            selected = PriceHistoryStore.activeStoreName == store,
                                            onClick = { PriceHistoryStore.setActiveStore(store) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(T2Colors.SurfaceElevated, T2ChamferSmall)
                                .border(0.8.dp, T2Colors.RedHairline, T2ChamferSmall)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column {
                                Text("ЗА 7 ДНЕЙ", color = T2Colors.TextMuted, fontFamily = T2Font, fontSize = 9.sp)
                                Text(
                                    text = "${weeklySpent.toInt()} ₽",
                                    color = T2Colors.RedCore,
                                    fontFamily = T2Font,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("ПОКУПОК", color = T2Colors.TextMuted, fontFamily = T2Font, fontSize = 9.sp)
                                Text(
                                    text = "$weeklyTrips ЧЕК.",
                                    color = T2Colors.TextPrimary,
                                    fontFamily = T2Font,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                )
                            }
                        }

                        if (spentBudget > 0f && completed.isNotEmpty()) {
                            T2TacticalButton(
                                text = "ЗАПИСАТЬ ТЕКУЩИЙ ЧЕК (${spentBudget.toInt()} ₽)",
                                isPrimary = true,
                                onClick = {
                                    PriceHistoryStore.recordTripReceipt(
                                        spentRub = spentBudget,
                                        budgetRub = totalBudget,
                                        itemsCount = completed.size,
                                    )
                                    WeeklyGroceryPlanner.saveLastWeeklyBasket(
                                        completed.toList() + targets.toList(),
                                        totalBudget,
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        T2SectionHeader(title = "ИСТОРИЯ ЧЕКОВ (${receipts.size})")
                        if (receipts.isEmpty()) {
                            Text(
                                text = "Чеков пока нет. Завершите закупку или нажмите «Записать текущий чек».",
                                color = T2Colors.TextMuted,
                                fontFamily = T2Font,
                                fontSize = 11.sp,
                            )
                        } else {
                            receipts.forEach { rec ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(T2Colors.SurfaceElevated.copy(alpha = 0.7f), T2ChamferSmall)
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "${dateFmt.format(Date(rec.timestampMs))} · ${rec.storeName} (${rec.itemsCount} шт.)",
                                        color = T2Colors.TextPrimary,
                                        fontFamily = T2Font,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = "${rec.spentRub.toInt()} ₽",
                                        color = T2Colors.RedCore,
                                        fontFamily = T2Font,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                        }

                        T2SectionHeader(title = "ЛУЧШИЕ ЦЕНЫ (${bestPrices.size})")
                        if (bestPrices.isEmpty()) {
                            Text(
                                text = "Цены запоминаются автоматически при сканировании ценников и добавлении товаров в корзину.",
                                color = T2Colors.TextMuted,
                                fontFamily = T2Font,
                                fontSize = 11.sp,
                            )
                        } else {
                            bestPrices.forEach { r ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(T2Colors.SurfaceElevated.copy(alpha = 0.7f), T2ChamferSmall)
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "${r.displayName.uppercase()} · ${r.storeName}",
                                        color = T2Colors.TextPrimary,
                                        fontFamily = T2Font,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = "${r.priceRub.toInt()} ₽",
                                        color = Color(0xFF8CFF9A),
                                        fontFamily = T2Font,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    T2TacticalButton(
                        text = "ГОТОВО",
                        isPrimary = true,
                        onClick = { showPriceHistoryDialog = false },
                    )
                },
            )
        }

        // Clean Exit Confirmation Dialog
        if (showExitConfirmDialog) {
            AlertDialog(
                onDismissRequest = { showExitConfirmDialog = false },
                containerColor = T2Colors.SurfaceCard,
                shape = T2ChamferCard,
                title = { T2SectionHeader(title = "ВЫХОД ИЗ СИСТЕМЫ") },
                text = {
                    Text(
                        text = "Сохранить списки, бюджет и завершить работу приложения?",
                        color = T2Colors.TextPrimary,
                        fontFamily = T2Font,
                        fontSize = 12.sp,
                    )
                },
                confirmButton = {
                    T2TacticalButton(
                        text = "ВЫЙТИ",
                        isPrimary = true,
                        onClick = {
                            showExitConfirmDialog = false
                            onExitApp()
                        },
                    )
                },
                dismissButton = {
                    TextButton(onClick = { showExitConfirmDialog = false }) {
                        Text("ОТМЕНА", color = T2Colors.TextMuted, fontFamily = T2Font)
                    }
                },
            )
        }
    }
}

@Composable
private fun TelemetryCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    highlight: Boolean = false,
) {
    Column(
        modifier = modifier
            .background(T2Colors.SurfaceElevated, T2ChamferSmall)
            .border(0.7.dp, if (highlight) T2Colors.RedBright else T2Colors.RedSubtle, T2ChamferSmall)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            color = T2Colors.TextMuted,
            fontFamily = T2Font,
            fontSize = 9.sp,
            letterSpacing = 1.sp,
            maxLines = 1,
        )
        Text(
            text = value,
            color = if (highlight) T2Colors.RedBright else T2Colors.RedCore,
            fontFamily = T2Font,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f), color = T2Colors.TextPrimary, fontFamily = T2Font, fontSize = 11.sp)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = T2Colors.RedCore,
                checkedTrackColor = T2Colors.Red,
                uncheckedTrackColor = T2Colors.SurfaceElevated,
            ),
        )
    }
}

private fun extractAndAddItemsFromAi(response: String): String {
    val start = response.indexOf('[')
    val end = response.lastIndexOf(']')
    if (start == -1 || end <= start) return response

    val jsonStr = response.substring(start, end + 1)
    runCatching {
        val arr = JSONArray(jsonStr)
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val name = obj.optString("name", "").trim()
            if (name.isEmpty()) continue
            val qty = obj.optDouble("quantity", 1.0).toFloat()
            val price = obj.optDouble("price", 0.0).toFloat()
            val deptStr = obj.optString("department", "UNKNOWN").uppercase()
            val dept = runCatching { TargetManager.Department.valueOf(deptStr) }
                .getOrDefault(TargetManager.Department.UNKNOWN)

            TargetManager.addTarget(
                TargetManager.TargetItem(
                    name = name,
                    quantity = qty,
                    estimatedPrice = price,
                    department = dept,
                ),
            )
        }
    }

    val before = response.substring(0, start).trim()
    val after = response.substring(end + 1).trim()
    return listOf(before, after).filter { it.isNotBlank() }.joinToString("\n").ifBlank { "Добавлено в список." }
}

@Composable
private fun T2PresetChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(T2ChamferSmall)
            .background(if (selected) T2Colors.RedSubtle else T2Colors.SurfaceElevated, T2ChamferSmall)
            .border(0.8.dp, if (selected) T2Colors.RedBright else T2Colors.RedHairline, T2ChamferSmall)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) T2Colors.RedCore else T2Colors.TextSecondary,
            fontFamily = T2Font,
            fontWeight = FontWeight.Bold,
            fontSize = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun T2AiConfigField(
    value: String,
    label: String,
    onValueChange: (String) -> Unit,
    isSecret: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontFamily = T2Font, fontSize = 10.sp) },
        singleLine = true,
        visualTransformation = if (isSecret) PasswordVisualTransformation() else VisualTransformation.None,
        textStyle = TextStyle(color = T2Colors.TextPrimary, fontFamily = T2Font, fontSize = 11.sp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = T2Colors.RedBright,
            unfocusedBorderColor = T2Colors.RedHairline,
            focusedLabelColor = T2Colors.RedCore,
            unfocusedLabelColor = T2Colors.TextMuted,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun AiProviderCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(T2ChamferSmall)
            .background(if (selected) T2Colors.RedSubtle else T2Colors.SurfaceElevated, T2ChamferSmall)
            .border(
                width = if (selected) 1.2.dp else 0.7.dp,
                color = if (selected) T2Colors.RedBright else T2Colors.RedHairline,
                shape = T2ChamferSmall,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
    ) {
        Text(
            text = title,
            color = if (selected) T2Colors.RedCore else T2Colors.TextPrimary,
            fontFamily = T2Font,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            color = if (selected) T2Colors.TextPrimary else T2Colors.TextMuted,
            fontFamily = T2Font,
            fontSize = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
