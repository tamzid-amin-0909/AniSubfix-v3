package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.BuildConfig
import com.example.R
import com.example.data.remote.AniLabLinks
import com.example.data.remote.AnnouncementButtonConfig
import com.example.data.remote.AnnouncementPayload
import com.example.data.remote.RemoteGateResult
import com.example.ui.theme.AniLabBorder
import com.example.ui.theme.AniLabButtonGray
import com.example.ui.theme.AniLabCard
import com.example.ui.theme.AniLabDialog
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabRedOpacity
import com.example.ui.theme.AniLabSurface
import com.example.ui.theme.AniLabTextPrimary
import com.example.ui.theme.AniLabTextSecondary
import com.example.util.LocalIsTv
import com.example.util.tvFocusGlow

fun openExternalUrl(context: Context, url: String) {
    val target = url.trim().ifBlank { AniLabLinks.WEBSITE_URL }
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

/**
 * Full-screen/sheet "Anilab couldn't load." error UI matching the dark + rounded-top sheet design,
 * clickable website URL (https://anilabpro.pages.dev/), Try again button, Anilab Telegram
 * button (https://t.me/AnilabPro), and Go to Downloads button directly below it.
 */
@Composable
fun AnilabCouldntLoadScreen(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onGoToDownloads: (() -> Unit)? = null,
    onResetServerMode: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val downloadsHandler = onGoToDownloads ?: LocalNavigateToDownloads.current

    val subtitleAnnotated = buildAnnotatedString {
        append("We're quite sorry about this! Please do check on website ")
        pushStringAnnotation(tag = "URL", annotation = AniLabLinks.WEBSITE_URL)
        withStyle(
            SpanStyle(
                color = AniLabRed,
                textDecoration = TextDecoration.Underline,
                fontWeight = FontWeight.Medium
            )
        ) {
            append(AniLabLinks.WEBSITE_URL)
        }
        pop()
        append(" - the problem may be on our end.")
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0E1015), AniLabSurface)
                )
            )
            .testTag("anilab_couldnt_load_screen")
    ) {
        // Subtle faint emblem behind the sheet matching screenshot composition
        Image(
            painter = painterResource(id = R.drawable.ic_app),
            contentDescription = null,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 150.dp)
                .size(130.dp)
                .alpha(0.18f)
        )

        val isTv = LocalIsTv.current
        Surface(
            color = AniLabDialog,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .then(if (isTv) Modifier.widthIn(max = 520.dp) else Modifier)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 30.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_app),
                    contentDescription = "AniLab logo",
                    modifier = Modifier.size(56.dp)
                )

                Spacer(modifier = Modifier.height(24.dp))

                Text(
                    text = "Anilab couldn't load.",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = Color.White,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(20.dp))

                ClickableText(
                    text = subtitleAnnotated,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                        color = Color(0xFFE4E6EB),
                        textAlign = TextAlign.Start
                    ),
                    onClick = { offset ->
                        subtitleAnnotated
                            .getStringAnnotations(tag = "URL", start = offset, end = offset)
                            .firstOrNull()
                            ?.let { openExternalUrl(context, it.item) }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(28.dp))

                val pillShape = RoundedCornerShape(100.dp)
                Button(
                    onClick = onRetry,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AniLabButtonGray,
                        contentColor = Color.White
                    ),
                    shape = pillShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .tvFocusGlow(shape = pillShape, glowColor = AniLabRed, focusedScale = 1.03f, borderWidth = 2.dp)
                        .testTag("retry_button")
                ) {
                    Text(
                        text = "Try again",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = { openExternalUrl(context, AniLabLinks.TELEGRAM_URL) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AniLabButtonGray,
                        contentColor = Color.White
                    ),
                    shape = pillShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .tvFocusGlow(shape = pillShape, glowColor = AniLabRed, focusedScale = 1.03f, borderWidth = 2.dp)
                        .testTag("error_telegram_button")
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_telegram),
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                        colorFilter = ColorFilter.tint(Color(0xFF29B6F6))
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Anilab Telegram",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (downloadsHandler != null) {
                    Spacer(modifier = Modifier.height(14.dp))
                    OutlinedButton(
                        onClick = downloadsHandler,
                        shape = pillShape,
                        border = BorderStroke(1.2.dp, AniLabBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = AniLabCard.copy(alpha = 0.7f),
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .tvFocusGlow(shape = pillShape, glowColor = AniLabRed, focusedScale = 1.03f, borderWidth = 2.dp)
                            .testTag("error_go_to_downloads_button")
                    ) {
                        Icon(
                            imageVector = AniLabIcons.DownloadDone,
                            contentDescription = null,
                            tint = AniLabRed,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Go to Downloads",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }

                if (onResetServerMode != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onResetServerMode,
                        shape = pillShape,
                        border = BorderStroke(1.dp, AniLabBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .tvFocusGlow(shape = pillShape, glowColor = AniLabRed, focusedScale = 1.03f, borderWidth = 2.dp)
                            .testTag("reset_server_button")
                    ) {
                        Text("Restore Normal Server", color = AniLabTextSecondary, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

/**
 * AniLab-themed Force / Optional App Updater screen & dialog driven by updater.json.
 */
@Composable
fun AnilabUpdatePrompt(
    gate: RemoteGateResult.Allowed,
    onGoToDownloads: () -> Unit,
    onDismissOptional: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isForced = gate.forceUpdate

    BackHandler(enabled = isForced) {
        // Non-dismissible when forceUpdate is enabled
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp)
            .testTag("anilab_update_screen"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = AniLabDialog,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, AniLabBorder),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_app),
                    contentDescription = "AniLab logo",
                    modifier = Modifier.size(58.dp)
                )

                Spacer(modifier = Modifier.height(14.dp))

                BadgePill(
                    text = if (isForced) "UPDATE REQUIRED" else "UPDATE AVAILABLE",
                    backgroundColor = AniLabRedOpacity,
                    contentColor = AniLabRed,
                    borderColor = AniLabRed.copy(alpha = 0.5f)
                )

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Anilab v${gate.latestVersion} is out",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = Color.White,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "Current version: v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = AniLabTextSecondary,
                    textAlign = TextAlign.Center
                )

                if (gate.releaseNotes.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Surface(
                        color = AniLabCard,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "What's New",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            gate.releaseNotes.forEach { note ->
                                Row(verticalAlignment = Alignment.Top) {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 6.dp)
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(AniLabRed)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = note,
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                        color = Color(0xFFDDE0E7)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))

                val pillShape = RoundedCornerShape(100.dp)
                Button(
                    onClick = { openExternalUrl(context, gate.downloadUrl) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AniLabRed,
                        contentColor = Color.White
                    ),
                    shape = pillShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .tvFocusGlow(shape = pillShape, glowColor = AniLabRed, focusedScale = 1.03f, borderWidth = 2.dp)
                        .testTag("update_now_button")
                ) {
                    Text(
                        text = "Update Now",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = { openExternalUrl(context, AniLabLinks.TELEGRAM_URL) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AniLabButtonGray,
                        contentColor = Color.White
                    ),
                    shape = pillShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .tvFocusGlow(shape = pillShape, glowColor = AniLabRed, focusedScale = 1.03f, borderWidth = 2.dp)
                        .testTag("update_telegram_button")
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_telegram),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        colorFilter = ColorFilter.tint(Color(0xFF29B6F6))
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Anilab Telegram",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedButton(
                    onClick = onGoToDownloads,
                    shape = pillShape,
                    border = BorderStroke(1.2.dp, AniLabBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = AniLabCard.copy(alpha = 0.7f),
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .tvFocusGlow(shape = pillShape, glowColor = AniLabRed, focusedScale = 1.03f, borderWidth = 2.dp)
                        .testTag("update_go_to_downloads_button")
                ) {
                    Icon(
                        imageVector = AniLabIcons.DownloadDone,
                        contentDescription = null,
                        tint = AniLabRed,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Go to Downloads",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }

                if (!isForced) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Later",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = AniLabTextSecondary,
                        modifier = Modifier
                            .tvFocusGlow(shape = pillShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                            .clip(pillShape)
                            .clickable(onClick = onDismissOptional)
                            .padding(horizontal = 24.dp, vertical = 8.dp)
                            .testTag("update_later_button")
                    )
                }
            }
        }
    }
}

/**
 * Daily Announcement modal shown after entering Home screen, structured like the reference layout
 * (close X top-right, bold title, optional banner image, scrollable body, full-width primary/secondary buttons)
 * styled strictly in AniLab's dark + AniLabRed palette.
 */
@Composable
fun AnilabAnnouncementDialog(
    announcement: AnnouncementPayload,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val resolvedButtons = announcement.buttons.orEmpty().ifEmpty {
        listOf(AnnouncementButtonConfig(text = "Got it", action = "close", style = "secondary"))
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .widthIn(max = 420.dp)
                .testTag("anilab_announcement_dialog"),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                color = AniLabDialog,
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, AniLabBorder),
                shadowElevation = 16.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 22.dp, end = 22.dp, top = 20.dp, bottom = 22.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = announcement.title?.ifBlank { null } ?: "Announcement",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = 20.sp,
                                lineHeight = 26.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = AniLabTextPrimary,
                            modifier = Modifier
                                .weight(1f)
                                .padding(top = 4.dp, end = 8.dp)
                        )
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(34.dp)
                                .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                                .testTag("announcement_close_button")
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_clear),
                                contentDescription = "Close announcement",
                                modifier = Modifier.size(16.dp),
                                colorFilter = ColorFilter.tint(AniLabTextSecondary)
                            )
                        }
                    }

                    val imageUrl = announcement.imageUrl?.trim().orEmpty()
                    if (imageUrl.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(14.dp))
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(imageUrl)
                                .crossfade(false)
                                .build(),
                            contentDescription = announcement.title ?: "Announcement banner",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(155.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(AniLabCard)
                        )
                    }

                    val description = announcement.description?.trim().orEmpty()
                    if (description.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(16.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            Text(
                                text = description,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 15.sp,
                                    lineHeight = 22.sp
                                ),
                                color = Color(0xFFE5E7EC)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(22.dp))

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        resolvedButtons.forEachIndexed { idx, btn ->
                            val label = btn.text?.ifBlank { null } ?: "Got it"
                            val isPrimary = btn.style.equals("primary", ignoreCase = true)
                            val btnShape = RoundedCornerShape(100.dp)
                            Button(
                                onClick = {
                                    if (btn.action.equals("link", ignoreCase = true)) {
                                        val target = btn.url?.trim()?.ifBlank { AniLabLinks.TELEGRAM_URL }
                                            ?: AniLabLinks.TELEGRAM_URL
                                        openExternalUrl(context, target)
                                    }
                                    onDismiss()
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isPrimary) AniLabRed else AniLabButtonGray,
                                    contentColor = Color.White
                                ),
                                shape = btnShape,
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .tvFocusGlow(shape = btnShape, glowColor = AniLabRed, focusedScale = 1.03f, borderWidth = 2.dp)
                                    .testTag("announcement_button_$idx")
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
