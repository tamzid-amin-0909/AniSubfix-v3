package com.example.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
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
 * Settings screen allowing the user to switch between Off (default) and 20 distinct
 * two-frame morphing transitions, using the exact same slider style as Subtitle Settings.
 */
@Composable
fun MorphSettingsSubScreen(
    selectedStyle: MorphStyle,
    intensity: Float,
    durationMs: Int,
    onSelectStyle: (MorphStyle) -> Unit,
    onIntensityChange: (Float) -> Unit,
    onDurationMsChange: (Int) -> Unit,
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("morph_settings_back")
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_back),
                    contentDescription = "Back",
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Morphing effects",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Active: ${selectedStyle.label}",
                    fontSize = 12.sp,
                    color = if (selectedStyle == MorphStyle.OFF) AniLabTextMuted else AniLabRed,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        val activeRows = remember { MorphStyle.activeStyles.chunked(2) }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("morph_settings_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "preview") {
                Surface(
                    color = AniLabCard,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, AniLabBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(172.dp)
                            .clip(RoundedCornerShape(16.dp))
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
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp)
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
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = selectedStyle.label,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            OutlinedButton(
                                onClick = { replayToken++ },
                                enabled = selectedStyle != MorphStyle.OFF,
                                shape = RoundedCornerShape(100.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (selectedStyle != MorphStyle.OFF) AniLabRed else AniLabBorder
                                ),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("morph_preview_replay")
                            ) {
                                Text(
                                    text = if (selectedStyle == MorphStyle.OFF) "Off" else "Replay",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            item(key = "sliders") {
                Surface(
                    color = AniLabCard,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, AniLabBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Intensity",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = "${(localIntensity * 100).roundToInt()}%",
                                fontSize = 13.sp,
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

                        Spacer(modifier = Modifier.height(4.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Time (Duration)",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = "${localDurationMs.roundToInt()} ms",
                                fontSize = 13.sp,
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
                    }
                }
            }

            item(key = "style_off") {
                MorphStyleCard(
                    style = MorphStyle.OFF,
                    indexLabel = "OFF",
                    selected = selectedStyle == MorphStyle.OFF,
                    onClick = { onSelectStyle(MorphStyle.OFF) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            items(count = activeRows.size, key = { idx -> "row_$idx" }) { rowIdx ->
                val pair = activeRows[rowIdx]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    pair.forEach { style ->
                        MorphStyleCard(
                            style = style,
                            indexLabel = style.modeIndex.toString().padStart(2, '0'),
                            selected = selectedStyle == style,
                            onClick = {
                                if (selectedStyle == style) {
                                    replayToken++
                                } else {
                                    onSelectStyle(style)
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun MorphStyleCard(
    style: MorphStyle,
    indexLabel: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (selected) AniLabRed.copy(alpha = 0.16f) else AniLabCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) AniLabRed else AniLabBorder
        ),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("morph_style_${style.tag}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = indexLabel,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) AniLabRed else AniLabTextMuted
                )
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (selected) AniLabRed else Color.Transparent)
                )
            }
            Text(
                text = style.label,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
