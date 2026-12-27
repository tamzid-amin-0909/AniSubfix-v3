package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.AnimeComment
import com.example.data.model.CommentReply
import com.example.data.model.GifItem
import com.example.data.model.LiveChatMessage
import com.example.data.model.SharedAnimeCard
import com.example.data.remote.comments.SafeGifFilter
import com.example.ui.theme.AniLabAvatarBg
import com.example.ui.theme.AniLabButtonGray
import com.example.ui.theme.AniLabCard
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabSurface
import com.example.ui.theme.AniLabTextBody
import com.example.ui.theme.AniLabTextMuted
import com.example.ui.theme.AniLabTextSecondary

enum class CommentTabMode {
    LIVE,
    ANIME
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
            .clip(RoundedCornerShape(14.dp))
            .background(AniLabCard)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val liveSelected = selectedMode == CommentTabMode.LIVE
        Row(
            modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(10.dp))
                .background(if (liveSelected) AniLabRed.copy(alpha = 0.18f) else Color.Transparent)
                .border(
                    width = if (liveSelected) 1.dp else 0.dp,
                    color = if (liveSelected) AniLabRed.copy(alpha = 0.65f) else Color.Transparent,
                    shape = RoundedCornerShape(10.dp)
                )
                .clickable { onSelectMode(CommentTabMode.LIVE) }
                .padding(horizontal = 10.dp, vertical = 10.dp)
                .testTag("comment_mode_live"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .alpha(if (isLiveConnected || liveSelected) dotAlpha else 0.6f)
                    .clip(CircleShape)
                    .background(if (isLiveConnected) Color(0xFF22C55E) else AniLabRed)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (liveCount > 0) "Live ($liveCount)" else "Live Chat",
                fontSize = 12.sp,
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
                .clip(RoundedCornerShape(10.dp))
                .background(if (animeSelected) Color.White.copy(alpha = 0.12f) else Color.Transparent)
                .border(
                    width = if (animeSelected) 1.dp else 0.dp,
                    color = if (animeSelected) Color.White.copy(alpha = 0.3f) else Color.Transparent,
                    shape = RoundedCornerShape(10.dp)
                )
                .clickable { onSelectMode(CommentTabMode.ANIME) }
                .padding(horizontal = 10.dp, vertical = 10.dp)
                .testTag("comment_mode_anime"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_send_comment),
                contentDescription = "This anime comments",
                tint = if (animeSelected) Color.White else AniLabTextSecondary,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "This Anime ($totalAnimeComments)",
                fontSize = 12.sp,
                fontWeight = if (animeSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (animeSelected) Color.White else AniLabTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun CommentGifPreview(
    gifUrl: String,
    modifier: Modifier = Modifier
) {
    if (!SafeGifFilter.isSafeGifUrl(gifUrl)) return
    Box(
        modifier = modifier
            .fillMaxWidth(0.72f)
            .heightIn(min = 100.dp, max = 170.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(AniLabCard)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
    ) {
        AsyncImage(
            model = gifUrl,
            contentDescription = "Animated GIF",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp, max = 170.dp)
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(6.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color.Black.copy(alpha = 0.65f))
                .padding(horizontal = 5.dp, vertical = 2.dp)
        ) {
            Text(
                text = "GIF",
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        }
    }
}

@Composable
fun SharedAnimeMiniCard(
    card: SharedAnimeCard,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AniLabCard)
            .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(8.dp)
            .testTag("shared_anime_card_${card.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(42.dp)
                .height(58.dp)
                .clip(RoundedCornerShape(8.dp))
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
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = card.title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                ),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(3.dp))
            val meta = listOfNotNull(
                card.type.takeIf { it.isNotBlank() },
                card.episodeTag?.takeIf { it.isNotBlank() }
            ).joinToString(" • ")
            Text(
                text = if (meta.isNotBlank()) "Watching • $meta" else "Tap to view anime",
                fontSize = 11.sp,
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
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        AnimatedVisibility(visible = !statusError.isNullOrBlank()) {
            Text(
                text = statusError.orEmpty(),
                fontSize = 11.sp,
                color = AniLabRed,
                modifier = Modifier.padding(bottom = 6.dp, start = 4.dp)
            )
        }

        AnimatedVisibility(visible = !replyingToAuthor.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AniLabCard.copy(alpha = 0.8f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Replying to @$replyingToAuthor" +
                        (replyingToPreview?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""),
                    fontSize = 11.sp,
                    color = AniLabTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onCancelReply,
                    modifier = Modifier.testTag("comment_reply_cancel")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Cancel reply",
                        tint = AniLabTextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        AnimatedVisibility(visible = !selectedGifUrl.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .padding(bottom = 8.dp)
                    .height(86.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AniLabCard)
            ) {
                AsyncImage(
                    model = selectedGifUrl,
                    contentDescription = "Selected GIF",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(120.dp)
                        .height(86.dp)
                )
                IconButton(
                    onClick = onClearGif,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .testTag("comment_selected_gif_remove")
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.72f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Remove selected GIF",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }

        if (isLiveMode) {
            Row(
                modifier = Modifier
                    .padding(bottom = 8.dp)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(100.dp))
                    .background(if (attachAnimeEnabled) AniLabRed.copy(alpha = 0.16f) else AniLabCard)
                    .border(
                        width = 1.dp,
                        color = if (attachAnimeEnabled) AniLabRed.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(100.dp)
                    )
                    .clickable(onClick = onToggleAttachAnime)
                    .padding(horizontal = 12.dp, vertical = 7.dp)
                    .testTag("live_attach_anime_toggle"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (attachAnimeEnabled) AniLabRed else Color.Transparent)
                        .border(1.5.dp, if (attachAnimeEnabled) AniLabRed else AniLabTextSecondary, RoundedCornerShape(4.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (attachAnimeEnabled) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Show anime card: ${currentAnimeCard.title}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (attachAnimeEnabled) Color.White else AniLabTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(AniLabCard)
                .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
                if (draft.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = AniLabTextMuted
                    )
                }
                BasicTextField(
                    value = draft,
                    onValueChange = { if (it.length <= 500) onDraftChange(it) },
                    cursorBrush = SolidColor(AniLabRed),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_comment_input")
                )
            }
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenGifPicker)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .testTag("comment_gif_picker_button"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "GIF",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (selectedGifUrl != null) AniLabRed else AniLabTextSecondary
                )
            }
            IconButton(
                onClick = onSend,
                modifier = Modifier.testTag("detail_comment_send")
            ) {
                Icon(
                    imageVector = AniLabIcons.Send,
                    contentDescription = "Post message",
                    tint = if (draft.isNotBlank() || !selectedGifUrl.isNullOrBlank()) AniLabRed else AniLabTextMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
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
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(AniLabAvatarBg),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = message.avatarInitials,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp),
                color = AniLabRed
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = message.author,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = message.timeAgo,
                    style = MaterialTheme.typography.bodySmall,
                    color = AniLabTextSecondary
                )
                Spacer(modifier = Modifier.weight(1f))
                if (isOwn) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("live_msg_delete_${message.id}")
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_delete),
                            contentDescription = "Delete message",
                            modifier = Modifier.size(16.dp),
                            colorFilter = ColorFilter.tint(AniLabTextSecondary)
                        )
                    }
                }
            }

            if (!message.replyToAuthor.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .padding(top = 2.dp, bottom = 4.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "↩ @${message.replyToAuthor}" +
                            (message.replyToPreview?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""),
                        fontSize = 11.sp,
                        color = AniLabTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (message.content.isNotBlank()) {
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = AniLabTextBody
                )
                Spacer(modifier = Modifier.height(6.dp))
            }

            if (!message.gifUrl.isNullOrBlank()) {
                CommentGifPreview(gifUrl = message.gifUrl)
                Spacer(modifier = Modifier.height(6.dp))
            }

            message.attachedAnime?.let { card ->
                SharedAnimeMiniCard(
                    card = card,
                    onClick = { onAnimeCardClick(card.id) }
                )
                Spacer(modifier = Modifier.height(4.dp))
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onToggleLike)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("live_msg_like_${message.id}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(
                            id = if (isLiked) R.drawable.ic_liked else R.drawable.ic_unlike
                        ),
                        contentDescription = if (isLiked) "Unlike message" else "Like message",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "${message.likes}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isLiked) AniLabRed else AniLabTextSecondary
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onReply)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("live_msg_reply_${message.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Reply",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = AniLabTextSecondary
                    )
                }
            }
        }
    }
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
    var repliesExpanded by remember(comment.id) { mutableStateOf(comment.replies.size <= 2) }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(AniLabAvatarBg),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = comment.avatarInitials,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = AniLabRed
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = comment.author,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isTopPinned) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(AniLabRed.copy(alpha = 0.22f))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text("TOP", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = AniLabRed)
                        }
                    }
                    Text(
                        text = comment.timeAgo,
                        style = MaterialTheme.typography.bodySmall,
                        color = AniLabTextSecondary
                    )
                    comment.episodeTag?.let { tag ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(AniLabButtonGray)
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                        ) {
                            Text(tag, fontSize = 10.sp, color = Color.White)
                        }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    if (isOwn) {
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("detail_comment_delete_${comment.id}")
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_delete),
                                contentDescription = "Delete your comment",
                                modifier = Modifier.size(16.dp),
                                colorFilter = ColorFilter.tint(AniLabTextSecondary)
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onReport)
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                                .testTag("detail_comment_report_${comment.id}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Report", fontSize = 10.sp, color = AniLabTextMuted)
                        }
                    }
                }

                if (comment.content.isNotBlank()) {
                    Text(
                        text = comment.content,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                        color = AniLabTextBody
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }

                if (!comment.gifUrl.isNullOrBlank()) {
                    CommentGifPreview(gifUrl = comment.gifUrl)
                    Spacer(modifier = Modifier.height(6.dp))
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onToggleLike)
                            .padding(horizontal = 6.dp, vertical = 4.dp)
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
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isLiked) AniLabRed else AniLabTextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onReply(comment.id, comment.author) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("detail_comment_reply_${comment.id}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Reply",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = AniLabTextSecondary
                        )
                    }
                }

                if (comment.replies.isNotEmpty()) {
                    if (!repliesExpanded) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { repliesExpanded = true }
                                .padding(vertical = 4.dp)
                        ) {
                            Text(
                                text = "View ${comment.replies.size} ${if (comment.replies.size == 1) "reply" else "replies"}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AniLabRed
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp, start = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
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
        }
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Color.White.copy(alpha = 0.05f), RoundedCornerShape(10.dp))
            .background(AniLabCard.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(AniLabAvatarBg),
            contentAlignment = Alignment.Center
        ) {
            Text(reply.avatarInitials, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = AniLabRed)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = reply.author,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(reply.timeAgo, fontSize = 10.sp, color = AniLabTextSecondary)
                Spacer(modifier = Modifier.weight(1f))
                if (isOwn) {
                    IconButton(onClick = onDelete) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_delete),
                            contentDescription = "Delete reply",
                            modifier = Modifier.size(14.dp),
                            colorFilter = ColorFilter.tint(AniLabTextSecondary)
                        )
                    }
                }
            }
            if (!reply.replyToAuthor.isNullOrBlank()) {
                Text(
                    text = "@${reply.replyToAuthor}",
                    fontSize = 11.sp,
                    color = AniLabRed,
                    fontWeight = FontWeight.Medium
                )
            }
            if (reply.content.isNotBlank()) {
                Text(reply.content, fontSize = 12.sp, color = AniLabTextBody)
            }
            if (!reply.gifUrl.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                CommentGifPreview(gifUrl = reply.gifUrl)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onToggleLike)
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(id = if (isLiked) R.drawable.ic_liked else R.drawable.ic_unlike),
                        contentDescription = if (isLiked) "Unlike reply" else "Like reply",
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("${reply.likes}", fontSize = 11.sp, color = if (isLiked) AniLabRed else AniLabTextSecondary)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onReply)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Reply", fontSize = 11.sp, color = AniLabTextSecondary)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SfwGifPickerSheet(
    gifs: List<GifItem>,
    isLoading: Boolean,
    selectedCategory: String,
    keywordSearchEnabled: Boolean,
    blockedNsfw: Boolean,
    onSelectCategory: (String) -> Unit,
    onSearch: (String) -> Unit,
    onPickGif: (String) -> Unit,
    onDismiss: () -> Unit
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
                .heightIn(max = 520.dp)
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Anime Reaction GIFs",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(Color(0xFF16A34A).copy(alpha = 0.2f))
                        .border(1.dp, Color(0xFF22C55E).copy(alpha = 0.5f), RoundedCornerShape(100.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "SFW ONLY",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF4ADE80)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AniLabCard)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "Search GIFs",
                    tint = AniLabTextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = if (keywordSearchEnabled) {
                                "Search SFW GIFs..."
                            } else {
                                "Filter reactions (add KLIPY key in Worker for full search)"
                            },
                            fontSize = 12.sp,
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
                        cursorBrush = SolidColor(AniLabRed),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White, fontSize = 13.sp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("gif_picker_search")
                    )
                }
            }

            if (blockedNsfw) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "NSFW GIFs are blocked. Please choose a safe anime reaction.",
                    fontSize = 12.sp,
                    color = AniLabRed
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SafeGifFilter.SAFE_CATEGORIES.forEach { (key, label) ->
                    val selected = selectedCategory == key
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(100.dp))
                            .background(if (selected) AniLabRed else AniLabCard)
                            .clickable {
                                searchQuery = ""
                                onSelectCategory(key)
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                            .testTag("gif_cat_$key"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) Color.White else AniLabTextSecondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (isLoading) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(220.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = AniLabRed, modifier = Modifier.size(30.dp))
                }
            } else if (gifs.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(180.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No GIFs found right now. Try another reaction.",
                        fontSize = 13.sp,
                        color = AniLabTextMuted
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 320.dp)
                ) {
                    items(gifs, key = { it.url }) { gif ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1.1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(AniLabCard)
                                .clickable { onPickGif(gif.url) }
                                .testTag("gif_item_${gif.url.hashCode()}")
                        ) {
                            AsyncImage(
                                model = gif.url,
                                contentDescription = gif.label.ifBlank { "Anime GIF" },
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }
    }
}
