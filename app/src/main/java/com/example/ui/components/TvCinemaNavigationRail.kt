package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.theme.AniLabAvatarBg
import com.example.ui.theme.AniLabBorder
import com.example.ui.theme.AniLabObsidian
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabRedOpacity
import com.example.ui.theme.AniLabSurface
import com.example.ui.theme.AniLabTextMuted
import com.example.ui.theme.AniLabTextPrimary
import com.example.util.tvFocusGlow

data class TvRailDestination(
    val key: String,
    val label: String,
    val iconRes: Int,
    val testTag: String,
    val isSelected: Boolean,
    val onClick: () -> Unit
)

/**
 * AniLife Cinema-inspired collapsible navigation rail exclusively for Android TV,
 * styled with AniLab's exact obsidian/surface/red theme tokens.
 * - Stays sleek (68.dp) when idle so maximum screen area goes to cinema artwork.
 * - Smoothly expands (204.dp) when focused by D-pad or hovered by pointer.
 * - Shows active user avatar pinned at the bottom for quick profile switching.
 */
@Composable
fun TvCinemaNavigationRail(
    destinations: List<TvRailDestination>,
    displayName: String,
    avatarUrl: String,
    isProfileSelected: Boolean,
    onLogoClick: () -> Unit,
    onProfileClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var railHasFocus by remember { mutableStateOf(false) }
    var railHovered by remember { mutableStateOf(false) }
    val expanded = railHasFocus || railHovered

    val targetWidth by animateDpAsState(
        targetValue = if (expanded) 204.dp else 72.dp,
        animationSpec = spring(stiffness = 420f, dampingRatio = 0.85f),
        label = "tv_rail_width"
    )

    val railBrush = remember(AniLabObsidian, AniLabSurface) {
        Brush.verticalGradient(
            colors = listOf(
                AniLabObsidian.copy(alpha = 0.96f),
                AniLabSurface.copy(alpha = 0.94f),
                AniLabObsidian.copy(alpha = 0.98f)
            )
        )
    }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(targetWidth)
            .background(railBrush)
            .onFocusChanged { railHasFocus = it.hasFocus }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        when (event.type) {
                            PointerEventType.Enter -> railHovered = true
                            PointerEventType.Exit -> railHovered = false
                            else -> Unit
                        }
                    }
                }
            }
            .testTag("tv_cinema_nav_rail")
    ) {
        // Hairline right divider styled with AniLabBorder + subtle active sheen
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(1.dp)
                .background(
                    if (expanded) AniLabRed.copy(alpha = 0.35f)
                    else AniLabBorder.copy(alpha = 0.7f)
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 20.dp),
            horizontalAlignment = if (expanded) Alignment.Start else Alignment.CenterHorizontally
        ) {
            // Top Brand Emblem
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .tvFocusGlow(
                        shape = RoundedCornerShape(14.dp),
                        glowColor = AniLabRed,
                        focusedScale = 1.04f,
                        borderWidth = 1.5.dp
                    )
                    .clickable(onClick = onLogoClick)
                    .padding(horizontal = if (expanded) 8.dp else 4.dp, vertical = 8.dp)
                    .testTag("tv_rail_logo")
            ) {
                Box(
                    modifier = Modifier.size(36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_app),
                        contentDescription = "AniLab",
                        modifier = Modifier.size(34.dp)
                    )
                }
                AnimatedVisibility(
                    visible = expanded,
                    enter = fadeIn(tween(150)),
                    exit = fadeOut(tween(100))
                ) {
                    Text(
                        text = "AniLab TV",
                        color = AniLabTextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 10.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(26.dp))

            // Primary navigation destinations
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                destinations.forEach { dest ->
                    TvCinemaRailItem(
                        destination = dest,
                        expanded = expanded
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Bottom pinned Profile Avatar pill (Cinema rail signature)
            val profileBg by animateColorAsState(
                targetValue = if (isProfileSelected) AniLabRedOpacity else Color.Transparent,
                animationSpec = tween(160),
                label = "tv_rail_profile_bg"
            )
            val profileBorder = if (isProfileSelected) AniLabRed else AniLabBorder.copy(alpha = 0.8f)

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (expanded) Arrangement.Start else Arrangement.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(profileBg)
                    .tvFocusGlow(
                        shape = RoundedCornerShape(14.dp),
                        glowColor = AniLabRed,
                        focusedScale = 1.04f,
                        borderWidth = 2.dp
                    )
                    .clickable(onClick = onProfileClick)
                    .padding(horizontal = if (expanded) 8.dp else 4.dp)
                    .testTag("nav_profile")
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(AniLabAvatarBg)
                        .border(1.5.dp, profileBorder, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (avatarUrl.isNotBlank() && avatarUrl.startsWith("http", ignoreCase = true)) {
                        AsyncImage(
                            model = avatarUrl,
                            contentDescription = displayName.ifBlank { "Profile" },
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Image(
                            painter = painterResource(id = R.drawable.ic_profile),
                            contentDescription = displayName.ifBlank { "Profile" },
                            modifier = Modifier.size(18.dp),
                            colorFilter = ColorFilter.tint(
                                if (isProfileSelected) AniLabRed else AniLabTextPrimary
                            )
                        )
                    }
                }
                AnimatedVisibility(
                    visible = expanded,
                    enter = fadeIn(tween(150)),
                    exit = fadeOut(tween(100))
                ) {
                    Column(modifier = Modifier.padding(start = 10.dp)) {
                        Text(
                            text = displayName.ifBlank { "Profile" },
                            color = AniLabTextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Profile & Settings",
                            color = AniLabTextMuted,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvCinemaRailItem(
    destination: TvRailDestination,
    expanded: Boolean
) {
    val bgColor by animateColorAsState(
        targetValue = if (destination.isSelected) AniLabRedOpacity else Color.Transparent,
        animationSpec = tween(160),
        label = "tv_rail_item_bg"
    )
    val tintColor by animateColorAsState(
        targetValue = if (destination.isSelected) AniLabRed else AniLabTextMuted,
        animationSpec = tween(160),
        label = "tv_rail_item_tint"
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (expanded) Arrangement.Start else Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .then(
                if (destination.isSelected) {
                    Modifier.border(1.dp, AniLabRed.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                } else {
                    Modifier
                }
            )
            .tvFocusGlow(
                shape = RoundedCornerShape(14.dp),
                glowColor = AniLabRed,
                focusedScale = 1.04f,
                borderWidth = 2.dp
            )
            .clickable(onClick = destination.onClick)
            .padding(horizontal = if (expanded) 12.dp else 4.dp)
            .testTag(destination.testTag)
    ) {
        if (destination.isSelected && expanded) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(20.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(AniLabRed)
            )
            Spacer(modifier = Modifier.width(10.dp))
        }
        Image(
            painter = painterResource(id = destination.iconRes),
            contentDescription = destination.label,
            modifier = Modifier.size(21.dp),
            colorFilter = ColorFilter.tint(tintColor)
        )
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(100))
        ) {
            Text(
                text = destination.label,
                color = if (destination.isSelected) AniLabTextPrimary else AniLabTextMuted,
                fontSize = 14.sp,
                fontWeight = if (destination.isSelected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 12.dp)
            )
        }
    }
}
