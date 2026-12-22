package com.bitnib.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemePickerSheet(
    onThemeChanged: (StudioTheme) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val activeId = StudioColors.current.id
    val currentScale = StudioColors.uiScale
    val scalePercent = (currentScale * 100f).roundToInt()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StudioColors.Panel,
        contentColor = StudioColors.TextPrimary
    ) {
        ImmersiveDialogEffect()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "UI Scale · $scalePercent%",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    color = StudioColors.TextPrimary
                )
                QuickTogglePill("Reset 100%", abs(currentScale - 1.0f) < 0.01f) {
                    StudioColors.setUiScaleAndSave(context, 1.0f)
                }
            }

            Spacer(Modifier.height(6.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                listOf(0.75f, 0.85f, 0.90f, 1.00f, 1.10f, 1.20f).forEach { preset ->
                    val active = abs(currentScale - preset) < 0.015f
                    val pct = (preset * 100f).roundToInt()
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (active) StudioColors.AccentMcp.copy(alpha = 0.22f) else StudioColors.PanelElevated)
                            .border(
                                1.dp,
                                if (active) StudioColors.AccentMcp else StudioColors.Border,
                                RoundedCornerShape(6.dp)
                            )
                            .clickable { StudioColors.setUiScaleAndSave(context, preset) }
                            .padding(vertical = 5.dp)
                    ) {
                        Text(
                            "$pct%",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (active) StudioColors.AccentMcp else StudioColors.TextPrimary,
                            maxLines = 1
                        )
                    }
                }
            }

            Slider(
                value = currentScale,
                onValueChange = { StudioColors.setUiScaleAndSave(context, it) },
                valueRange = StudioColors.MIN_UI_SCALE..StudioColors.MAX_UI_SCALE,
                steps = 10,
                colors = SliderDefaults.colors(
                    thumbColor = StudioColors.AccentMcp,
                    activeTrackColor = StudioColors.AccentMcp
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(6.dp))

            Text(
                "App Theme (${StudioThemes.all.size} Presets)",
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = StudioColors.TextPrimary
            )
            Spacer(Modifier.height(10.dp))

            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp)
            ) {
                items(StudioThemes.all) { theme ->
                    val selected = theme.id == activeId
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(theme.panelElevated)
                            .border(
                                if (selected) 2.dp else 1.dp,
                                if (selected) theme.accentPrimary else theme.border,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable {
                                StudioColors.selectAndSave(context, theme)
                                onThemeChanged(theme)
                            }
                            .padding(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                theme.name,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = theme.textPrimary
                            )
                            Text(
                                if (theme.isLight) "LIGHT" else "DARK",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = theme.textMuted
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(theme.bg, theme.panel, theme.accentPrimary, theme.accentMcp).forEach { sw ->
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(sw)
                                        .border(1.dp, theme.border, CircleShape)
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            // Follow the system light/dark mode (Obsidian at night, Paper Light by day).
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(StudioTokens.CardShape)
                    .background(StudioColors.PanelElevated)
                    .border(StudioTokens.FlatOutline, StudioColors.Border, StudioTokens.CardShape)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Follow System Dark Mode",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = StudioColors.TextPrimary
                    )
                    Text(
                        if (StudioColors.followSystemDark) "Using system dark/light appearance"
                        else "Using the selected theme above",
                        fontSize = 10.sp,
                        color = StudioColors.TextMuted
                    )
                }
                Switch(
                    checked = StudioColors.followSystemDark,
                    onCheckedChange = { enabled ->
                        StudioColors.setFollowSystemDarkAndSave(context, enabled)
                        onThemeChanged(StudioColors.current)
                    }
                )
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}
