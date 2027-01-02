package com.example.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import com.example.util.LocalIsTv
import com.example.util.tvFocusGlow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.MorphPage
import com.example.data.local.MorphStyle
import com.example.ui.components.LiquidMorphMath
import com.example.ui.components.MorphImagePairCanvas
import com.example.ui.theme.AniLabBorder
import com.example.ui.theme.AniLabCard
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabSurface
import com.example.ui.theme.AniLabTextMuted
import kotlin.math.roundToInt

/**
 * Compact settings screen for selecting Off (default) or 20 distinct morphing transitions,
 * using the exact Subtitle Settings sliders with smaller preview, cards, and mini toggle switches.
 */
@Composable
fun MorphSettingsSubScreen(
    selectedStyle: MorphStyle,
    intensity: Float,
    durationMs: Int,
    edgeGlowEnabled: Boolean,
    disabledPages: Set<String>,
    onSelectStyle: (MorphStyle) -> Unit,
    onIntensityChange: (Float) -> Unit,
    onDurationMsChange: (Int) -> Unit,
    onEdgeGlowEnabledChange: (Boolean) -> Unit,
    onTogglePage: (MorphPage, Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val previewBitmaps = remember(context) {
        val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
        val first = runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.img_anime_crimson, opts)
        }.getOrNull()
        val second = runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.img_anime_celestial, opts)
        }.getOrNull()
        first to second
    }

    var localIntensity by remember(intensity) {
        mutableFloatStateOf(intensity.coerceIn(MorphStyle.MIN_INTENSITY, MorphStyle.MAX_INTENSITY))
    }
    var localDurationMs by remember(durationMs) {
        mutableFloatStateOf(durationMs.coerceIn(MorphStyle.MIN_DURATION_MS, MorphStyle.MAX_DURATION_MS).toFloat())
    }

    var replayToken by remember { mutableIntStateOf(0) }
    var swapDirection by remember { mutableStateOf(false) }
    val previewProgress = remember { Animatable(1f) }

    LaunchedEffect(selectedStyle, replayToken) {
        if (selectedStyle == MorphStyle.OFF) {
            previewProgress.snapTo(1f)
            return@LaunchedEffect
        }
        swapDirection = !swapDirection
        previewProgress.snapTo(0f)
        previewProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = localDurationMs.roundToInt()
                    .coerceIn(MorphStyle.MIN_DURATION_MS, MorphStyle.MAX_DURATION_MS),
                easing = LinearEasing
            )
        )
    }

    val allStyleRows = remember { MorphStyle.entries.chunked(3) }
    val pageRows = remember { MorphPage.entries.chunked(2) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val isTv = LocalIsTv.current
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .focusProperties { canFocus = !isTv }
                    .testTag("morph_settings_back")
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_back),
                    contentDescription = "Back",
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Morphing effects",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Active: ${selectedStyle.label}",
                    fontSize = 11.sp,
                    color = if (selectedStyle == MorphStyle.OFF) AniLabTextMuted else AniLabRed,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("morph_settings_list"),
            contentPadding = PaddingValues(
                start = if (LocalIsTv.current) 18.dp else 12.dp,
                end = if (LocalIsTv.current) 18.dp else 12.dp,
                top = 4.dp,
                bottom = 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "preview") {
                Surface(
                    color = AniLabCard,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, AniLabBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(104.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(AniLabCard)
                    ) {
                        val bmpA = if (swapDirection) previewBitmaps.first else previewBitmaps.second
                        val bmpB = if (swapDirection) previewBitmaps.second else previewBitmaps.first
                        if (bmpA != null && bmpB != null) {
                            MorphImagePairCanvas(
                                prevBitmap = bmpA,
                                nextBitmap = bmpB,
                                progress = LiquidMorphMath.easeInOutCubic(previewProgress.value),
                                morphStyle = selectedStyle,
                                intensity = localIntensity,
                                showEdgeGlow = edgeGlowEnabled,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .align(Alignment.BottomCenter)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color.Transparent, Color(0xCC121318))
                                    )
                                )
                        )
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = selectedStyle.label,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .tvFocusGlow(
                                        shape = RoundedCornerShape(100.dp),
                                        glowColor = AniLabRed,
                                        focusedScale = 1.08f,
                                        borderWidth = 2.dp
                                    )
                                    .clip(RoundedCornerShape(100.dp))
                                    .clickable(enabled = selectedStyle != MorphStyle.OFF) {
                                        replayToken++
                                    }
                                    .testTag("morph_preview_replay")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(100.dp))
                                        .background(Color(0x88121318))
                                        .border(
                                            width = 1.dp,
                                            color = if (selectedStyle != MorphStyle.OFF) AniLabRed else AniLabBorder,
                                            shape = RoundedCornerShape(100.dp)
                                        )
                                        .padding(horizontal = 10.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = if (selectedStyle == MorphStyle.OFF) "Off" else "Replay",
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "sliders") {
                Surface(
                    color = AniLabCard,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, AniLabBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Low intensity and low time are recommended for smooth animations.",
                            fontSize = 11.sp,
                            color = AniLabTextMuted,
                            lineHeight = 14.sp,
                            modifier = Modifier.testTag("morph_low_settings_tip")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Intensity",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = "${(localIntensity * 100).roundToInt()}%",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AniLabRed
                            )
                        }
                        AniLabSubtitleSlider(
                            value = localIntensity,
                            range = MorphStyle.MIN_INTENSITY..MorphStyle.MAX_INTENSITY,
                            steps = 0,
                            onValueChange = { localIntensity = it },
                            onValueChangeFinished = {
                                onIntensityChange(localIntensity)
                                if (selectedStyle != MorphStyle.OFF) replayToken++
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(32.dp)
                                .testTag("morph_intensity_slider")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Time (Duration)",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = "${localDurationMs.roundToInt()} ms",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AniLabRed
                            )
                        }
                        AniLabSubtitleSlider(
                            value = localDurationMs,
                            range = MorphStyle.MIN_DURATION_MS.toFloat()..MorphStyle.MAX_DURATION_MS.toFloat(),
                            steps = 0,
                            onValueChange = { localDurationMs = it },
                            onValueChangeFinished = {
                                val rounded = (localDurationMs / 10f).roundToInt() * 10
                                localDurationMs = rounded.toFloat()
                                onDurationMsChange(rounded)
                                if (selectedStyle != MorphStyle.OFF) replayToken++
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(32.dp)
                                .testTag("morph_duration_slider")
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .tvFocusGlow(
                                    shape = RoundedCornerShape(8.dp),
                                    glowColor = AniLabRed,
                                    focusedScale = 1.02f,
                                    borderWidth = 2.dp
                                )
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    onEdgeGlowEnabledChange(!edgeGlowEnabled)
                                    if (selectedStyle != MorphStyle.OFF) replayToken++
                                }
                                .padding(horizontal = 6.dp)
                                .testTag("morph_edge_glow_row"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "White shade / edge glow",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            CompactToggleSwitch(
                                checked = edgeGlowEnabled,
                                modifier = Modifier.testTag("morph_edge_glow_switch")
                            )
                        }
                    }
                }
            }

            item(key = "styles_grid") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    allStyleRows.forEachIndexed { rowIdx, triplet ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            triplet.forEach { style ->
                                val label = if (style == MorphStyle.OFF) "OFF" else style.modeIndex.toString().padStart(2, '0')
                                MorphStyleChipCard(
                                    style = style,
                                    indexLabel = label,
                                    selected = selectedStyle == style,
                                    onClick = {
                                        if (selectedStyle == style) {
                                            if (style != MorphStyle.OFF) replayToken++
                                        } else {
                                            onSelectStyle(style)
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat(3 - triplet.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            item(key = "page_toggles") {
                Surface(
                    color = AniLabCard,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, AniLabBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Show animation on pages",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
                        )
                        pageRows.forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                pair.forEach { page ->
                                    val isEnabled = page.tag !in disabledPages
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .tvFocusGlow(
                                                shape = RoundedCornerShape(8.dp),
                                                glowColor = AniLabRed,
                                                focusedScale = 1.04f,
                                                borderWidth = 2.dp
                                            )
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(AniLabSurface.copy(alpha = 0.65f))
                                            .border(
                                                width = 1.dp,
                                                color = if (isEnabled) AniLabRed.copy(alpha = 0.45f) else AniLabBorder,
                                                shape = RoundedCornerShape(8.dp)
                                            )
                                            .clickable { onTogglePage(page, !isEnabled) }
                                            .padding(horizontal = 8.dp, vertical = 6.dp)
                                            .testTag("morph_page_row_${page.tag}"),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = page.label,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (isEnabled) Color.White else AniLabTextMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        CompactToggleSwitch(
                                            checked = isEnabled,
                                            modifier = Modifier.testTag("morph_page_switch_${page.tag}")
                                        )
                                    }
                                }
                                if (pair.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Purely visual compact toggle switch (32.dp x 18.dp). The enclosing row handles clicks
 * with [minimumInteractiveComponentSize] to preserve accessible 48.dp touch targets.
 */
@Composable
private fun CompactToggleSwitch(
    checked: Boolean,
    modifier: Modifier = Modifier
) {
    val trackColor by animateColorAsState(
        targetValue = if (checked) AniLabRed else AniLabSurface,
        animationSpec = tween(durationMillis = 120),
        label = "compact_toggle_track"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 15.dp else 2.dp,
        animationSpec = tween(durationMillis = 120),
        label = "compact_toggle_thumb"
    )
    Box(
        modifier = modifier
            .width(32.dp)
            .height(18.dp)
            .clip(CircleShape)
            .background(trackColor)
            .border(
                width = 1.dp,
                color = if (checked) AniLabRed else AniLabBorder,
                shape = CircleShape
            ),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(13.dp)
                .clip(CircleShape)
                .background(if (checked) Color.White else AniLabTextMuted)
        )
    }
}

@Composable
private fun MorphStyleChipCard(
    style: MorphStyle,
    indexLabel: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (selected) AniLabRed.copy(alpha = 0.16f) else AniLabCard,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(
            width = if (selected) 1.25.dp else 1.dp,
            color = if (selected) AniLabRed else AniLabBorder
        ),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .tvFocusGlow(
                shape = RoundedCornerShape(10.dp),
                glowColor = AniLabRed,
                focusedScale = 1.05f,
                borderWidth = 2.dp
            )
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag("morph_style_${style.tag}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = indexLabel,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) AniLabRed else AniLabTextMuted
                )
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(if (selected) AniLabRed else Color.Transparent)
                )
            }
            Text(
                text = style.label,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
