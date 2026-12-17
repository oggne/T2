package com.retail.shelf.presentation.tutorial

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.retail.shelf.domain.game.MissionDifficulty
import com.retail.shelf.domain.game.MissionEngine
import com.retail.shelf.domain.game.MissionPreset
import com.retail.shelf.domain.manager.DisplayMode
import com.retail.shelf.domain.manager.SettingsManager
import com.retail.shelf.presentation.theme.T2ChamferCard
import com.retail.shelf.presentation.theme.T2ChamferSmall
import com.retail.shelf.presentation.theme.T2Colors
import com.retail.shelf.presentation.theme.T2Font
import com.retail.shelf.presentation.theme.T2SectionHeader
import com.retail.shelf.presentation.theme.T2SegmentedToggle
import com.retail.shelf.presentation.theme.T2TacticalButton
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import javax.inject.Inject

@HiltViewModel
class PhonebookTutorialViewModel @Inject constructor(
    private val missionEngine: MissionEngine,
) : ViewModel() {
    fun launchMission(preset: MissionPreset, difficulty: MissionDifficulty) {
        SettingsManager.updateTutorialCompleted(true)
        missionEngine.startMission(preset, difficulty)
    }
}

@Composable
fun PhonebookTutorialScreen(
    onStartMission: () -> Unit,
    viewModel: PhonebookTutorialViewModel = hiltViewModel(),
) {
    var step by remember { mutableIntStateOf(0) }
    var selectedPreset by remember { mutableStateOf(MissionEngine.PRESETS.first()) }
    var selectedDifficulty by remember { mutableStateOf(MissionDifficulty.STANDARD) }
    var phonebookSweepIndex by remember { mutableIntStateOf(0) }

    val isGlasses = SettingsManager.displayMode == DisplayMode.GLASSES_SEETHROUGH
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val rootBg = if (isGlasses) T2Colors.Black else T2Colors.Obsidian
    val cardBg = if (isGlasses) T2Colors.GlassGlasses else T2Colors.SurfaceCard

    LaunchedEffect(Unit) {
        while (phonebookSweepIndex < 3) {
            delay(450L)
            phonebookSweepIndex++
        }
    }

    val infinite = rememberInfiniteTransition(label = "phonebook")
    val cursorAlpha by infinite.animateFloat(
        initialValue = 0.25f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(550, easing = LinearEasing), RepeatMode.Reverse),
        label = "cursorAlpha",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(rootBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .displayCutoutPadding()
            .padding(horizontal = 16.dp, vertical = if (isLandscape) 8.dp else 12.dp),
    ) {
        // Header + Skip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = "CYBERDYNE SYSTEMS // MODEL 101",
                    color = T2Colors.TextMuted,
                    fontFamily = T2Font,
                    fontSize = 10.sp,
                    letterSpacing = 1.3.sp,
                )
                Text(
                    text = when (step) {
                        0 -> "СПРАВОЧНИК ЦЕЛЕЙ"
                        1 -> "ПРОТОКОЛ МАСКИРОВКИ"
                        else -> "НИТЬ АРИАДНЫ"
                    },
                    color = T2Colors.RedCore,
                    fontFamily = T2Font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    letterSpacing = 1.2.sp,
                )
            }

            TextButton(
                onClick = {
                    viewModel.launchMission(selectedPreset, selectedDifficulty)
                    onStartMission()
                },
            ) {
                Text("ПРОПУСТИТЬ", color = T2Colors.TextSecondary, fontFamily = T2Font, fontSize = 11.sp)
            }
        }

        // Step progress dots
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (i in 0..2) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(3.dp)
                        .background(if (i <= step) T2Colors.RedBright else T2Colors.RedSubtle),
                )
            }
        }

        // Body content (adaptive 2/3-column in landscape vs scrollable column in portrait)
        val phonebookCard: @Composable () -> Unit = {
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
                        .padding(if (isLandscape) 10.dp else 12.dp),
                ) {
                    T2SectionHeader(title = "АРХИВ ДАННЫХ // ПОИСК")
                    Spacer(modifier = Modifier.height(6.dp))
                    PhonebookRow(
                        name = "КОННОР, САРА — 841-555-0192",
                        struck = phonebookSweepIndex >= 1,
                        highlighted = false,
                    )
                    PhonebookRow(
                        name = "КОННОР, ДЖОН — СТАТУС: ЗАЩИТА",
                        struck = phonebookSweepIndex >= 2,
                        highlighted = false,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "ДИРЕКТИВА: ЗАКУПКА БЕЗ РАСКРЫТИЯ",
                            color = T2Colors.RedCore,
                            fontFamily = T2Font,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(width = 7.dp, height = 12.dp)
                                .background(T2Colors.RedBright.copy(alpha = cursorAlpha)),
                        )
                    }
                }
            }
        }

        val difficultySelector: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(if (isLandscape) 4.dp else 6.dp)) {
                T2SectionHeader(title = "РЕЖИМ ОПЕРАЦИИ")
                T2SegmentedToggle(
                    options = listOf(
                        MissionDifficulty.RECON to "РАЗВЕДКА",
                        MissionDifficulty.STANDARD to "ОПЕРАЦИЯ",
                        MissionDifficulty.HARDCORE to "КИБОРГ",
                    ),
                    selected = selectedDifficulty,
                    onSelect = { selectedDifficulty = it },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = selectedDifficulty.descRu,
                    color = T2Colors.TextMuted,
                    fontFamily = T2Font,
                    fontSize = 11.sp,
                )
            }
        }

        val presetsList: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T2SectionHeader(title = "ВЫБЕРИТЕ МИССИЮ")
                MissionEngine.PRESETS.forEach { preset ->
                    val isSelected = preset.id == selectedPreset.id
                    Surface(
                        color = if (isSelected) T2Colors.SurfaceElevated else cardBg,
                        shape = T2ChamferSmall,
                        border = BorderStroke(
                            if (isSelected) 1.4.dp else 0.8.dp,
                            if (isSelected) T2Colors.RedBright else T2Colors.RedHairline,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedPreset = preset },
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .background(
                                                if (isSelected) T2Colors.RedBright else T2Colors.RedSubtle,
                                                CircleShape,
                                            ),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = preset.codename,
                                        color = if (isSelected) T2Colors.RedCore else T2Colors.TextPrimary,
                                        fontFamily = T2Font,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                    )
                                }
                                if (preset.budgetRub > 0f) {
                                    Text(
                                        text = "${preset.budgetRub.toInt()} ₽",
                                        color = T2Colors.RedBright,
                                        fontFamily = T2Font,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = preset.subtitle,
                                color = T2Colors.TextMuted,
                                fontFamily = T2Font,
                                fontSize = 11.sp,
                            )
                            AnimatedVisibility(visible = isSelected && preset.items.isNotEmpty()) {
                                Text(
                                    text = preset.items.joinToString(" · ") { it.name },
                                    color = T2Colors.TextSecondary,
                                    fontFamily = T2Font,
                                    fontSize = 10.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (isLandscape) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when (step) {
                    0 -> Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(0.45f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            phonebookCard()
                            difficultySelector()
                        }
                        Column(
                            modifier = Modifier
                                .weight(0.55f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState()),
                        ) {
                            presetsList()
                        }
                    }

                    1 -> Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        BriefingCard(
                            code = "01 // МАСКИРОВКА",
                            title = "ВЕДИТЕ СЕБЯ ЕСТЕСТВЕННО",
                            body = "Вы — киборг под прикрытием. Ваша цель — спокойно пройти по магазину, собрать список без превышения бюджета и не выдать себя блужданием по пустым отделам.",
                            cardBg = cardBg,
                            modifier = Modifier.weight(1f),
                        )
                        BriefingCard(
                            code = "02 // ЗАХВАТ ЦЕЛИ",
                            title = "3D-МАСКА И ШТРИХКОДЫ",
                            body = "Наводите визор на полки, ценники и штрихкоды. Нужный товар автоматически обведётся по контуру с 3D-сканом. Подтвердите взятие кнопкой «В КОРЗИНУ», кольцом или голосом «Беру».",
                            cardBg = cardBg,
                            modifier = Modifier.weight(1f),
                        )
                        BriefingCard(
                            code = "03 // ТАЙМЕР И РАНГ",
                            title = "СЧЁТ МИССИИ",
                            body = "100% списка + соблюдённый бюджет дают ранг S и легендарный финал T2. Если время вышло или собрана только часть — можно вернуться и дособрать остальное.",
                            cardBg = cardBg,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    else -> Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        BriefingCard(
                            code = "01 // БЕЗ GPS",
                            title = "КАРТА «НИТЬ АРИАДНЫ»",
                            body = "Внутри гипермаркетов GPS не работает. Визор сам считает шаги и повороты головы, рисуя локальную схему пройденных рядов.",
                            cardBg = cardBg,
                            modifier = Modifier.weight(1f),
                        )
                        BriefingCard(
                            code = "02 // СЕМАНТИЧЕСКИЙ РАДАР",
                            title = "ОРИЕНТАЦИЯ ПО ВЫВЕСКАМ",
                            body = "Камера читает таблички отделов и товары на полках. Если перед вами бытовая химия, а для борща нужны овощи и мясо — визор подскажет сменить сектор.",
                            cardBg = cardBg,
                            modifier = Modifier.weight(1f),
                        )
                        BriefingCard(
                            code = "03 // КРАТЧАЙШИЙ ПУТЬ НА ВЫХОД",
                            title = "ПРОТОКОЛ ЭКСТРАКЦИИ",
                            body = "Когда все цели собраны, Нить Ариадны отсекает тупики и строит кратчайший маршрут обратно к кассам и выходу со стрелкой-компасом.",
                            cardBg = cardBg,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (step) {
                    0 -> {
                        phonebookCard()
                        presetsList()
                        difficultySelector()
                    }

                    1 -> {
                        BriefingCard(
                            code = "01 // МАСКИРОВКА",
                            title = "ВЕДИТЕ СЕБЯ ЕСТЕСТВЕННО",
                            body = "Вы — киборг под прикрытием. Ваша цель — спокойно пройти по магазину, собрать список без превышения бюджета и не выдать себя блужданием по пустым отделам.",
                            cardBg = cardBg,
                        )
                        BriefingCard(
                            code = "02 // ЗАХВАТ ЦЕЛИ",
                            title = "3D-МАСКА И ШТРИХКОДЫ",
                            body = "Наводите визор на полки, ценники и штрихкоды. Нужный товар автоматически обведётся по контуру с 3D-сканом. Подтвердите взятие кнопкой «В КОРЗИНУ», кольцом или голосом «Беру».",
                            cardBg = cardBg,
                        )
                        BriefingCard(
                            code = "03 // ТАЙМЕР И РАНГ",
                            title = "СЧЁТ МИССИИ",
                            body = "100% списка + соблюдённый бюджет дают ранг S и легендарный финал T2. Если время вышло или собрана только часть — можно вернуться и дособрать остальное.",
                            cardBg = cardBg,
                        )
                    }

                    else -> {
                        BriefingCard(
                            code = "01 // БЕЗ GPS",
                            title = "КАРТА «НИТЬ АРИАДНЫ»",
                            body = "Внутри гипермаркетов GPS не работает. Визор сам считает шаги и повороты головы, рисуя локальную схему пройденных рядов.",
                            cardBg = cardBg,
                        )
                        BriefingCard(
                            code = "02 // СЕМАНТИЧЕСКИЙ РАДАР",
                            title = "ОРИЕНТАЦИЯ ПО ВЫВЕСКАМ И ТОВАРАМ",
                            body = "Камера читает таблички отделов и товары на полках. Если перед вами бытовая химия, а для борща нужны овощи и мясо — визор подскажет сменить сектор и не тратить время зря.",
                            cardBg = cardBg,
                        )
                        BriefingCard(
                            code = "03 // КРАТЧАЙШИЙ ПУТЬ НА ВЫХОД",
                            title = "ПРОТОКОЛ ЭКСТРАКЦИИ",
                            body = "Когда все цели собраны, Нить Ариадны отсекает тупики и строит кратчайший маршрут обратно к кассам и выходу со стрелкой-компасом.",
                            cardBg = cardBg,
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Bottom wizard bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (step > 0) {
                T2TacticalButton(
                    text = "НАЗАД",
                    isPrimary = false,
                    onClick = { step-- },
                    modifier = Modifier.weight(1f),
                )
            }
            if (step < 2) {
                T2TacticalButton(
                    text = "ДАЛЕЕ",
                    isPrimary = true,
                    onClick = { step++ },
                    modifier = Modifier.weight(1f),
                )
            } else {
                T2TacticalButton(
                    text = "НАЧАТЬ МИССИЮ",
                    isPrimary = true,
                    onClick = {
                        viewModel.launchMission(selectedPreset, selectedDifficulty)
                        onStartMission()
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun PhonebookRow(
    name: String,
    struck: Boolean,
    highlighted: Boolean,
) {
    Text(
        text = name,
        color = when {
            highlighted -> T2Colors.RedCore
            struck -> T2Colors.TextMuted
            else -> T2Colors.TextSecondary
        },
        textDecoration = if (struck) TextDecoration.LineThrough else TextDecoration.None,
        fontFamily = T2Font,
        fontSize = 11.sp,
        modifier = Modifier.padding(vertical = 2.dp),
    )
}

@Composable
private fun BriefingCard(
    code: String,
    title: String,
    body: String,
    cardBg: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    Surface(
        color = cardBg,
        shape = T2ChamferCard,
        border = BorderStroke(0.9.dp, T2Colors.RedHairline),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .drawBehind {
                    drawLine(
                        color = T2Colors.RedBright,
                        start = Offset(0f, 10.dp.toPx()),
                        end = Offset(0f, size.height - 6.dp.toPx()),
                        strokeWidth = 2.5.dp.toPx(),
                    )
                }
                .padding(14.dp),
        ) {
            Text(
                text = code,
                color = T2Colors.TextMuted,
                fontFamily = T2Font,
                fontSize = 10.sp,
                letterSpacing = 1.2.sp,
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = title,
                color = T2Colors.RedCore,
                fontFamily = T2Font,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = body,
                color = T2Colors.TextPrimary.copy(alpha = 0.88f),
                fontFamily = T2Font,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
        }
    }
}
