package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import com.example.util.LocalIsTv
import com.example.util.tvFocusGlow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.AnimeComment
import com.example.data.model.CommentReply
import com.example.data.model.GifItem
import com.example.data.model.LiveChatMessage
import com.example.data.model.MalCharacterItem
import com.example.data.local.ProfileNameValidator
import com.example.data.model.SharedAnimeCard
import com.example.data.remote.comments.SafeGifFilter
import com.example.ui.theme.AniLabAvatarBg
import com.example.ui.theme.AniLabBorder
import com.example.ui.theme.AniLabButtonGray
import com.example.ui.theme.AniLabCard
import com.example.ui.theme.AniLabChipInactive
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabSurface
import com.example.ui.theme.AniLabTextBody
import com.example.ui.theme.AniLabTextMuted
import com.example.ui.theme.AniLabTextSecondary

enum class CommentTabMode {
    LIVE,
    ANIME
}

/**
 * Driven strictly by the updater JSON `ShowBranding` flag (defaults to false).
 * When true, displays KLIPY attribution badges and the required "Search KLIPY" placeholder.
 */
val LocalShowKlipyBranding = staticCompositionLocalOf { false }

private val KlipyViolet = Color(0xFF8800FF)
private val KlipyDeepPurple = Color(0xFF5000A1)
private val KlipyYellow = Color(0xFFF8DB3A)
private val KlipyBadgeBg = Color(0xFF1A112A)
private const val KLIPY_ATTRIBUTION_URL = "https://klipy.com"

private fun isKlipyHostedUrl(url: String): Boolean {
    val lower = url.lowercase()
    return lower.contains(".klipy.com") || lower.contains("://klipy.com")
}

@Composable
fun KlipyLogoMark(
    size: Dp = 18.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val corner = w * 0.28f
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(KlipyViolet, KlipyDeepPurple),
                start = Offset.Zero,
                end = Offset(w, h)
            ),
            cornerRadius = CornerRadius(corner, corner)
        )
        // Stylized geometric "K" with KLIPY brand yellow spark accent
        val strokeW = (w * 0.16f).coerceAtLeast(1.6f)
        drawLine(
            color = Color.White,
            start = Offset(w * 0.30f, h * 0.23f),
            end = Offset(w * 0.30f, h * 0.77f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        drawLine(
            color = Color.White,
            start = Offset(w * 0.36f, h * 0.50f),
            end = Offset(w * 0.71f, h * 0.24f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        drawLine(
            color = KlipyYellow,
            start = Offset(w * 0.38f, h * 0.50f),
            end = Offset(w * 0.72f, h * 0.76f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun KlipyPoweredByBadge(
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val uriHandler = LocalUriHandler.current
    val badgeShape = RoundedCornerShape(100.dp)
    Row(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .tvFocusGlow(shape = badgeShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
            .clip(badgeShape)
            .background(KlipyBadgeBg)
            .border(
                width = 1.dp,
                color = KlipyViolet.copy(alpha = 0.55f),
                shape = badgeShape
            )
            .clickable {
                runCatching { uriHandler.openUri(KLIPY_ATTRIBUTION_URL) }
            }
            .padding(
                horizontal = if (compact) 8.dp else 10.dp,
                vertical = if (compact) 4.dp else 5.dp
            )
            .testTag("klipy_powered_by_badge"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        KlipyLogoMark(size = if (compact) 14.dp else 16.dp)
        Spacer(modifier = Modifier.width(if (compact) 5.dp else 6.dp))
        Text(
            text = "Powered by ",
            fontSize = if (compact) 9.5.sp else 10.5.sp,
            color = Color.White.copy(alpha = 0.74f),
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
        Text(
            text = "KLIPY",
            fontSize = if (compact) 10.sp else 11.sp,
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.6.sp,
            maxLines = 1
        )
    }
}

@Composable
fun CommentAvatarBadge(
    avatarUrl: String?,
    initials: String,
    size: Dp = 38.dp,
    fontSizeSp: Int = 12,
    backgroundColor: Color = AniLabAvatarBg,
    contentDescription: String = "User avatar",
    modifier: Modifier = Modifier
) {
    val safeUrl = avatarUrl?.takeIf { SafeGifFilter.isSafeMalAvatarUrl(it) }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(backgroundColor),
        contentAlignment = Alignment.Center
    ) {
        if (safeUrl != null) {
            AsyncImage(
                model = safeUrl,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = initials,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = fontSizeSp.sp
                ),
                color = AniLabRed
            )
        }
    }
}

@Composable
fun AnimeCharactersRow(
    characters: List<MalCharacterItem>,
    isLoading: Boolean,
    selectedAvatarUrl: String,
    onSelectCharacter: (MalCharacterItem) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!isLoading && characters.isEmpty()) return

    var pendingCharacter by remember { mutableStateOf<MalCharacterItem?>(null) }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Characters",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "Tap to set avatar",
                fontSize = 10.sp,
                color = AniLabTextSecondary
            )
        }
        Spacer(modifier = Modifier.height(8.dp))

        if (isLoading && characters.isEmpty()) {
            val shimmerTransition = rememberInfiniteTransition(label = "char_shimmer")
            val shimmerAlpha by shimmerTransition.animateFloat(
                initialValue = 0.28f,
                targetValue = 0.65f,
                animationSpec = infiniteRepeatable(
                    animation = tween(750),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "char_shimmer_alpha"
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                userScrollEnabled = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("characters_skeleton_row")
            ) {
                items(6) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(56.dp)
                            .padding(vertical = 2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(AniLabCard.copy(alpha = shimmerAlpha + 0.2f))
                                .border(
                                    width = 1.dp,
                                    color = Color.White.copy(alpha = 0.08f * shimmerAlpha),
                                    shape = CircleShape
                                )
                        )
                        Spacer(modifier = Modifier.height(5.dp))
                        Box(
                            modifier = Modifier
                                .width(42.dp)
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(AniLabCard.copy(alpha = shimmerAlpha + 0.15f))
                        )
                    }
                }
            }
        } else {
            val isTv = LocalIsTv.current
            LazyRow(
                contentPadding = PaddingValues(
                    horizontal = 24.dp,
                    vertical = if (isTv) 8.dp else 0.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(if (isTv) 12.dp else 10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(characters, key = { it.id }) { character ->
                    val isSelected = selectedAvatarUrl.isNotBlank() &&
                        selectedAvatarUrl == character.imageUrl
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(56.dp)
                            .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.08f, borderWidth = 2.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { pendingCharacter = character }
                            .padding(vertical = 2.dp)
                            .testTag("character_avatar_${character.id}")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(AniLabCard)
                                .border(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) AniLabRed else Color.White.copy(alpha = 0.14f),
                                    shape = CircleShape
                                )
                        ) {
                            AsyncImage(
                                model = character.imageUrl,
                                contentDescription = character.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(AniLabRed)
                                        .border(1.5.dp, AniLabSurface, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Selected avatar",
                                        tint = Color.White,
                                        modifier = Modifier.size(10.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = character.name,
                            fontSize = 10.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) Color.White else AniLabTextBody,
                            maxLines = 1,
                            lineHeight = 12.sp,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }

    pendingCharacter?.let { ch ->
        AlertDialog(
            onDismissRequest = { pendingCharacter = null },
            containerColor = AniLabSurface,
            titleContentColor = Color.White,
            textContentColor = AniLabTextBody,
            title = {
                Text(
                    text = "Set chat profile picture?",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
            },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CommentAvatarBadge(
                        avatarUrl = ch.imageUrl,
                        initials = ch.name.take(2).uppercase(),
                        size = 52.dp,
                        contentDescription = ch.name
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Use ${ch.name} as your profile picture and name in comments and live chat? Only the character image and name are sent.",
                        fontSize = 13.sp,
                        color = AniLabTextBody
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSelectCharacter(ch)
                        pendingCharacter = null
                    },
                    modifier = Modifier
                        .tvFocusGlow(shape = RoundedCornerShape(100.dp), glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                        .testTag("confirm_character_avatar")
                ) {
                    Text("Use Character", color = AniLabRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingCharacter = null },
                    modifier = Modifier.tvFocusGlow(shape = RoundedCornerShape(100.dp), glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                ) {
                    Text("Cancel", color = AniLabTextSecondary)
                }
            }
        )
    }
}

@Composable
fun CommentModeSwitcher(
    selectedMode: CommentTabMode,
    totalAnimeComments: Int,
    liveCount: Int,
    isLiveConnected: Boolean,
    onSelectMode: (CommentTabMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val pulseTransition = rememberInfiniteTransition(label = "live_dot_pulse")
    val dotAlpha by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "live_dot_alpha"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(AniLabCard)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val liveSelected = selectedMode == CommentTabMode.LIVE
        val tabPillShape = RoundedCornerShape(8.dp)
        Row(
            modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .tvFocusGlow(shape = tabPillShape, glowColor = AniLabRed, focusedScale = 1.04f, borderWidth = 2.dp)
                .clip(tabPillShape)
                .background(if (liveSelected) AniLabRed.copy(alpha = 0.18f) else Color.Transparent)
                .border(
                    width = if (liveSelected) 1.dp else 0.dp,
                    color = if (liveSelected) AniLabRed.copy(alpha = 0.65f) else Color.Transparent,
                    shape = tabPillShape
                )
                .clickable { onSelectMode(CommentTabMode.LIVE) }
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .testTag("comment_mode_live"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .alpha(if (isLiveConnected || liveSelected) dotAlpha else 0.6f)
                    .clip(CircleShape)
                    .background(if (isLiveConnected) Color(0xFF22C55E) else AniLabRed)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = if (liveCount > 0) "Live ($liveCount)" else "Live Chat",
                fontSize = 11.sp,
                fontWeight = if (liveSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (liveSelected) Color.White else AniLabTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        val animeSelected = selectedMode == CommentTabMode.ANIME
        Row(
            modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .tvFocusGlow(shape = tabPillShape, glowColor = AniLabRed, focusedScale = 1.04f, borderWidth = 2.dp)
                .clip(tabPillShape)
                .background(if (animeSelected) Color.White.copy(alpha = 0.12f) else Color.Transparent)
                .border(
                    width = if (animeSelected) 1.dp else 0.dp,
                    color = if (animeSelected) Color.White.copy(alpha = 0.3f) else Color.Transparent,
                    shape = tabPillShape
                )
                .clickable { onSelectMode(CommentTabMode.ANIME) }
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .testTag("comment_mode_anime"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_send_comment),
                contentDescription = "This anime comments",
                tint = if (animeSelected) Color.White else AniLabTextSecondary,
                modifier = Modifier.size(12.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = if (totalAnimeComments > 0) "This Anime ($totalAnimeComments)" else "This Anime",
                fontSize = 11.sp,
                fontWeight = if (animeSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (animeSelected) Color.White else AniLabTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun CommentModeIconButtons(
    selectedMode: CommentTabMode,
    isLiveConnected: Boolean,
    onSelectMode: (CommentTabMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val liveSelected = selectedMode == CommentTabMode.LIVE
    val animeSelected = selectedMode == CommentTabMode.ANIME
    val pulseTransition = rememberInfiniteTransition(label = "live_icon_pulse")
    val dotAlpha by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "live_icon_dot_alpha"
    )

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        // Live Chat broadcast signal icon
        IconButton(
            onClick = { onSelectMode(CommentTabMode.LIVE) },
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .tvFocusGlow(shape = RoundedCornerShape(10.dp), glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                .testTag("comment_mode_live")
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (liveSelected) AniLabRed.copy(alpha = 0.18f) else AniLabCard)
                    .border(
                        width = 1.dp,
                        color = if (liveSelected) AniLabRed.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(10.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                val iconTint = if (liveSelected) AniLabRed else AniLabTextSecondary
                Canvas(modifier = Modifier.size(18.dp)) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val strokeW = 1.8.dp.toPx()
                    val stroke = Stroke(width = strokeW, cap = StrokeCap.Round)
                    // Inner waves
                    val r1 = size.minDimension * 0.24f
                    drawArc(
                        color = iconTint,
                        startAngle = 140f,
                        sweepAngle = 80f,
                        useCenter = false,
                        topLeft = Offset(cx - r1, cy - r1),
                        size = Size(r1 * 2f, r1 * 2f),
                        style = stroke
                    )
                    drawArc(
                        color = iconTint,
                        startAngle = -40f,
                        sweepAngle = 80f,
                        useCenter = false,
                        topLeft = Offset(cx - r1, cy - r1),
                        size = Size(r1 * 2f, r1 * 2f),
                        style = stroke
                    )
                    // Outer waves
                    val r2 = size.minDimension * 0.42f
                    drawArc(
                        color = iconTint.copy(alpha = 0.78f),
                        startAngle = 135f,
                        sweepAngle = 90f,
                        useCenter = false,
                        topLeft = Offset(cx - r2, cy - r2),
                        size = Size(r2 * 2f, r2 * 2f),
                        style = stroke
                    )
                    drawArc(
                        color = iconTint.copy(alpha = 0.78f),
                        startAngle = -45f,
                        sweepAngle = 90f,
                        useCenter = false,
                        topLeft = Offset(cx - r2, cy - r2),
                        size = Size(r2 * 2f, r2 * 2f),
                        style = stroke
                    )
                    // Center live dot
                    drawCircle(
                        color = iconTint,
                        radius = 2.1.dp.toPx(),
                        center = Offset(cx, cy)
                    )
                }
                if (isLiveConnected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(3.dp)
                            .size(5.dp)
                            .alpha(dotAlpha)
                            .clip(CircleShape)
                            .background(Color(0xFF22C55E))
                    )
                }
            }
        }

        // This Anime comment bubble icon
        IconButton(
            onClick = { onSelectMode(CommentTabMode.ANIME) },
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .tvFocusGlow(shape = RoundedCornerShape(10.dp), glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                .testTag("comment_mode_anime")
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (animeSelected) Color.White.copy(alpha = 0.14f) else AniLabCard)
                    .border(
                        width = 1.dp,
                        color = if (animeSelected) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(10.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                val iconTint = if (animeSelected) Color.White else AniLabTextSecondary
                Canvas(modifier = Modifier.size(16.dp)) {
                    val w = size.width
                    val h = size.height
                    val strokeW = 1.6.dp.toPx()
                    val bubblePath = Path().apply {
                        val r = 2.8.dp.toPx()
                        val b = h * 0.78f
                        moveTo(r, 1f)
                        lineTo(w - r, 1f)
                        quadraticTo(w - 1f, 1f, w - 1f, r)
                        lineTo(w - 1f, b - r)
                        quadraticTo(w - 1f, b, w - r, b)
                        lineTo(w * 0.42f, b)
                        lineTo(w * 0.18f, h - 1f)
                        lineTo(w * 0.22f, b)
                        lineTo(r, b)
                        quadraticTo(1f, b, 1f, b - r)
                        lineTo(1f, r)
                        quadraticTo(1f, 1f, r, 1f)
                        close()
                    }
                    drawPath(
                        path = bubblePath,
                        color = iconTint,
                        style = Stroke(width = strokeW, join = StrokeJoin.Round, cap = StrokeCap.Round)
                    )
                    drawLine(
                        color = iconTint,
                        start = Offset(w * 0.26f, h * 0.31f),
                        end = Offset(w * 0.74f, h * 0.31f),
                        strokeWidth = strokeW * 0.8f,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = iconTint,
                        start = Offset(w * 0.26f, h * 0.52f),
                        end = Offset(w * 0.58f, h * 0.52f),
                        strokeWidth = strokeW * 0.8f,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

@Composable
fun CommentGifPreview(
    gifUrl: String,
    showBranding: Boolean = LocalShowKlipyBranding.current,
    modifier: Modifier = Modifier
) {
    if (!SafeGifFilter.isSafeGifUrl(gifUrl)) return
    val showKlipyWatermark = showBranding && isKlipyHostedUrl(gifUrl)
    Box(
        modifier = modifier
            .width(216.dp)
            .aspectRatio(1.1f)
            .clip(RoundedCornerShape(10.dp))
            .background(AniLabCard)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
    ) {
        AsyncImage(
            model = gifUrl,
            contentDescription = "Animated GIF",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(5.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color.Black.copy(alpha = 0.65f))
                .padding(horizontal = 4.dp, vertical = 1.dp)
        ) {
            Text(
                text = "GIF",
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        }
        if (showKlipyWatermark) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(5.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(KlipyBadgeBg.copy(alpha = 0.86f))
                    .border(0.5.dp, KlipyViolet.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
                    .testTag("gif_klipy_watermark"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(KlipyYellow)
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = "KLIPY",
                    fontSize = 7.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White,
                    letterSpacing = 0.4.sp
                )
            }
        }
    }
}

@Composable
fun SharedAnimeMiniCard(
    card: SharedAnimeCard,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val miniCardShape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier
            .fillMaxWidth(0.88f)
            .tvFocusGlow(shape = miniCardShape, glowColor = AniLabRed, focusedScale = 1.03f, borderWidth = 2.dp)
            .clip(miniCardShape)
            .background(AniLabCard)
            .border(1.dp, Color.White.copy(alpha = 0.1f), miniCardShape)
            .clickable(onClick = onClick)
            .padding(6.dp)
            .testTag("shared_anime_card_${card.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(30.dp)
                .height(42.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(AniLabButtonGray)
        ) {
            if (card.posterUrl.startsWith("https://")) {
                AsyncImage(
                    model = card.posterUrl,
                    contentDescription = card.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = card.title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp
                ),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            val meta = listOfNotNull(
                card.type.takeIf { it.isNotBlank() },
                card.episodeTag?.takeIf { it.isNotBlank() }
            ).joinToString(" • ")
            Text(
                text = if (meta.isNotBlank()) "Watching • $meta" else "Tap to view anime",
                fontSize = 9.sp,
                color = AniLabRed,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun EnhancedCommentComposer(
    draft: String,
    onDraftChange: (String) -> Unit,
    placeholder: String,
    isLiveMode: Boolean,
    attachAnimeEnabled: Boolean,
    onToggleAttachAnime: () -> Unit,
    currentAnimeCard: SharedAnimeCard,
    selectedGifUrl: String?,
    onClearGif: () -> Unit,
    onOpenGifPicker: () -> Unit,
    replyingToAuthor: String?,
    replyingToPreview: String?,
    onCancelReply: () -> Unit,
    statusError: String?,
    onSend: () -> Unit,
    isGifAllow: Boolean = true,
    onInputFocusChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        AnimatedVisibility(visible = !statusError.isNullOrBlank()) {
            Text(
                text = statusError.orEmpty(),
                fontSize = 10.sp,
                color = AniLabRed,
                modifier = Modifier.padding(bottom = 4.dp, start = 4.dp)
            )
        }

        AnimatedVisibility(visible = !replyingToAuthor.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(AniLabChipInactive)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Replying to @$replyingToAuthor",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AniLabRed,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                val cancelShape = RoundedCornerShape(6.dp)
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .tvFocusGlow(shape = cancelShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                        .clip(cancelShape)
                        .clickable(onClick = onCancelReply)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .testTag("comment_reply_cancel"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Cancel",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = AniLabTextSecondary
                    )
                }
            }
        }

        val showGifPreview = isGifAllow && !selectedGifUrl.isNullOrBlank()
        val showCardPreview = isLiveMode && attachAnimeEnabled
        AnimatedVisibility(visible = showGifPreview || showCardPreview) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showCardPreview) {
                    Box(
                        modifier = Modifier
                            .height(58.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(AniLabCard)
                            .border(1.dp, AniLabRed.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                            .padding(start = 6.dp, end = 28.dp, top = 5.dp, bottom = 5.dp)
                            .testTag("comment_selected_card_preview")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.height(48.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(32.dp)
                                    .height(46.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(AniLabButtonGray)
                            ) {
                                val posterData = currentAnimeCard.posterUrl
                                if (posterData.startsWith("https://") || posterData.startsWith("http://")) {
                                    AsyncImage(
                                        model = posterData,
                                        contentDescription = currentAnimeCard.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(
                                modifier = Modifier.width(126.dp),
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = currentAnimeCard.title,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val meta = listOfNotNull(
                                    currentAnimeCard.type.takeIf { it.isNotBlank() },
                                    currentAnimeCard.episodeTag?.takeIf { it.isNotBlank() }
                                ).joinToString(" • ").ifBlank { "Watching" }
                                Text(
                                    text = meta,
                                    fontSize = 9.5.sp,
                                    color = AniLabRed,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(
                            onClick = onToggleAttachAnime,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(0.dp)
                                .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.1f, borderWidth = 2.dp)
                                .testTag("comment_selected_card_remove")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.72f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Remove attached card",
                                    tint = Color.White,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                    }
                }

                if (showGifPreview) {
                    Box(
                        modifier = Modifier
                            .height(58.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(AniLabCard)
                    ) {
                        AsyncImage(
                            model = selectedGifUrl,
                            contentDescription = "Selected GIF",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .width(82.dp)
                                .height(58.dp)
                        )
                        IconButton(
                            onClick = onClearGif,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.1f, borderWidth = 2.dp)
                                .testTag("comment_selected_gif_remove")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.72f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Remove selected GIF",
                                    tint = Color.White,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val composerShape = RoundedCornerShape(12.dp)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 38.dp)
                    .tvFocusGlow(shape = composerShape, glowColor = AniLabRed, focusedScale = 1.02f, borderWidth = 2.dp)
                    .clip(composerShape)
                    .background(AniLabChipInactive)
                    .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f).padding(vertical = 6.dp)) {
                    if (draft.isEmpty()) {
                        Text(
                            text = if (!replyingToAuthor.isNullOrBlank()) "Write a reply…" else placeholder,
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                            color = AniLabTextMuted
                        )
                    }
                    BasicTextField(
                        value = draft,
                        onValueChange = { if (it.length <= 500) onDraftChange(it) },
                        cursorBrush = SolidColor(AniLabRed),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = Color.White,
                            fontSize = 13.sp
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { onInputFocusChanged(it.isFocused) }
                            .testTag("detail_comment_input")
                    )
                }
                if (isGifAllow) {
                    val gifBtnShape = RoundedCornerShape(6.dp)
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .tvFocusGlow(shape = gifBtnShape, glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                            .clip(gifBtnShape)
                            .clickable(onClick = onOpenGifPicker)
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                            .testTag("comment_gif_picker_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "GIF",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (selectedGifUrl != null) AniLabRed else AniLabTextSecondary
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                    .size(38.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onSend)
                    .testTag("detail_comment_send"),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_send_comment),
                    contentDescription = "Send message",
                    modifier = Modifier.size(38.dp)
                )
            }
        }
    }
}

data class LiveChatThread(
    val root: LiveChatMessage,
    val replies: List<LiveChatMessage> = emptyList()
)

fun groupLiveChatThreads(messages: List<LiveChatMessage>): List<LiveChatThread> {
    if (messages.isEmpty()) return emptyList()
    val byId = messages.associateBy { it.id }

    fun resolveRootId(msg: LiveChatMessage): String? {
        var curId = msg.replyToId ?: return null
        val visited = HashSet<String>()
        var foundRoot: String? = null
        while (curId.isNotBlank() && visited.add(curId)) {
            val parent = byId[curId] ?: break
            foundRoot = parent.id
            curId = parent.replyToId ?: break
        }
        return foundRoot?.takeIf { it != msg.id }
    }

    val repliesByRoot = LinkedHashMap<String, MutableList<LiveChatMessage>>()
    val roots = mutableListOf<LiveChatMessage>()

    for (msg in messages) {
        val rootId = resolveRootId(msg)
        if (rootId != null) {
            repliesByRoot.getOrPut(rootId) { mutableListOf() }.add(msg)
        } else {
            roots.add(msg)
        }
    }

    return roots.map { root ->
        val replies = repliesByRoot[root.id]
            ?.sortedBy { it.createdAtMs }
            .orEmpty()
        LiveChatThread(root = root, replies = replies)
    }
}

@Composable
fun LiveChatThreadItem(
    thread: LiveChatThread,
    likedIds: Set<String>,
    ownIds: Set<String>,
    currentUserId: String,
    onToggleLike: (String) -> Unit,
    onReply: (LiveChatMessage) -> Unit,
    onDelete: (String) -> Unit,
    onAnimeCardClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val root = thread.root
    var repliesExpanded by remember(root.id) { mutableStateOf(false) }
    var showDeleteConfirm by remember(root.id) { mutableStateOf(false) }
    val rootLiked = root.id in likedIds
    val rootOwn = root.id in ownIds || (currentUserId.isNotBlank() && root.userId == currentUserId)

    Column(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CommentAvatarBadge(
                avatarUrl = root.avatarUrl,
                initials = root.avatarInitials,
                size = 34.dp,
                fontSizeSp = 12,
                backgroundColor = AniLabChipInactive,
                contentDescription = root.author
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = root.author,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (rootOwn) {
                IconButton(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier
                        .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                        .testTag("live_msg_delete_${root.id}")
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_more_option),
                        contentDescription = "Delete message",
                        modifier = Modifier.size(16.dp),
                        colorFilter = ColorFilter.tint(Color.White)
                    )
                }
            }
        }

        if (!root.replyToAuthor.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = "@${root.replyToAuthor}",
                fontSize = 11.sp,
                color = AniLabRed,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (root.content.isNotBlank()) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = root.content,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp
                ),
                color = Color.White
            )
        }
        if (!root.gifUrl.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(5.dp))
            CommentGifPreview(gifUrl = root.gifUrl)
        }
        root.attachedAnime?.let { card ->
            Spacer(modifier = Modifier.height(5.dp))
            SharedAnimeMiniCard(
                card = card,
                onClick = { onAnimeCardClick(card.id) }
            )
        }

        Spacer(modifier = Modifier.height(2.dp))
        val actionShape = RoundedCornerShape(6.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .tvFocusGlow(shape = actionShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                    .clip(actionShape)
                    .clickable { onToggleLike(root.id) }
                    .padding(horizontal = 3.dp, vertical = 2.dp)
                    .testTag("live_msg_like_${root.id}"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(
                        id = if (rootLiked) R.drawable.ic_liked else R.drawable.ic_unlike
                    ),
                    contentDescription = if (rootLiked) "Unlike message" else "Like message",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = "${root.likes}",
                    fontSize = 11.sp,
                    color = if (rootLiked) AniLabRed else Color.White
                )
            }

            Spacer(modifier = Modifier.width(10.dp))
            Row(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .tvFocusGlow(shape = actionShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                    .clip(actionShape)
                    .clickable {
                        repliesExpanded = true
                        onReply(root)
                    }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .testTag("live_msg_reply_${root.id}"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = R.drawable.reply_share_left),
                    contentDescription = "Reply",
                    modifier = Modifier.size(13.dp),
                    colorFilter = ColorFilter.tint(Color.White)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Reply",
                    fontSize = 11.sp,
                    color = Color.White
                )
            }

            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = root.timeAgo,
                fontSize = 11.sp,
                color = AniLabTextSecondary
            )
        }

        if (thread.replies.isNotEmpty()) {
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                modifier = Modifier
                    .padding(start = 26.dp)
                    .minimumInteractiveComponentSize()
                    .tvFocusGlow(shape = actionShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                    .clip(actionShape)
                    .clickable { repliesExpanded = !repliesExpanded }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .testTag("live_view_replies_${root.id}"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (repliesExpanded) {
                        "Hide replies"
                    } else {
                        "View ${thread.replies.size} ${if (thread.replies.size == 1) "reply" else "replies"}"
                    },
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = AniLabRed
                )
                Spacer(modifier = Modifier.width(5.dp))
                Image(
                    painter = painterResource(id = R.drawable.ic_arrow_down),
                    contentDescription = null,
                    modifier = Modifier
                        .size(12.dp)
                        .rotate(if (repliesExpanded) 180f else 0f),
                    colorFilter = ColorFilter.tint(AniLabRed)
                )
            }

            if (repliesExpanded) {
                Spacer(modifier = Modifier.height(4.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    thread.replies.forEach { reply ->
                        val replyLiked = reply.id in likedIds
                        val replyOwn = reply.id in ownIds ||
                            (currentUserId.isNotBlank() && reply.userId == currentUserId)
                        LiveChatReplyInlineRow(
                            reply = reply,
                            isLiked = replyLiked,
                            isOwn = replyOwn,
                            onToggleLike = { onToggleLike(reply.id) },
                            onReply = { onReply(reply) },
                            onDelete = { onDelete(reply.id) },
                            onAnimeCardClick = onAnimeCardClick
                        )
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        CommentDeleteConfirmDialog(
            label = "Delete message",
            onConfirm = {
                showDeleteConfirm = false
                onDelete(root.id)
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }
}

@Composable
private fun LiveChatReplyInlineRow(
    reply: LiveChatMessage,
    isLiked: Boolean,
    isOwn: Boolean,
    onToggleLike: () -> Unit,
    onReply: () -> Unit,
    onDelete: () -> Unit,
    onAnimeCardClick: (String) -> Unit
) {
    var showDeleteConfirm by remember(reply.id) { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_reply_comment),
            contentDescription = null,
            modifier = Modifier
                .padding(start = 8.dp)
                .width(18.dp)
                .height(22.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = 2.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CommentAvatarBadge(
                    avatarUrl = reply.avatarUrl,
                    initials = reply.avatarInitials,
                    size = 28.dp,
                    fontSizeSp = 10,
                    backgroundColor = AniLabChipInactive,
                    contentDescription = reply.author
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = reply.author,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isOwn) {
                    IconButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier
                            .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                            .testTag("live_msg_delete_${reply.id}")
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_more_option),
                            contentDescription = "Delete your reply",
                            modifier = Modifier.size(16.dp),
                            colorFilter = ColorFilter.tint(Color.White)
                        )
                    }
                }
            }
            if (!reply.replyToAuthor.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "@${reply.replyToAuthor}",
                    fontSize = 11.sp,
                    color = AniLabRed,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (reply.content.isNotBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = reply.content,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = Color.White
                )
            }
            if (!reply.gifUrl.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                CommentGifPreview(gifUrl = reply.gifUrl)
            }
            reply.attachedAnime?.let { card ->
                Spacer(modifier = Modifier.height(4.dp))
                SharedAnimeMiniCard(
                    card = card,
                    onClick = { onAnimeCardClick(card.id) }
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            val replyActionShape = RoundedCornerShape(6.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .tvFocusGlow(shape = replyActionShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                        .clip(replyActionShape)
                        .clickable(onClick = onToggleLike)
                        .padding(horizontal = 3.dp, vertical = 2.dp)
                        .testTag("live_msg_like_${reply.id}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(
                            id = if (isLiked) R.drawable.ic_liked else R.drawable.ic_unlike
                        ),
                        contentDescription = if (isLiked) "Unlike reply" else "Like reply",
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "${reply.likes}",
                        fontSize = 11.sp,
                        color = if (isLiked) AniLabRed else Color.White
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .tvFocusGlow(shape = replyActionShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                        .clip(replyActionShape)
                        .clickable(onClick = onReply)
                        .padding(horizontal = 3.dp, vertical = 2.dp)
                        .testTag("live_msg_reply_${reply.id}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.reply_share_left),
                        contentDescription = "Reply",
                        modifier = Modifier.size(13.dp),
                        colorFilter = ColorFilter.tint(Color.White)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Reply",
                        fontSize = 11.sp,
                        color = Color.White
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = reply.timeAgo,
                    fontSize = 11.sp,
                    color = AniLabTextSecondary
                )
            }
        }
    }
    if (showDeleteConfirm) {
        CommentDeleteConfirmDialog(
            label = "Delete reply",
            onConfirm = {
                showDeleteConfirm = false
                onDelete()
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }
}

@Composable
fun LiveChatMessageRow(
    message: LiveChatMessage,
    isLiked: Boolean,
    isOwn: Boolean,
    onToggleLike: () -> Unit,
    onReply: () -> Unit,
    onDelete: () -> Unit,
    onAnimeCardClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    LiveChatThreadItem(
        thread = LiveChatThread(root = message),
        likedIds = if (isLiked) setOf(message.id) else emptySet(),
        ownIds = if (isOwn) setOf(message.id) else emptySet(),
        currentUserId = if (isOwn) message.userId else "",
        onToggleLike = { onToggleLike() },
        onReply = { onReply() },
        onDelete = { onDelete() },
        onAnimeCardClick = onAnimeCardClick,
        modifier = modifier
    )
}

@Composable
fun AnimeCommentThreadItem(
    comment: AnimeComment,
    isLiked: Boolean,
    isOwn: Boolean,
    likedReplyIds: Set<String>,
    ownReplyIds: Set<String>,
    isTopPinned: Boolean = false,
    onToggleLike: () -> Unit,
    onReply: (parentId: String, replyToAuthor: String) -> Unit,
    onDelete: () -> Unit,
    onReport: () -> Unit,
    onToggleReplyLike: (String) -> Unit,
    onDeleteReply: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var repliesExpanded by remember(comment.id) { mutableStateOf(false) }
    var showDeleteConfirm by remember(comment.id) { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CommentAvatarBadge(
                avatarUrl = comment.avatarUrl,
                initials = comment.avatarInitials,
                size = 34.dp,
                fontSizeSp = 12,
                backgroundColor = AniLabChipInactive,
                contentDescription = comment.author
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = comment.author,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isTopPinned) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(AniLabRed.copy(alpha = 0.22f))
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            Text("TOP", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = AniLabRed)
                        }
                    }
                }
                if (!comment.episodeTag.isNullOrBlank()) {
                    Text(
                        text = comment.episodeTag,
                        fontSize = 10.sp,
                        color = AniLabTextSecondary
                    )
                }
            }
            if (isOwn) {
                IconButton(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier
                        .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                        .testTag("detail_comment_delete_${comment.id}")
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_more_option),
                        contentDescription = "Delete your comment",
                        modifier = Modifier.size(16.dp),
                        colorFilter = ColorFilter.tint(Color.White)
                    )
                }
            } else {
                val reportShape = RoundedCornerShape(6.dp)
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .tvFocusGlow(shape = reportShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                        .clip(reportShape)
                        .clickable(onClick = onReport)
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                        .testTag("detail_comment_report_${comment.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Report", fontSize = 10.sp, color = AniLabTextMuted)
                }
            }
        }

        if (comment.content.isNotBlank()) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = comment.content,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp
                ),
                color = Color.White
            )
        }
        if (!comment.gifUrl.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(5.dp))
            CommentGifPreview(gifUrl = comment.gifUrl)
        }
        Spacer(modifier = Modifier.height(2.dp))

        val commentActionShape = RoundedCornerShape(6.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .tvFocusGlow(shape = commentActionShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                    .clip(commentActionShape)
                    .clickable(onClick = onToggleLike)
                    .padding(horizontal = 3.dp, vertical = 2.dp)
                    .testTag("detail_comment_like_${comment.id}"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(
                        id = if (isLiked) R.drawable.ic_liked else R.drawable.ic_unlike
                    ),
                    contentDescription = if (isLiked) "Unlike comment" else "Like comment",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = "${comment.likes}",
                    fontSize = 11.sp,
                    color = if (isLiked) AniLabRed else Color.White
                )
            }

            Spacer(modifier = Modifier.width(10.dp))
            Row(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .tvFocusGlow(shape = commentActionShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                    .clip(commentActionShape)
                    .clickable {
                        repliesExpanded = true
                        onReply(comment.id, comment.author)
                    }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .testTag("detail_comment_reply_${comment.id}"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = R.drawable.reply_share_left),
                    contentDescription = "Reply",
                    modifier = Modifier.size(13.dp),
                    colorFilter = ColorFilter.tint(Color.White)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Reply",
                    fontSize = 11.sp,
                    color = Color.White
                )
            }

            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = comment.timeAgo,
                fontSize = 11.sp,
                color = AniLabTextSecondary
            )
        }

        if (comment.replies.isNotEmpty()) {
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                modifier = Modifier
                    .padding(start = 26.dp)
                    .minimumInteractiveComponentSize()
                    .tvFocusGlow(shape = commentActionShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                    .clip(commentActionShape)
                    .clickable { repliesExpanded = !repliesExpanded }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .testTag("comment_view_replies_${comment.id}"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (repliesExpanded) {
                        "Hide replies"
                    } else {
                        "View ${comment.replies.size} ${if (comment.replies.size == 1) "reply" else "replies"}"
                    },
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = AniLabRed
                )
                Spacer(modifier = Modifier.width(5.dp))
                Image(
                    painter = painterResource(id = R.drawable.ic_arrow_down),
                    contentDescription = null,
                    modifier = Modifier
                        .size(12.dp)
                        .rotate(if (repliesExpanded) 180f else 0f),
                    colorFilter = ColorFilter.tint(AniLabRed)
                )
            }

            if (repliesExpanded) {
                Spacer(modifier = Modifier.height(4.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    comment.replies.forEach { reply ->
                        CommentReplyInlineRow(
                            reply = reply,
                            isLiked = reply.id in likedReplyIds,
                            isOwn = reply.id in ownReplyIds || reply.author == "You",
                            onToggleLike = { onToggleReplyLike(reply.id) },
                            onReply = { onReply(comment.id, reply.author) },
                            onDelete = { onDeleteReply(reply.id) }
                        )
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        CommentDeleteConfirmDialog(
            label = "Delete comment",
            onConfirm = {
                showDeleteConfirm = false
                onDelete()
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }
}

@Composable
private fun CommentReplyInlineRow(
    reply: CommentReply,
    isLiked: Boolean,
    isOwn: Boolean,
    onToggleLike: () -> Unit,
    onReply: () -> Unit,
    onDelete: () -> Unit
) {
    var showDeleteConfirm by remember(reply.id) { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_reply_comment),
            contentDescription = null,
            modifier = Modifier
                .padding(start = 8.dp)
                .width(18.dp)
                .height(22.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = 2.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CommentAvatarBadge(
                    avatarUrl = reply.avatarUrl,
                    initials = reply.avatarInitials,
                    size = 28.dp,
                    fontSizeSp = 10,
                    backgroundColor = AniLabChipInactive,
                    contentDescription = reply.author
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = reply.author,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isOwn) {
                    IconButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_more_option),
                            contentDescription = "Delete your reply",
                            modifier = Modifier.size(16.dp),
                            colorFilter = ColorFilter.tint(Color.White)
                        )
                    }
                }
            }
            if (!reply.replyToAuthor.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "@${reply.replyToAuthor}",
                    fontSize = 11.sp,
                    color = AniLabRed,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (reply.content.isNotBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = reply.content,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = Color.White
                )
            }
            if (!reply.gifUrl.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                CommentGifPreview(gifUrl = reply.gifUrl)
            }
            Spacer(modifier = Modifier.height(2.dp))
            val inlineReplyShape = RoundedCornerShape(6.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .tvFocusGlow(shape = inlineReplyShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                        .clip(inlineReplyShape)
                        .clickable(onClick = onToggleLike)
                        .padding(horizontal = 3.dp, vertical = 2.dp)
                        .testTag("reply_like_${reply.id}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(
                            id = if (isLiked) R.drawable.ic_liked else R.drawable.ic_unlike
                        ),
                        contentDescription = if (isLiked) "Unlike reply" else "Like reply",
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "${reply.likes}",
                        fontSize = 11.sp,
                        color = if (isLiked) AniLabRed else Color.White
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .tvFocusGlow(shape = inlineReplyShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                        .clip(inlineReplyShape)
                        .clickable(onClick = onReply)
                        .padding(horizontal = 3.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.reply_share_left),
                        contentDescription = "Reply",
                        modifier = Modifier.size(13.dp),
                        colorFilter = ColorFilter.tint(Color.White)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Reply",
                        fontSize = 11.sp,
                        color = Color.White
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = reply.timeAgo,
                    fontSize = 11.sp,
                    color = AniLabTextSecondary
                )
            }
        }
    }
    if (showDeleteConfirm) {
        CommentDeleteConfirmDialog(
            label = "Delete reply",
            onConfirm = {
                showDeleteConfirm = false
                onDelete()
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommentDeleteConfirmDialog(
    label: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = AniLabCard,
        contentColor = Color.White,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 8.dp, bottom = 6.dp)
                    .width(38.dp)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(AniLabButtonGray)
            )
        }
    ) {
        val delConfirmShape = RoundedCornerShape(12.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .tvFocusGlow(shape = delConfirmShape, glowColor = AniLabRed, focusedScale = 1.02f, borderWidth = 2.dp)
                .clip(delConfirmShape)
                .clickable(onClick = onConfirm)
                .padding(horizontal = 24.dp, vertical = 20.dp)
                .testTag("comment_delete_confirm"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_delete),
                contentDescription = null,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Text(
                text = label,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
        }
        HorizontalDivider(color = AniLabBorder, thickness = 1.dp)
        Spacer(modifier = Modifier.height(28.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SfwGifPickerSheet(
    gifs: List<GifItem>,
    isLoading: Boolean,
    blockedNsfw: Boolean,
    onSearch: (String) -> Unit,
    onPickGif: (String) -> Unit,
    onDismiss: () -> Unit,
    showBranding: Boolean = LocalShowKlipyBranding.current
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AniLabSurface,
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 540.dp)
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "GIFs",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White
                )
                if (showBranding) {
                    KlipyPoweredByBadge(compact = true)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            val gifSearchShape = RoundedCornerShape(12.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .tvFocusGlow(shape = gifSearchShape, glowColor = AniLabRed, focusedScale = 1.02f, borderWidth = 2.dp)
                    .clip(gifSearchShape)
                    .background(AniLabCard)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = if (showBranding) "Search KLIPY" else "Search GIFs",
                    tint = if (showBranding) KlipyViolet else AniLabTextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = if (showBranding) "Search KLIPY" else "Search GIFs...",
                            fontSize = 13.sp,
                            color = AniLabTextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = {
                            searchQuery = it
                            if (it.length >= 2 || it.isEmpty()) {
                                onSearch(it)
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSearch(searchQuery) }),
                        cursorBrush = SolidColor(if (showBranding) KlipyViolet else AniLabRed),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White, fontSize = 13.sp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("gif_picker_search")
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            searchQuery = ""
                            onSearch("")
                        },
                        modifier = Modifier.tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear search",
                            tint = AniLabTextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (blockedNsfw) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "That search is not allowed. Please try another GIF search.",
                    fontSize = 12.sp,
                    color = AniLabRed
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (isLoading) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(240.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = if (showBranding) KlipyViolet else AniLabRed, modifier = Modifier.size(30.dp))
                }
            } else if (gifs.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(200.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No GIFs found. Try searching another word.",
                        fontSize = 13.sp,
                        color = AniLabTextMuted
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 350.dp)
                ) {
                    items(gifs, key = { it.url }) { gif ->
                        val gifItemShape = RoundedCornerShape(10.dp)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1.1f)
                                .tvFocusGlow(shape = gifItemShape, glowColor = AniLabRed, focusedScale = 1.05f, borderWidth = 2.dp)
                                .clip(gifItemShape)
                                .background(AniLabCard)
                                .clickable { onPickGif(gif.url) }
                                .testTag("gif_item_${gif.url.hashCode()}")
                        ) {
                            AsyncImage(
                                model = gif.url,
                                contentDescription = gif.label.ifBlank { "GIF" },
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }

            if (showBranding) {
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    KlipyPoweredByBadge(compact = false)
                }
            }
        }
    }
}

@Composable
fun CommentCardHeaderChip(
    enabled: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val headerChipShape = RoundedCornerShape(100.dp)
    Row(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .tvFocusGlow(shape = headerChipShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
            .clip(headerChipShape)
            .background(if (enabled) AniLabRed.copy(alpha = 0.16f) else AniLabCard)
            .border(
                width = 1.dp,
                color = if (enabled) AniLabRed.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.12f),
                shape = headerChipShape
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("live_attach_anime_toggle"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(13.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(if (enabled) AniLabRed else Color.Transparent)
                .border(
                    width = 1.2.dp,
                    color = if (enabled) AniLabRed else AniLabTextSecondary,
                    shape = RoundedCornerShape(3.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (enabled) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(10.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = "Card",
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) Color.White else AniLabTextSecondary,
            maxLines = 1
        )
    }
}

@Composable
fun CommentListSkeleton(
    count: Int = 4,
    modifier: Modifier = Modifier
) {
    val shimmerTransition = rememberInfiniteTransition(label = "comment_skeleton_shimmer")
    val shimmerAlpha by shimmerTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.62f,
        animationSpec = infiniteRepeatable(
            animation = tween(800),
            repeatMode = RepeatMode.Reverse
        ),
        label = "comment_skeleton_alpha"
    )
    val barColor = AniLabCard.copy(alpha = (shimmerAlpha + 0.25f).coerceAtMost(0.95f))

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("comments_skeleton_list"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        repeat(count) { idx ->
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(barColor)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .width(if (idx % 2 == 0) 96.dp else 124.dp)
                            .height(11.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(barColor)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(if (idx % 2 == 0) 0.88f else 0.72f)
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(barColor)
                )
                Spacer(modifier = Modifier.height(5.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(if (idx % 2 == 0) 0.56f else 0.44f)
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(barColor)
                )
                Spacer(modifier = Modifier.height(7.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        modifier = Modifier
                            .width(34.dp)
                            .height(9.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(barColor)
                    )
                    Box(
                        modifier = Modifier
                            .width(38.dp)
                            .height(9.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(barColor)
                    )
                    Box(
                        modifier = Modifier
                            .width(46.dp)
                            .height(9.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(barColor)
                    )
                }
            }
        }
    }
}

@Composable
fun CommentNameRequiredDialog(
    initialName: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var nameDraft by remember(initialName) {
        val seed = ProfileNameValidator.sanitizeInput(initialName)
        mutableStateOf(if (seed.equals("Demo", ignoreCase = true)) "" else seed)
    }
    var attemptedSubmit by remember { mutableStateOf(false) }
    val liveError = remember(nameDraft, attemptedSubmit) {
        if (nameDraft.isNotBlank() || attemptedSubmit) {
            ProfileNameValidator.validationError(nameDraft)
        } else {
            null
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AniLabSurface,
        titleContentColor = Color.White,
        textContentColor = AniLabTextBody,
        title = {
            Text(
                text = "Set your display name",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Choose a display name before posting a comment or live chat message.",
                    fontSize = 12.5.sp,
                    color = AniLabTextSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                val nameBoxShape = RoundedCornerShape(10.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocusGlow(shape = nameBoxShape, glowColor = AniLabRed, focusedScale = 1.02f, borderWidth = 2.dp)
                        .clip(nameBoxShape)
                        .background(AniLabCard)
                        .border(
                            width = 1.dp,
                            color = if (liveError != null) AniLabRed else Color.White.copy(alpha = 0.14f),
                            shape = nameBoxShape
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    if (nameDraft.isEmpty()) {
                        Text(
                            text = "e.g. Gojo-Fan99",
                            fontSize = 13.sp,
                            color = AniLabTextMuted
                        )
                    }
                    BasicTextField(
                        value = nameDraft,
                        onValueChange = { raw ->
                            nameDraft = ProfileNameValidator.sanitizeInput(raw)
                        },
                        singleLine = true,
                        cursorBrush = SolidColor(AniLabRed),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = Color.White,
                            fontSize = 13.sp
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                attemptedSubmit = true
                                if (ProfileNameValidator.validationError(nameDraft) == null) {
                                    onSave(nameDraft.trim())
                                }
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("comment_name_dialog_input")
                    )
                }
                Spacer(modifier = Modifier.height(5.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = liveError ?: "Letters, numbers, and - only",
                        fontSize = 10.5.sp,
                        color = if (liveError != null) AniLabRed else AniLabTextMuted,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${nameDraft.length}/${ProfileNameValidator.MAX_LENGTH}",
                        fontSize = 10.5.sp,
                        color = AniLabTextSecondary
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    attemptedSubmit = true
                    if (ProfileNameValidator.validationError(nameDraft) == null) {
                        onSave(nameDraft.trim())
                    }
                },
                modifier = Modifier
                    .tvFocusGlow(shape = RoundedCornerShape(100.dp), glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                    .testTag("comment_name_dialog_save")
            ) {
                Text("Save & Send", color = AniLabRed, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .tvFocusGlow(shape = RoundedCornerShape(100.dp), glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                    .testTag("comment_name_dialog_cancel")
            ) {
                Text("Cancel", color = AniLabTextSecondary)
            }
        }
    )
}

