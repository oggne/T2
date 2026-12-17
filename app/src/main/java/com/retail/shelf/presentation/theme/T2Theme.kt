package com.retail.shelf.presentation.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class VisorPalette(
    val titleRu: String,
    val shortRu: String,
    val accent: Color,
    val bright: Color,
    val core: Color,
    val obsidian: Color,
    val surface: Color,
    val surfaceCard: Color,
    val surfaceElevated: Color,
    val glassDark: Color,
    val textSecondary: Color,
    val textMuted: Color,
) {
    T800_CRIMSON(
        titleRu = "К-800 КРАСНЫЙ",
        shortRu = "К-800",
        accent = Color(0xFFFF241B),
        bright = Color(0xFFFF4D42),
        core = Color(0xFFFFF0EC),
        obsidian = Color(0xFF070202),
        surface = Color(0xFF0E0303),
        surfaceCard = Color(0xFF110404),
        surfaceElevated = Color(0xFF1B0606),
        glassDark = Color(0xCC0A0202),
        textSecondary = Color(0xFFD9847C),
        textMuted = Color(0x8CFF6B60),
    ),
    TX_PLASMA(
        titleRu = "T-X ПЛАЗМА",
        shortRu = "T-X",
        accent = Color(0xFF18A8FF),
        bright = Color(0xFF4DC4FF),
        core = Color(0xFFECF8FF),
        obsidian = Color(0xFF02060A),
        surface = Color(0xFF040B12),
        surfaceCard = Color(0xFF061019),
        surfaceElevated = Color(0xFF0A1B29),
        glassDark = Color(0xCC030A11),
        textSecondary = Color(0xFF7CC2E6),
        textMuted = Color(0x8C66B4DE),
    ),
    NIGHT_OPS(
        titleRu = "НОЧНОЙ ЗЕЛЁНЫЙ",
        shortRu = "НОЧЬ",
        accent = Color(0xFF18E070),
        bright = Color(0xFF52F79A),
        core = Color(0xFFECFFF4),
        obsidian = Color(0xFF020804),
        surface = Color(0xFF041008),
        surfaceCard = Color(0xFF06160B),
        surfaceElevated = Color(0xFF0B2413),
        glassDark = Color(0xCC030D06),
        textSecondary = Color(0xFF7ED9A4),
        textMuted = Color(0x8C66C78E),
    ),
    LIQUID_CHROME(
        titleRu = "ХРОМ T-1000",
        shortRu = "ХРОМ",
        accent = Color(0xFFC8D6E5),
        bright = Color(0xFFE4EEF7),
        core = Color(0xFFFFFFFF),
        obsidian = Color(0xFF06080A),
        surface = Color(0xFF0B0E12),
        surfaceCard = Color(0xFF10151B),
        surfaceElevated = Color(0xFF1A222B),
        glassDark = Color(0xCC090D12),
        textSecondary = Color(0xFFB0C0D0),
        textMuted = Color(0x8C95A8BA),
    ),
}

object T2Colors {
    var activePalette by mutableStateOf(VisorPalette.T800_CRIMSON)

    // Pure #000000 = full optical transparency on INMO Air 3 waveguides
    val Black = Color(0xFF000000)
    val GlassGlasses = Color(0x88000000)
    val TextPrimary = Color(0xFFFFF2EE)

    val Obsidian: Color get() = activePalette.obsidian
    val GlassDark: Color get() = activePalette.glassDark
    val Surface: Color get() = activePalette.surface
    val SurfaceCard: Color get() = activePalette.surfaceCard
    val SurfaceElevated: Color get() = activePalette.surfaceElevated

    val Red: Color get() = activePalette.accent
    val RedBright: Color get() = activePalette.bright
    val RedCore: Color get() = activePalette.core
    val RedDim: Color get() = activePalette.accent.copy(alpha = 0.40f)
    val RedHairline: Color get() = activePalette.accent.copy(alpha = 0.30f)
    val RedSubtle: Color get() = activePalette.accent.copy(alpha = 0.15f)
    val RedFaint: Color get() = activePalette.accent.copy(alpha = 0.09f)
    val PanelOverlay: Color get() = activePalette.glassDark

    val TextSecondary: Color get() = activePalette.textSecondary
    val TextMuted: Color get() = activePalette.textMuted
}

val T2Font = FontFamily.Monospace

val T2ChamferSmall = CutCornerShape(topStart = 6.dp, bottomEnd = 6.dp)
val T2ChamferMedium = CutCornerShape(topStart = 10.dp, bottomEnd = 10.dp)
val T2ChamferCard = CutCornerShape(topStart = 14.dp, bottomEnd = 14.dp, topEnd = 2.dp, bottomStart = 2.dp)

private val T2Typography = Typography(
    titleLarge = TextStyle(
        fontFamily = T2Font,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        letterSpacing = 1.8.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = T2Font,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        letterSpacing = 1.2.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = T2Font,
        fontSize = 13.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = T2Font,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        letterSpacing = 1.2.sp,
    ),
)

@Composable
fun T2Theme(content: @Composable () -> Unit) {
    val palette = T2Colors.activePalette
    val colorScheme = darkColorScheme(
        primary = palette.accent,
        onPrimary = T2Colors.Black,
        primaryContainer = palette.surfaceElevated,
        onPrimaryContainer = palette.bright,
        secondary = palette.bright,
        onSecondary = T2Colors.Black,
        background = T2Colors.Black,
        onBackground = T2Colors.TextPrimary,
        surface = palette.surfaceCard,
        onSurface = T2Colors.TextPrimary,
        surfaceVariant = palette.surfaceElevated,
        onSurfaceVariant = palette.textMuted,
        error = palette.bright,
        onError = T2Colors.Black,
        outline = palette.accent.copy(alpha = 0.30f),
    )

    MaterialTheme(
        colorScheme = colorScheme,
        typography = T2Typography,
        content = content,
    )
}

@Composable
fun T2TacticalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isPrimary: Boolean = false,
    isActive: Boolean = false,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val bgColor = when {
        isPrimary -> T2Colors.Red
        isActive -> T2Colors.Red.copy(alpha = 0.24f)
        else -> T2Colors.GlassDark
    }
    val contentColor = when {
        isPrimary -> T2Colors.Black
        isActive -> T2Colors.RedCore
        else -> T2Colors.TextPrimary
    }
    val borderColor = when {
        isPrimary -> T2Colors.RedBright
        isActive -> T2Colors.RedBright
        else -> T2Colors.RedHairline
    }

    Surface(
        onClick = onClick,
        color = bgColor,
        contentColor = contentColor,
        shape = T2ChamferSmall,
        border = BorderStroke(0.9.dp, borderColor),
        modifier = modifier.height(40.dp),
    ) {
        Row(
            modifier = Modifier
                .drawBehind {
                    if (!isPrimary) {
                        val tick = 5.dp.toPx()
                        val accent = T2Colors.RedBright.copy(alpha = 0.7f)
                        drawLine(accent, Offset(0f, size.height - tick), Offset(0f, size.height), 1.4.dp.toPx())
                        drawLine(accent, Offset(0f, size.height), Offset(tick, size.height), 1.4.dp.toPx())
                        drawLine(accent, Offset(size.width - tick, 0f), Offset(size.width, 0f), 1.4.dp.toPx())
                        drawLine(accent, Offset(size.width, 0f), Offset(size.width, tick), 1.4.dp.toPx())
                    }
                }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (leadingIcon != null) {
                leadingIcon()
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = text,
                fontFamily = T2Font,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 1.2.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun <T> T2SegmentedToggle(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    surfaceColor: Color = T2Colors.GlassDark,
) {
    Row(
        modifier = modifier
            .clip(T2ChamferSmall)
            .background(surfaceColor, T2ChamferSmall)
            .border(0.8.dp, T2Colors.RedHairline, T2ChamferSmall)
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Box(
                modifier = Modifier
                    .clip(T2ChamferSmall)
                    .background(if (isSelected) T2Colors.Red else Color.Transparent, T2ChamferSmall)
                    .clickable { onSelect(value) }
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (isSelected) T2Colors.Black else T2Colors.TextSecondary,
                    fontFamily = T2Font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    letterSpacing = 1.0.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
fun T2SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .background(T2Colors.RedBright, CircleShape),
        )
        Spacer(modifier = Modifier.width(7.dp))
        Text(
            text = title,
            color = T2Colors.TextSecondary,
            fontFamily = T2Font,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            letterSpacing = 1.4.sp,
            maxLines = 1,
            softWrap = false,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .height(0.8.dp)
                .background(T2Colors.RedHairline),
        )
        if (!trailing.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = trailing,
                color = T2Colors.TextMuted,
                fontFamily = T2Font,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                letterSpacing = 1.0.sp,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
