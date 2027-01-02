package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import com.example.ui.components.AniLabIcons
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import coil.compose.AsyncImage
import com.example.data.local.ProfileNameValidator
import com.example.data.model.MalCharacterItem
import com.example.data.remote.comments.ProfanityFilter
import com.example.data.remote.comments.SafeGifFilter
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import com.example.util.LocalIsTv
import com.example.util.tvFocusGlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.local.BitmapMode
import com.example.data.local.BottomChromeAnimStyle
import com.example.data.local.CardLayerMode
import com.example.data.local.CatalogSource
import com.example.data.local.MorphStyle
import com.example.data.local.PerformancePreset
import com.example.data.local.PosterQualityPreset
import com.example.data.local.RelatedLayoutMode
import com.example.data.local.ScreenTransitionStyle
import com.example.data.local.UserPreferences
import com.example.data.local.WatchlistEntity
import com.example.data.model.AudioType
import com.example.data.model.ServerMode
import com.example.data.model.VideoQuality
import com.example.data.remote.AniLabLinks
import com.example.ui.components.AsyncDrawableImage
import com.example.ui.components.PosterResolver
import com.example.ui.components.openExternalUrl
import com.example.ui.theme.AniLabBorder
import com.example.ui.theme.AniLabButtonGray
import com.example.ui.theme.AniLabCard
import com.example.ui.theme.AniLabChipInactive
import com.example.ui.theme.AniLabDialog
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabRedOpacity
import com.example.ui.theme.AniLabSurface
import com.example.ui.theme.AniLabTextMuted
import com.example.ui.theme.AniLabTextPrimary
import com.example.ui.theme.AniLabTextSecondary
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.util.AniLabCrashReporter
import com.example.util.AniLabDiagnosticLogger
import com.example.util.AniLabPerfConfig
import com.example.util.DiagnosticScreen
import java.util.Locale

val AniLabAvatarKeys = listOf(
    "poster_solo",
    "poster_frieren",
    "poster_dandadan",
    "poster_jujutsu",
    "poster_onepiece",
    "poster_bleach"
)

@Composable
fun ProfileAvatarCircle(
    avatarIndex: Int,
    sizeDp: Int,
    modifier: Modifier = Modifier,
    avatarUrl: String = ""
) {
    val safeUrl = avatarUrl.takeIf { SafeGifFilter.isSafeMalAvatarUrl(it) }
    if (safeUrl != null) {
        AsyncImage(
            model = safeUrl,
            contentDescription = "Profile avatar",
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(sizeDp.dp)
                .clip(CircleShape)
                .background(AniLabDialog)
        )
    } else {
        val key = AniLabAvatarKeys.getOrElse(avatarIndex.coerceIn(0, AniLabAvatarKeys.lastIndex)) { "poster_solo" }
        AsyncDrawableImage(
            drawableResId = PosterResolver.resolveDrawable(key),
            contentDescription = "Profile avatar",
            modifier = modifier
                .size(sizeDp.dp)
                .clip(CircleShape)
                .background(AniLabDialog),
            targetWidthPx = 200,
            targetHeightPx = 200,
            contentScale = ContentScale.Crop
        )
    }
}

@Composable
private fun SubScreenTopBar(
    title: String,
    onBack: () -> Unit,
    backTestTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 12.dp, end = 20.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val isTv = LocalIsTv.current
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .size(44.dp)
                .minimumInteractiveComponentSize()
                .focusProperties { canFocus = !isTv }
                .testTag(backTestTag)
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_back),
                contentDescription = "Back",
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall.copy(
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            ),
            color = Color.White
        )
    }
}

/**
 * Matches AniLab fragment_edit_profile.xml + groupSelectAvatar
 */
@Composable
fun EditProfileSubScreen(
    prefs: UserPreferences,
    onBack: () -> Unit,
    onSaveProfile: (displayName: String, avatarIndex: Int) -> Unit,
    onDefaultAudioChange: (AudioType) -> Unit,
    onDefaultQualityChange: (VideoQuality) -> Unit,
    onAutoPlayChange: (Boolean) -> Unit,
    onSkipIntroChange: (Boolean) -> Unit,
    defaultAvatars: List<MalCharacterItem> = emptyList(),
    isLoadingAvatars: Boolean = false,
    onLoadDefaultAvatars: () -> Unit = {},
    onSelectCharacterAvatar: (MalCharacterItem) -> Unit = {}
) {
    var displayName by remember(prefs.displayName) {
        mutableStateOf(ProfileNameValidator.sanitizeInput(prefs.displayName).ifBlank { "Demo" })
    }
    var nameError by remember { mutableStateOf<String?>(null) }
    var selectedAvatar by remember(prefs.avatarIndex) { mutableIntStateOf(prefs.avatarIndex) }
    var selectedAvatarUrl by remember(prefs.commentAvatarUrl) { mutableStateOf(prefs.commentAvatarUrl) }
    var selectingAvatar by remember { mutableStateOf(false) }

    BackHandler {
        if (selectingAvatar) selectingAvatar = false else onBack()
    }

    if (selectingAvatar) {
        LaunchedEffect(Unit) { onLoadDefaultAvatars() }
        val shimmerTransition = rememberInfiniteTransition(label = "profile_avatar_shimmer")
        val shimmerAlpha by shimmerTransition.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.78f,
            animationSpec = infiniteRepeatable(
                animation = tween(750),
                repeatMode = RepeatMode.Reverse
            ),
            label = "profile_avatar_shimmer_alpha"
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AniLabSurface)
                .navigationBarsPadding()
        ) {
            SubScreenTopBar(
                title = "Select avatar",
                onBack = { selectingAvatar = false },
                backTestTag = "select_avatar_back"
            )
            Text(
                text = "Demon Slayer • One Piece • Jujutsu Kaisen • Naruto",
                fontSize = 11.sp,
                color = AniLabTextSecondary,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
            )
            if (isLoadingAvatars && defaultAvatars.isEmpty()) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(12) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .fillMaxWidth()
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.14f * shimmerAlpha))
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.75f)
                                    .height(9.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color.White.copy(alpha = 0.12f * shimmerAlpha))
                            )
                        }
                    }
                }
            } else if (defaultAvatars.isNotEmpty()) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(defaultAvatars.size) { index ->
                        val character = defaultAvatars[index]
                        val isSelected = selectedAvatarUrl == character.imageUrl
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .tvFocusGlow(shape = RoundedCornerShape(12.dp), focusedScale = 1.05f, borderWidth = 2.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    selectedAvatarUrl = character.imageUrl
                                    onSelectCharacterAvatar(character)
                                    selectingAvatar = false
                                }
                                .padding(4.dp)
                                .testTag("profile_default_avatar_${character.id}")
                        ) {
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .fillMaxWidth()
                                    .clip(CircleShape)
                                    .then(
                                        if (isSelected) Modifier.border(3.dp, AniLabRed, CircleShape)
                                        else Modifier.border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                                    )
                            ) {
                                AsyncImage(
                                    model = character.imageUrl,
                                    contentDescription = character.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Spacer(modifier = Modifier.height(5.dp))
                            Text(
                                text = character.name,
                                fontSize = 11.sp,
                                color = if (isSelected) Color.White else AniLabTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(AniLabAvatarKeys.size) { index ->
                        val isSelected = selectedAvatarUrl.isBlank() && selectedAvatar == index
                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .tvFocusGlow(shape = CircleShape, focusedScale = 1.06f, borderWidth = 2.5.dp)
                                .clip(CircleShape)
                                .then(
                                    if (isSelected) Modifier.border(3.dp, AniLabRed, CircleShape)
                                    else Modifier
                                )
                                .clickable {
                                    selectedAvatar = index
                                    selectingAvatar = false
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            ProfileAvatarCircle(
                                avatarIndex = index,
                                sizeDp = 100,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .navigationBarsPadding()
            .testTag("edit_profile_screen")
    ) {
        SubScreenTopBar(
            title = "Edit profile",
            onBack = onBack,
            backTestTag = "edit_profile_back"
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(20.dp))

            // 140dp Circular Avatar + 36dp ic_edit_square badge (fragment_edit_profile.xml)
            Box(
                modifier = Modifier
                    .size(140.dp)
                    .tvFocusGlow(shape = CircleShape, focusedScale = 1.05f, borderWidth = 2.5.dp)
                    .clip(CircleShape)
                    .clickable { selectingAvatar = true }
                    .testTag("edit_avatar_button")
            ) {
                ProfileAvatarCircle(
                    avatarIndex = selectedAvatar,
                    sizeDp = 140,
                    avatarUrl = selectedAvatarUrl,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AniLabSurface)
                        .padding(2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_edit_square),
                        contentDescription = "Change avatar",
                        modifier = Modifier.size(30.dp),
                        colorFilter = ColorFilter.tint(AniLabRed)
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            // #editDisplayName (60dp rounded input — max 13 chars, A-Z a-z 0-9 -)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .tvFocusGlow(shape = RoundedCornerShape(14.dp), focusedScale = 1.01f, borderWidth = 2.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(AniLabCard)
                    .then(
                        if (nameError != null) Modifier.border(1.dp, AniLabRed, RoundedCornerShape(14.dp))
                        else Modifier
                    )
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (displayName.isEmpty()) {
                    Text("Display name", fontSize = 14.sp, color = AniLabTextMuted)
                }
                BasicTextField(
                    value = displayName,
                    onValueChange = { raw ->
                        val sanitized = ProfileNameValidator.sanitizeInput(raw)
                        displayName = sanitized
                        nameError = if (sanitized.isNotBlank()) {
                            ProfileNameValidator.validationError(sanitized)
                        } else {
                            null
                        }
                    },
                    singleLine = true,
                    cursorBrush = SolidColor(AniLabRed),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = Color.White,
                        fontSize = 14.sp
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_display_name_input")
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = nameError ?: "Letters (A-Z, a-z), numbers & dash (-) only",
                    fontSize = 11.sp,
                    color = if (nameError != null) AniLabRed else AniLabTextMuted
                )
                Text(
                    text = "${displayName.length}/${ProfileNameValidator.MAX_LENGTH}",
                    fontSize = 11.sp,
                    color = AniLabTextMuted
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // #textEmail (60dp muted field + ic_email_outline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(AniLabCard)
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = prefs.email,
                    fontSize = 14.sp,
                    color = AniLabTextMuted
                )
                Image(
                    painter = painterResource(id = R.drawable.ic_email_outline),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    colorFilter = ColorFilter.tint(AniLabTextMuted)
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Playback defaults cleanly nested inside Edit Profile
            Surface(
                color = AniLabCard,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Playback Preferences",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                    Text(
                        text = "Preferred Audio",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AniLabTextSecondary
                    )
                    val isTv = LocalIsTv.current
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AudioType.entries.forEach { audio ->
                            val selected = prefs.defaultAudioType == audio
                            Box(
                                modifier = Modifier
                                    .height(34.dp)
                                    .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.06f, borderWidth = 2.dp)
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(if (selected) AniLabRed else AniLabChipInactive)
                                    .clickable { onDefaultAudioChange(audio) }
                                    .padding(horizontal = 18.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(audio.label, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            }
                        }
                    }
                    LazyRow(
                        contentPadding = PaddingValues(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(VideoQuality.entries) { quality ->
                            val selected = prefs.defaultQuality == quality
                            Box(
                                modifier = Modifier
                                    .height(32.dp)
                                    .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.06f, borderWidth = 2.dp)
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(if (selected) AniLabRed else AniLabChipInactive)
                                    .clickable { onDefaultQualityChange(quality) }
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(quality.label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onAutoPlayChange(!prefs.autoPlayNext) }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Auto-Play Next Episode", color = Color.White, fontSize = 14.sp)
                        Switch(
                            checked = prefs.autoPlayNext,
                            onCheckedChange = onAutoPlayChange,
                            colors = SwitchDefaults.colors(checkedTrackColor = AniLabRed),
                            modifier = Modifier.focusProperties { canFocus = !isTv }
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSkipIntroChange(!prefs.skipIntroEnabled) }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Skip Intro Button", color = Color.White, fontSize = 14.sp)
                        Switch(
                            checked = prefs.skipIntroEnabled,
                            onCheckedChange = onSkipIntroChange,
                            colors = SwitchDefaults.colors(checkedTrackColor = AniLabRed),
                            modifier = Modifier.focusProperties { canFocus = !isTv }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }

        // #buttonUpdate 58dp RedButton
        Button(
            onClick = {
                val cleaned = ProfileNameValidator.sanitizeInput(displayName)
                val error = ProfileNameValidator.validationError(cleaned)
                if (error != null) {
                    nameError = error
                } else {
                    onSaveProfile(cleaned, selectedAvatar)
                    onBack()
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = AniLabRed, contentColor = Color.White),
            shape = RoundedCornerShape(100.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 20.dp)
                .height(58.dp)
                .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.02f, borderWidth = 2.5.dp)
                .testTag("edit_profile_update_button")
        ) {
            Text("Update", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * Matches AniLab fragment_security.xml + fragment_change_password.xml
 */
@Composable
fun SecuritySubScreen(
    rememberMe: Boolean,
    onRememberMeChange: (Boolean) -> Unit,
    onClearWatchHistory: () -> Unit,
    onClearSearchHistory: () -> Unit,
    onBack: () -> Unit
) {
    var showChangePassword by remember { mutableStateOf(false) }
    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    BackHandler {
        if (showChangePassword) showChangePassword = false else onBack()
    }

    if (showChangePassword) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AniLabSurface)
                .navigationBarsPadding()
                .testTag("change_password_screen")
        ) {
            SubScreenTopBar(
                title = "Change password",
                onBack = { showChangePassword = false },
                backTestTag = "change_password_back"
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Spacer(modifier = Modifier.height(8.dp))
                AniLabInputField(
                    value = currentPassword,
                    onValueChange = { currentPassword = it },
                    hint = "Current password",
                    isPassword = true
                )
                AniLabInputField(
                    value = newPassword,
                    onValueChange = { newPassword = it },
                    hint = "New password",
                    isPassword = true
                )
                AniLabInputField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it },
                    hint = "Retype new password",
                    isPassword = true
                )
                if (statusMessage != null) {
                    Text(
                        text = statusMessage.orEmpty(),
                        color = AniLabRed,
                        fontSize = 13.sp
                    )
                }
            }
            Button(
                onClick = {
                    when {
                        currentPassword.isBlank() || newPassword.length < 6 ->
                            statusMessage = "Enter current password and at least 6 characters for new password."
                        newPassword != confirmPassword ->
                            statusMessage = "New passwords do not match."
                        else -> {
                            statusMessage = "Password updated on local account."
                            showChangePassword = false
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = AniLabRed, contentColor = Color.White),
                shape = RoundedCornerShape(100.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 20.dp)
                    .height(58.dp)
                    .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.02f, borderWidth = 2.5.dp)
            ) {
                Text("Update", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
        return
    }

    val isTv = LocalIsTv.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .navigationBarsPadding()
            .testTag("security_screen")
    ) {
        SubScreenTopBar(
            title = "Security",
            onBack = onBack,
            backTestTag = "security_back"
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp)
        ) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Security",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White
            )
            Spacer(modifier = Modifier.height(18.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .tvFocusGlow(shape = RoundedCornerShape(12.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onRememberMeChange(!rememberMe) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Remember me",
                    fontSize = 18.sp,
                    color = Color.White
                )
                Switch(
                    checked = rememberMe,
                    onCheckedChange = onRememberMeChange,
                    colors = SwitchDefaults.colors(checkedTrackColor = AniLabRed),
                    modifier = Modifier.focusProperties { canFocus = !isTv }
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = {
                    statusMessage = null
                    showChangePassword = true
                },
                colors = ButtonDefaults.buttonColors(containerColor = AniLabButtonGray, contentColor = Color.White),
                shape = RoundedCornerShape(100.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.02f, borderWidth = 2.5.dp)
                    .testTag("change_password_button")
            ) {
                Text("Change password", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }

            Spacer(modifier = Modifier.height(28.dp))
            Text(
                text = "Local Storage",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        onClearWatchHistory()
                        statusMessage = "Watch history cleared."
                    },
                    shape = RoundedCornerShape(100.dp),
                    border = BorderStroke(1.dp, AniLabRed),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.03f, borderWidth = 2.dp)
                        .testTag("clear_watch_history_button")
                ) {
                    Text("Clear Watch History", fontSize = 12.sp, color = AniLabRed, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = {
                        onClearSearchHistory()
                        statusMessage = "Search history cleared."
                    },
                    shape = RoundedCornerShape(100.dp),
                    border = BorderStroke(1.dp, AniLabButtonGray),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.03f, borderWidth = 2.dp)
                        .testTag("clear_search_history_button")
                ) {
                    Text("Clear Search", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
            if (statusMessage != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(statusMessage.orEmpty(), color = AniLabRed, fontSize = 13.sp)
            }
        }
    }
}

/**
 * Matches AniLab fragment_help_center.xml + Performance & Smoothness Diagnostics
 */
@Composable
fun HelpCenterSubScreen(
    serverMode: ServerMode,
    useTestApi: Boolean,
    onServerModeChange: (ServerMode) -> Unit,
    onUseTestApiChange: (Boolean) -> Unit,
    onNotificationsClick: () -> Unit,
    onBack: () -> Unit,
    prefs: UserPreferences = UserPreferences(),
    onReduceAnimationsChange: (Boolean) -> Unit = {},
    onLoggingEnabledChange: (Boolean) -> Unit = {},
    onApplyPerformancePreset: (PerformancePreset) -> Unit = {},
    onBitmapModeChange: (BitmapMode) -> Unit = {},
    onPosterQualityPresetChange: (PosterQualityPreset) -> Unit = {},
    onCardLayerModeChange: (CardLayerMode) -> Unit = {},
    onScreenTransitionStyleChange: (ScreenTransitionStyle) -> Unit = {},
    onMorphStyleChange: (MorphStyle) -> Unit = {},
    onBottomChromeAnimStyleChange: (BottomChromeAnimStyle) -> Unit = {},
    onHeroAutoSlideChange: (Boolean) -> Unit = {},
    onPaceImagesDuringScrollChange: (Boolean) -> Unit = {},
    onImageCrossfadeChange: (Boolean) -> Unit = {},
    onImageDecodeConcurrencyChange: (Int) -> Unit = {}
) {
    val context = LocalContext.current
    var logViewerInitialFile by remember { mutableStateOf<String?>(null) }
    var crashRefreshNonce by remember { mutableIntStateOf(0) }
    val hasUnreadCrash by AniLabCrashReporter.hasUnreadCrash.collectAsStateWithLifecycle()
    val hasCrashReport = remember(crashRefreshNonce, hasUnreadCrash) { AniLabCrashReporter.hasCrashReports() }

    BackHandler { onBack() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .navigationBarsPadding()
            .testTag("help_center_screen")
    ) {
        SubScreenTopBar(
            title = "Help center",
            onBack = onBack,
            backTestTag = "help_center_back"
        )

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.testTag("help_center_list")
        ) {
            item(key = "website") {
                HelpCenterActionCard(
                    iconRes = R.drawable.ic_website,
                    label = "Website",
                    onClick = { openExternalUrl(context, AniLabLinks.WEBSITE_URL) }
                )
            }
            item(key = "twitter") {
                HelpCenterActionCard(
                    iconRes = R.drawable.ic_twitter,
                    label = "Twitter",
                    onClick = { openExternalUrl(context, AniLabLinks.TELEGRAM_URL) }
                )
            }
            item(key = "telegram") {
                HelpCenterActionCard(
                    iconRes = R.drawable.ic_telegram,
                    label = "Telegram",
                    onClick = { openExternalUrl(context, AniLabLinks.TELEGRAM_URL) }
                )
            }

            item(key = "notifications") {
                OutlinedButton(
                    onClick = onNotificationsClick,
                    shape = RoundedCornerShape(100.dp),
                    border = BorderStroke(1.dp, AniLabBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_notification),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        colorFilter = ColorFilter.tint(Color.White)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("View Release Notifications", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }

            item(key = "performance_header") {
                Text(
                    text = "Performance & Smoothness",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = AniLabTextSecondary,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            item(key = "reduce_animations") {
                val isTv = LocalIsTv.current
                Surface(
                    color = AniLabCard,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocusGlow(shape = RoundedCornerShape(16.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.dp, AniLabBorder, RoundedCornerShape(16.dp))
                        .clickable { onReduceAnimationsChange(!prefs.reduceAnimations) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Reduce Animations",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (prefs.reduceAnimations) {
                                    "On: Disables screen transitions, shimmers & item animations"
                                } else {
                                    "Off: Smooth standard transitions enabled"
                                },
                                fontSize = 12.sp,
                                color = AniLabTextSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = prefs.reduceAnimations,
                            onCheckedChange = onReduceAnimationsChange,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = AniLabRed
                            ),
                            modifier = Modifier
                                .focusProperties { canFocus = !isTv }
                                .testTag("player_settings_reduce_animations_switch")
                        )
                    }
                }
            }

            item(key = "tuning_lab") {
                Surface(
                    color = AniLabCard,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, AniLabBorder, RoundedCornerShape(16.dp))
                        .testTag("player_settings_tuning_lab")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Animation & Performance Tuning Lab",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = "Tune rendering & animation behavior, then inspect stutter_lag.txt to compare frame times on your device.",
                            fontSize = 12.sp,
                            color = AniLabTextSecondary
                        )

                        Text(
                            text = "Quick Presets",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = AniLabTextSecondary
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PerformancePreset.entries.forEach { preset ->
                                Box(
                                    modifier = Modifier
                                        .height(36.dp)
                                        .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.05f, borderWidth = 2.dp)
                                        .clip(RoundedCornerShape(100.dp))
                                        .background(AniLabChipInactive)
                                        .border(1.dp, AniLabRed.copy(alpha = 0.45f), RoundedCornerShape(100.dp))
                                        .clickable { onApplyPerformancePreset(preset) }
                                        .padding(horizontal = 14.dp)
                                        .testTag("perf_preset_${preset.name}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = preset.label,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = AniLabBorder)

                        TuningChoiceRow(
                            title = "Screen Transitions",
                            options = ScreenTransitionStyle.entries,
                            selected = prefs.screenTransitionStyle,
                            labelOf = { it.label },
                            tagPrefix = "tuning_nav_anim",
                            onSelect = onScreenTransitionStyleChange
                        )

                        TuningChoiceRow(
                            title = "Morphing Effects (20 Styles)",
                            options = MorphStyle.entries,
                            selected = prefs.morphStyle,
                            labelOf = { it.label },
                            tagPrefix = "tuning_morph_style",
                            onSelect = onMorphStyleChange
                        )

                        TuningChoiceRow(
                            title = "Continue • Ep & Bottom Bar Animation",
                            options = BottomChromeAnimStyle.entries,
                            selected = prefs.bottomChromeAnimStyle,
                            labelOf = { it.label },
                            tagPrefix = "tuning_continue_anim",
                            onSelect = onBottomChromeAnimStyleChange
                        )

                        TuningChoiceRow(
                            title = "Poster Decode Format",
                            options = BitmapMode.entries,
                            selected = prefs.bitmapMode,
                            labelOf = { it.label },
                            tagPrefix = "tuning_bitmap_mode",
                            onSelect = onBitmapModeChange
                        )

                        TuningChoiceRow(
                            title = "Poster Resolution",
                            options = PosterQualityPreset.entries,
                            selected = prefs.posterQualityPreset,
                            labelOf = { it.label },
                            tagPrefix = "tuning_poster_res",
                            onSelect = onPosterQualityPresetChange
                        )

                        TuningChoiceRow(
                            title = "Card Compositing Layer",
                            options = CardLayerMode.entries,
                            selected = prefs.cardLayerMode,
                            labelOf = { it.label },
                            tagPrefix = "tuning_card_layer",
                            onSelect = onCardLayerModeChange
                        )

                        TuningChoiceRow(
                            title = "Max Parallel Image Decodes",
                            options = listOf(1, 2, 3),
                            selected = prefs.imageDecodeConcurrency.coerceIn(1, 3),
                            labelOf = { "$it thread${if (it > 1) "s" else ""}" },
                            tagPrefix = "tuning_decode_conc",
                            onSelect = onImageDecodeConcurrencyChange
                        )

                        HorizontalDivider(color = AniLabBorder)

                        TuningSwitchRow(
                            title = "Hero Spotlight Auto-Slide",
                            subtitle = "Automatically cycles Home banner every 5s when idle",
                            checked = prefs.heroAutoSlideEnabled,
                            testTag = "tuning_hero_autoslide_switch",
                            onCheckedChange = onHeroAutoSlideChange
                        )

                        TuningSwitchRow(
                            title = "Pace Images During Fast Scroll",
                            subtitle = "Defers off-cache disk/network decodes briefly while flinging sideways",
                            checked = prefs.paceImagesDuringScroll,
                            testTag = "tuning_pace_images_switch",
                            onCheckedChange = onPaceImagesDuringScrollChange
                        )

                        TuningSwitchRow(
                            title = "Image Crossfade Animation",
                            subtitle = "Smooth 120ms poster fade-in (off = lowest GPU blend cost)",
                            checked = prefs.imageCrossfadeEnabled,
                            testTag = "tuning_crossfade_switch",
                            onCheckedChange = onImageCrossfadeChange
                        )
                    }
                }
            }

            item(key = "diagnostic_logging") {
                Surface(
                    color = AniLabCard,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, AniLabBorder, RoundedCornerShape(16.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val isTv = LocalIsTv.current
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onLoggingEnabledChange(!prefs.loggingEnabled) }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Performance & Screen Logging",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = if (prefs.loggingEnabled) {
                                        "Active: Recording home.txt, search_results.txt, see_all.txt, watching_episode.txt, subtitles.txt & stutter_lag.txt"
                                    } else {
                                        "Off: Enable to detect fast-scroll stutters, image stalls, GC pauses & animation lag (subtitles.txt always records)"
                                    },
                                    fontSize = 12.sp,
                                    color = AniLabTextSecondary
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                checked = prefs.loggingEnabled,
                                onCheckedChange = onLoggingEnabledChange,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = AniLabRed
                                ),
                                modifier = Modifier
                                    .focusProperties { canFocus = !isTv }
                                    .testTag("player_settings_logging_switch")
                            )
                        }

                        Text(
                            text = "Active tuning: ${AniLabPerfConfig.summaryTag()}",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = AniLabTextSecondary
                        )

                        Text(
                            text = "Log folder: ${AniLabDiagnosticLogger.getLogDirectoryPath()}",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = AniLabTextMuted
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { logViewerInitialFile = DiagnosticScreen.STUTTER_LAG.fileName },
                                shape = RoundedCornerShape(100.dp),
                                border = BorderStroke(1.dp, AniLabRed),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.03f, borderWidth = 2.dp)
                                    .testTag("player_settings_view_logs_button")
                            ) {
                                Text("View Logs", fontSize = 12.sp, color = AniLabRed, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { logViewerInitialFile = DiagnosticScreen.SUBTITLES.fileName },
                                shape = RoundedCornerShape(100.dp),
                                border = BorderStroke(1.dp, AniLabButtonGray),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.03f, borderWidth = 2.dp)
                                    .testTag("help_center_subtitle_log_button")
                            ) {
                                Text("Subtitle Log", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = {
                                    val text = AniLabDiagnosticLogger.buildCombinedShareText()
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "AniLab Diagnostic Logs")
                                        putExtra(Intent.EXTRA_TEXT, text)
                                    }
                                    runCatching {
                                        context.startActivity(Intent.createChooser(intent, "Share AniLab Logs"))
                                    }
                                },
                                shape = RoundedCornerShape(100.dp),
                                border = BorderStroke(1.dp, AniLabButtonGray),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.03f, borderWidth = 2.dp)
                                    .testTag("player_settings_share_logs_button")
                            ) {
                                Text("Share Logs", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            item(key = "crash_report_log") {
                Surface(
                    color = AniLabCard,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            width = 1.dp,
                            color = if (hasCrashReport) AniLabRed.copy(alpha = 0.7f) else AniLabBorder,
                            shape = RoundedCornerShape(16.dp)
                        )
                        .testTag("help_center_crash_report_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Crash Report Log",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = if (hasCrashReport) "Crash Saved" else "Monitoring",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (hasCrashReport) AniLabRed else Color(0xFF4CAF50)
                            )
                        }
                        Text(
                            text = if (hasCrashReport) {
                                "Crash stack traces, device model, screen, and active settings were saved to crash_report.txt."
                            } else {
                                "Automatic crash reporter is active. Uncaught crashes & errors auto-save to crash_report.txt."
                            },
                            fontSize = 12.sp,
                            color = AniLabTextSecondary
                        )
                        Text(
                            text = "Crash file: ${AniLabCrashReporter.getCrashFilePath()}",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = AniLabTextMuted
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    AniLabCrashReporter.markCrashRead()
                                    logViewerInitialFile = DiagnosticScreen.CRASH_REPORT.fileName
                                },
                                shape = RoundedCornerShape(100.dp),
                                border = BorderStroke(1.dp, AniLabRed),
                                modifier = Modifier
                                    .weight(1.25f)
                                    .height(40.dp)
                                    .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.03f, borderWidth = 2.dp)
                                    .testTag("help_center_view_crash_log_button")
                            ) {
                                Text("View Crash", fontSize = 12.sp, color = AniLabRed, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = {
                                    val crashText = AniLabCrashReporter.buildShareableCrashText()
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "AniLab Crash Report")
                                        putExtra(Intent.EXTRA_TEXT, crashText)
                                    }
                                    runCatching {
                                        context.startActivity(Intent.createChooser(intent, "Share Crash Report"))
                                    }
                                },
                                shape = RoundedCornerShape(100.dp),
                                border = BorderStroke(1.dp, AniLabButtonGray),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.03f, borderWidth = 2.dp)
                                    .testTag("help_center_share_crash_log_button")
                            ) {
                                Text("Share", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = {
                                    AniLabCrashReporter.clearCrashReports()
                                    crashRefreshNonce++
                                },
                                shape = RoundedCornerShape(100.dp),
                                border = BorderStroke(1.dp, AniLabButtonGray),
                                modifier = Modifier
                                    .weight(0.9f)
                                    .height(40.dp)
                                    .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.03f, borderWidth = 2.dp)
                                    .testTag("help_center_clear_crash_log_button")
                            ) {
                                Text("Clear", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }

    logViewerInitialFile?.let { initialFile ->
        DiagnosticLogViewerDialog(
            initialFile = initialFile,
            onDismiss = {
                logViewerInitialFile = null
                crashRefreshNonce++
            }
        )
    }
}

@Composable
private fun HelpCenterActionCard(
    iconRes: Int,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        color = AniLabCard,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusGlow(shape = RoundedCornerShape(16.dp), focusedScale = 1.02f, borderWidth = 2.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 22.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = painterResource(id = iconRes),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                colorFilter = ColorFilter.tint(AniLabRed)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White
            )
        }
    }
}

/**
 * Matches AniLab fragment_login_with_email.xml & fragment_register.xml
 */
@Composable
fun AuthSubScreen(
    onBack: () -> Unit,
    onSignedIn: (displayName: String, email: String) -> Unit,
    initialRegisterMode: Boolean = false
) {
    var isRegisterMode by remember(initialRegisterMode) { mutableStateOf(initialRegisterMode) }
    var displayName by remember { mutableStateOf("Demo") }
    var email by remember { mutableStateOf("demo@anilab.app") }
    var password by remember { mutableStateOf("anilab123") }
    var retypePassword by remember { mutableStateOf("anilab123") }
    var errorText by remember { mutableStateOf<String?>(null) }

    BackHandler { onBack() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .testTag("auth_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            val isTv = LocalIsTv.current
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(44.dp)
                    .focusProperties { canFocus = !isTv }
                    .testTag("auth_back")
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_back),
                    contentDescription = "Back",
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Image(
            painter = painterResource(id = R.drawable.ic_app),
            contentDescription = "AniLab logo",
            modifier = Modifier.size(96.dp)
        )
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = if (isRegisterMode) "Create Your Account" else "Login to Your Account",
            style = MaterialTheme.typography.headlineMedium.copy(
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold
            ),
            color = Color.White,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(24.dp))

        if (isRegisterMode) {
            AniLabInputField(
                value = displayName,
                onValueChange = { displayName = it },
                hint = "Display name"
            )
            Spacer(modifier = Modifier.height(14.dp))
        }

        AniLabInputField(
            value = email,
            onValueChange = { email = it },
            hint = "Email"
        )
        Spacer(modifier = Modifier.height(14.dp))
        AniLabInputField(
            value = password,
            onValueChange = { password = it },
            hint = "Password",
            isPassword = true
        )
        if (isRegisterMode) {
            Spacer(modifier = Modifier.height(14.dp))
            AniLabInputField(
                value = retypePassword,
                onValueChange = { retypePassword = it },
                hint = "Retype password",
                isPassword = true
            )
        }

        if (errorText != null) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(errorText.orEmpty(), color = AniLabRed, fontSize = 13.sp)
        }

        Spacer(modifier = Modifier.height(22.dp))
        Button(
            onClick = {
                when {
                    email.isBlank() || !email.contains("@") -> errorText = "Please enter a valid email."
                    password.length < 4 -> errorText = "Password must be at least 4 characters."
                    isRegisterMode && password != retypePassword -> errorText = "Passwords do not match."
                    else -> {
                        onSignedIn("Demo", email.trim())
                    }
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = AniLabRed, contentColor = Color.White),
            shape = RoundedCornerShape(100.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.02f, borderWidth = 2.5.dp)
                .testTag("auth_submit_button")
        ) {
            Text(
                text = if (isRegisterMode) "Sign up" else "Sign in",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.height(22.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HorizontalDivider(modifier = Modifier.weight(1f), color = AniLabBorder)
            Text(
                text = "  or continue with  ",
                fontSize = 15.sp,
                color = Color.White
            )
            HorizontalDivider(modifier = Modifier.weight(1f), color = AniLabBorder)
        }
        Spacer(modifier = Modifier.height(20.dp))

        OutlinedButton(
            onClick = { onSignedIn("Demo", "demo@anilab.app") },
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, AniLabBorder),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = AniLabCard,
                contentColor = Color.White
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .tvFocusGlow(shape = RoundedCornerShape(16.dp), focusedScale = 1.02f, borderWidth = 2.5.dp)
                .testTag("auth_google_button")
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_google),
                contentDescription = null,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text("Continue with Google", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }

        Spacer(modifier = Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (isRegisterMode) "Already have an account? " else "Don’t have an account? ",
                fontSize = 14.sp,
                color = Color.White
            )
            Text(
                text = if (isRegisterMode) "Sign in" else "Sign up",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = AniLabRed,
                modifier = Modifier
                    .tvFocusGlow(shape = RoundedCornerShape(8.dp), focusedScale = 1.06f, borderWidth = 2.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        errorText = null
                        isRegisterMode = !isRegisterMode
                    }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        Spacer(modifier = Modifier.height(28.dp))
    }
}

/**
 * Matches AniLab bottom_sheet_log_out.xml
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogOutBottomSheet(
    onDismiss: () -> Unit,
    onConfirmLogout: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = AniLabDialog,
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
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .testTag("logout_bottom_sheet"),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Log out",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = AniLabRed
            )
            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider(color = AniLabButtonGray, thickness = 1.dp)
            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = "Are you sure you want to log out?",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(24.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AniLabButtonGray,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(100.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp)
                        .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.03f, borderWidth = 2.5.dp)
                        .testTag("logout_cancel_button")
                ) {
                    Text("Cancel", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = onConfirmLogout,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AniLabRed,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(100.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp)
                        .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.03f, borderWidth = 2.5.dp)
                        .testTag("logout_confirm_button")
                ) {
                    Text("Yes, Logout", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

@Composable
private fun AniLabInputField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    isPassword: Boolean = false
) {
    var hidden by remember { mutableStateOf(isPassword) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .tvFocusGlow(shape = RoundedCornerShape(14.dp), focusedScale = 1.01f, borderWidth = 2.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(AniLabCard)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(hint, fontSize = 14.sp, color = AniLabTextMuted)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
                cursorBrush = SolidColor(AniLabRed),
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = Color.White,
                    fontSize = 14.sp
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (isPassword) {
            IconButton(
                onClick = { hidden = !hidden },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .tvFocusGlow(shape = CircleShape, focusedScale = 1.08f, borderWidth = 2.dp)
            ) {
                Icon(
                    imageVector = if (hidden) AniLabIcons.VisibilityOff else AniLabIcons.Visibility,
                    contentDescription = if (hidden) "Show password" else "Hide password",
                    tint = AniLabTextMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/**
 * Matches AniLab fragment_subtitle_setting.xml + SubtitleSettingsFragment.java
 */
@Composable
fun SubtitleSettingsSubScreen(
    prefs: UserPreferences,
    onBack: () -> Unit,
    onSaveSettings: (
        sizeSp: Int,
        styleIndex: Int,
        colorIndex: Int,
        bottomDp: Int,
        shadowRadius: Float,
        bgOpacity: Int
    ) -> Unit,
    onOnlyEnglishAndJapaneseSubsChange: (Boolean) -> Unit = {}
) {
    var sizeSp by remember(prefs.subtitleSizeSp) { mutableIntStateOf(prefs.subtitleSizeSp.coerceIn(8, 40)) }
    var styleIndex by remember(prefs.subtitleStyleIndex) { mutableIntStateOf(prefs.subtitleStyleIndex.coerceIn(0, 4)) }
    var colorIndex by remember(prefs.subtitleColorIndex) { mutableIntStateOf(prefs.subtitleColorIndex.coerceIn(0, 7)) }
    var bottomDp by remember(prefs.subtitleBottomDp) { mutableIntStateOf(prefs.subtitleBottomDp.coerceIn(0, 428)) }
    var shadowRadius by remember(prefs.subtitleShadowRadius) { mutableFloatStateOf(prefs.subtitleShadowRadius.coerceIn(0f, 32f)) }
    var bgOpacity by remember(prefs.subtitleBgOpacity) { mutableIntStateOf(prefs.subtitleBgOpacity.coerceIn(0, 255)) }
    var savedFeedback by remember { mutableStateOf(false) }

    BackHandler { onBack() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .navigationBarsPadding()
            .testTag("subtitle_settings_screen")
    ) {
        SubScreenTopBar(
            title = "Subtitle settings",
            onBack = onBack,
            backTestTag = "subtitle_settings_back"
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            // Compact live preview stage so all 6 sliders fit cleanly without scrolling
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(172.dp)
                    .background(Color.White)
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                val previewColor = subtitleColorForIndex(colorIndex)
                val (previewFamily, previewWeight) = subtitleFontForIndex(styleIndex)
                val posFraction = (bottomDp / 428f).coerceIn(0f, 1f)
                val previewBottom = (6f + (172f - 40f) * posFraction).dp
                val previewSp = (sizeSp * 0.62f).sp
                Box(
                    modifier = Modifier
                        .padding(bottom = previewBottom)
                        .background(Color.Black.copy(alpha = (bgOpacity / 255f).coerceIn(0f, 1f)))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "Lorem Ipsum is simply dummy text.",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = previewSp,
                            fontFamily = previewFamily,
                            fontWeight = previewWeight,
                            shadow = if (shadowRadius > 0f) {
                                Shadow(color = Color.Black, blurRadius = shadowRadius)
                            } else {
                                null
                            }
                        ),
                        color = previewColor,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            SubtitleSliderRow(
                label = "Size",
                value = sizeSp.toFloat(),
                range = 8f..40f,
                onValueChange = {
                    savedFeedback = false
                    sizeSp = it.toInt()
                }
            )
            SubtitleSliderRow(
                label = "Style",
                value = styleIndex.toFloat(),
                range = 0f..4f,
                steps = 3,
                onValueChange = {
                    savedFeedback = false
                    styleIndex = it.toInt()
                }
            )
            SubtitleSliderRow(
                label = "Color",
                value = colorIndex.toFloat(),
                range = 0f..7f,
                steps = 6,
                onValueChange = {
                    savedFeedback = false
                    colorIndex = it.toInt()
                }
            )
            SubtitleSliderRow(
                label = "Position",
                value = bottomDp.toFloat(),
                range = 0f..428f,
                onValueChange = {
                    savedFeedback = false
                    bottomDp = it.toInt()
                }
            )
            SubtitleSliderRow(
                label = "Shadow",
                value = shadowRadius,
                range = 0f..32f,
                onValueChange = {
                    savedFeedback = false
                    shadowRadius = it
                }
            )
            SubtitleSliderRow(
                label = "Opacity",
                value = bgOpacity.toFloat(),
                range = 0f..255f,
                onValueChange = {
                    savedFeedback = false
                    bgOpacity = it.toInt()
                }
            )

            val isTv = LocalIsTv.current
            Surface(
                color = AniLabCard,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 10.dp)
                    .tvFocusGlow(shape = RoundedCornerShape(16.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, AniLabBorder, RoundedCornerShape(16.dp))
                    .clickable { onOnlyEnglishAndJapaneseSubsChange(!prefs.onlyEnglishAndJapaneseSubs) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Only English & Japanese Subtitles",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (prefs.onlyEnglishAndJapaneseSubs) {
                                "On: Only checks & shows English and Japanese subs"
                            } else {
                                "Off: Shows all subtitle languages"
                            },
                            fontSize = 11.sp,
                            color = AniLabTextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = prefs.onlyEnglishAndJapaneseSubs,
                        onCheckedChange = onOnlyEnglishAndJapaneseSubsChange,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = AniLabRed
                        ),
                        modifier = Modifier
                            .focusProperties { canFocus = !isTv }
                            .testTag("subtitle_settings_only_en_ja_switch")
                    )
                }
            }

            if (savedFeedback) {
                Text(
                    text = "Settings saved",
                    color = AniLabRed,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 2.dp)
                )
            }
        }

        Button(
            onClick = {
                onSaveSettings(sizeSp, styleIndex, colorIndex, bottomDp, shadowRadius, bgOpacity)
                savedFeedback = true
            },
            colors = ButtonDefaults.buttonColors(containerColor = AniLabRed, contentColor = Color.White),
            shape = RoundedCornerShape(100.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, top = 6.dp, bottom = 10.dp)
                .height(50.dp)
                .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.02f, borderWidth = 2.5.dp)
                .testTag("subtitle_settings_save_button")
        ) {
            Text("Save", fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SubtitleSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    steps: Int = 0
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 20.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            modifier = Modifier.width(68.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        AniLabSubtitleSlider(
            value = value,
            range = range,
            steps = steps,
            onValueChange = onValueChange,
            modifier = Modifier
                .weight(1f)
                .height(if (LocalIsTv.current) 38.dp else 34.dp)
                .testTag("subtitle_slider_${label.lowercase()}")
        )
    }
}

/**
 * Matches the sleek AniLab video progress slider UI: thin 3.5dp track, #D9232E active fill, crisp white circular thumb.
 */
@Composable
internal fun AniLabSubtitleSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isTv = LocalIsTv.current
    val span = (range.endInclusive - range.start).coerceAtLeast(0.001f)
    val fraction = ((value - range.start) / span).coerceIn(0f, 1f)
    val latestValue by rememberUpdatedState(value)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)
    val stepAmount = remember(span, steps) {
        if (steps > 0) span / (steps + 1).toFloat() else (span / 20f).coerceAtLeast(0.01f)
    }

    fun dispatchPosition(x: Float, totalWidth: Float) {
        val rawFraction = (x / totalWidth.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val steppedFraction = if (steps > 0) {
            val segments = steps + 1
            kotlin.math.round(rawFraction * segments) / segments.toFloat()
        } else {
            rawFraction
        }
        onValueChange(range.start + steppedFraction * span)
    }

    Box(
        modifier = modifier
            .tvFocusGlow(
                shape = RoundedCornerShape(100.dp),
                glowColor = AniLabRed,
                focusedScale = 1.03f,
                borderWidth = 2.dp
            )
            .onPreviewKeyEvent { ev ->
                if (isTv && ev.type == KeyEventType.KeyDown) {
                    when (ev.key) {
                        Key.DirectionLeft -> {
                            val next = (latestValue - stepAmount).coerceIn(range.start, range.endInclusive)
                            latestOnValueChange(next)
                            latestOnFinished()
                            true
                        }
                        Key.DirectionRight -> {
                            val next = (latestValue + stepAmount).coerceIn(range.start, range.endInclusive)
                            latestOnValueChange(next)
                            latestOnFinished()
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
            .focusable(enabled = isTv)
            .pointerInput(range, steps) {
                detectTapGestures { offset ->
                    dispatchPosition(offset.x, size.width.toFloat())
                    onValueChangeFinished()
                }
            }
            .pointerInput(range, steps) {
                detectHorizontalDragGestures(
                    onDragEnd = { onValueChangeFinished() },
                    onDragCancel = { onValueChangeFinished() }
                ) { change, _ ->
                    change.consume()
                    dispatchPosition(change.position.x, size.width.toFloat())
                }
            }
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val trackHeight = 3.5.dp.toPx()
            val thumbRadius = 6.5.dp.toPx()
            val centerY = size.height / 2f
            val usableWidth = (size.width - thumbRadius * 2f).coerceAtLeast(1f)
            val thumbCenterX = thumbRadius + usableWidth * fraction

            // Inactive track
            drawRoundRect(
                color = Color(0x55FFFFFF),
                topLeft = Offset(thumbRadius, centerY - trackHeight / 2f),
                size = Size(usableWidth, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            )

            // Active red progress fill
            val activeWidth = (thumbCenterX - thumbRadius).coerceAtLeast(0f)
            if (activeWidth > 0f) {
                drawRoundRect(
                    color = AniLabRed,
                    topLeft = Offset(thumbRadius, centerY - trackHeight / 2f),
                    size = Size(activeWidth, trackHeight),
                    cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                )
            }

            // Crisp white circular thumb matching player seekbar
            drawCircle(
                color = Color.White,
                radius = thumbRadius,
                center = Offset(thumbCenterX, centerY)
            )
        }
    }
}

/**
 * Matches AniLab fragment_player_settings.xml + PlayerSettingsFragment.java
 */
@Composable
fun PlayerSettingsSubScreen(
    prefs: UserPreferences,
    onSkipIntroChange: (Boolean) -> Unit,
    onCustomSkipIntroChange: (Boolean, Int?) -> Unit,
    onCustomSkipOutroChange: (Boolean, Int?) -> Unit,
    onOverrideServerSkipChange: (Boolean) -> Unit,
    onAutoPlayChange: (Boolean) -> Unit,
    onDefaultAudioChange: (AudioType) -> Unit,
    onDefaultQualityChange: (VideoQuality) -> Unit,
    onSearchThreeColumnGridChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onShowAdultServersChange: (Boolean) -> Unit = {},
    onCatalogSourceChange: (CatalogSource) -> Unit = {},
    onPreferredDubLanguageChange: (String) -> Unit = {},
    onRelatedLayoutModeChange: (RelatedLayoutMode) -> Unit = {},
    onOnlyEnglishAndJapaneseSubsChange: (Boolean) -> Unit = {},
    onShowOnlyReadyOrEmbedServersChange: (Boolean) -> Unit = {},
    onOpenMorphSettings: () -> Unit = {},
    onUsePureBlackBackgroundChange: (Boolean) -> Unit = {},
    onHomeCardScaleChange: (Float) -> Unit = {},
    onShowRatingBadgeChange: (Boolean) -> Unit = {},
    onShowHdBadgeChange: (Boolean) -> Unit = {},
    onShowHomeCardTitleChange: (Boolean) -> Unit = {}
) {
    BackHandler { onBack() }

    val introPresets = remember { listOf(60, 85, 120, 180, 240) }
    val outroPresets = remember { listOf(60, 90, 120, 180, 240) }
    var showIntroCustomInput by remember(prefs.customSkipIntroSeconds) {
        mutableStateOf(prefs.customSkipIntroSeconds !in introPresets)
    }
    var introCustomText by remember(prefs.customSkipIntroSeconds) {
        mutableStateOf(PosterResolver.formatTimeSeconds(prefs.customSkipIntroSeconds))
    }
    var showOutroCustomInput by remember(prefs.customSkipOutroSeconds) {
        mutableStateOf(prefs.customSkipOutroSeconds !in outroPresets)
    }
    var outroCustomText by remember(prefs.customSkipOutroSeconds) {
        mutableStateOf(PosterResolver.formatTimeSeconds(prefs.customSkipOutroSeconds))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .navigationBarsPadding()
            .testTag("player_settings_screen")
    ) {
        SubScreenTopBar(
            title = "Player Settings",
            onBack = onBack,
            backTestTag = "player_settings_back"
        )

        val isTv = LocalIsTv.current
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Surface(
                color = AniLabCard,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .tvFocusGlow(shape = RoundedCornerShape(16.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, AniLabBorder, RoundedCornerShape(16.dp))
                    .clickable(onClick = onOpenMorphSettings)
                    .testTag("player_settings_morph_effects_row")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Morphing effects",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = prefs.morphStyle.label,
                            fontSize = 12.sp,
                            color = if (prefs.morphStyle == MorphStyle.OFF) AniLabTextSecondary else AniLabRed
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Image(
                        painter = painterResource(id = R.drawable.ic_arrow_setting),
                        contentDescription = "Open morphing effects",
                        modifier = Modifier.size(20.dp),
                        colorFilter = ColorFilter.tint(Color.White)
                    )
                }
            }

            Surface(
                color = AniLabCard,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, AniLabBorder, RoundedCornerShape(16.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Anime Data Source",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = prefs.catalogSource.subtitle,
                        fontSize = 12.sp,
                        color = AniLabTextSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CatalogSource.entries.forEach { source ->
                            val selected = prefs.catalogSource == source
                            val shortLabel = when (source) {
                                CatalogSource.MAL -> "MAL"
                                CatalogSource.ANILIST -> "AniList"
                                CatalogSource.MIXED -> "Mixed"
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.04f, borderWidth = 2.dp)
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(if (selected) AniLabRed else AniLabChipInactive)
                                    .clickable { onCatalogSourceChange(source) }
                                    .padding(horizontal = 8.dp)
                                    .testTag("settings_catalog_source_${source.name}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = shortLabel,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // Appearance & Home Cards settings card
            Surface(
                color = AniLabCard,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, AniLabBorder, RoundedCornerShape(16.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Appearance & Cards",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    // Background: Gray (current) vs Pure Black (OLED)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            false to "Gray Background",
                            true to "Black Background"
                        ).forEach { (isPureBlack, label) ->
                            val selected = prefs.usePureBlackBackground == isPureBlack
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.04f, borderWidth = 2.dp)
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(if (selected) AniLabRed else AniLabChipInactive)
                                    .clickable { onUsePureBlackBackgroundChange(isPureBlack) }
                                    .padding(horizontal = 8.dp)
                                    .testTag(if (isPureBlack) "settings_bg_black" else "settings_bg_gray"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Home Card Scale slider
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val scalePct = kotlin.math.round(prefs.homeCardScale * 100f).toInt()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Home Card Scale",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                            Text(
                                text = "$scalePct%",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = AniLabRed
                            )
                        }
                        AniLabSubtitleSlider(
                            value = prefs.homeCardScale,
                            range = UserPreferences.MIN_HOME_CARD_SCALE..UserPreferences.MAX_HOME_CARD_SCALE,
                            steps = 11,
                            onValueChange = { onHomeCardScaleChange(it) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (isTv) 38.dp else 32.dp)
                                .testTag("settings_home_card_scale_slider")
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onShowRatingBadgeChange(!prefs.showRatingBadge) }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Show Rating Badge",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                        Switch(
                            checked = prefs.showRatingBadge,
                            onCheckedChange = onShowRatingBadgeChange,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = AniLabRed
                            ),
                            modifier = Modifier
                                .focusProperties { canFocus = !isTv }
                                .testTag("settings_show_rating_badge_switch")
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onShowHdBadgeChange(!prefs.showHdBadge) }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Show HD Badge",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                        Switch(
                            checked = prefs.showHdBadge,
                            onCheckedChange = onShowHdBadgeChange,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = AniLabRed
                            ),
                            modifier = Modifier
                                .focusProperties { canFocus = !isTv }
                                .testTag("settings_show_hd_badge_switch")
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onShowHomeCardTitleChange(!prefs.showHomeCardTitle) }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "Show Title in Home Screen",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                            Text(
                                text = "Display anime title beneath poster cards",
                                fontSize = 11.sp,
                                color = Color(0xFF9EA2AE)
                            )
                        }
                        Switch(
                            checked = prefs.showHomeCardTitle,
                            onCheckedChange = onShowHomeCardTitleChange,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = AniLabRed
                            ),
                            modifier = Modifier
                                .focusProperties { canFocus = !isTv }
                                .testTag("settings_show_home_card_title_switch")
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .tvFocusGlow(shape = RoundedCornerShape(12.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSkipIntroChange(!prefs.skipIntroEnabled) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Show Skip intro/outro",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Switch(
                    checked = prefs.skipIntroEnabled,
                    onCheckedChange = onSkipIntroChange,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = AniLabRed
                    ),
                    modifier = Modifier
                        .focusProperties { canFocus = !isTv }
                        .testTag("player_settings_skip_switch")
                )
            }

            // Custom Skip Intro + Custom Skip Outro section
            Surface(
                color = AniLabCard,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, AniLabBorder, RoundedCornerShape(16.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Custom Skip Intro toggle + presets
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onCustomSkipIntroChange(!prefs.customSkipIntroEnabled, null) }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Custom Skip Intro",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = if (prefs.customSkipIntroEnabled) {
                                    "Skips 00:00 → ${PosterResolver.formatTimeSeconds(prefs.customSkipIntroSeconds)}"
                                } else {
                                    "Off (uses server timestamps only)"
                                },
                                fontSize = 12.sp,
                                color = AniLabTextSecondary
                            )
                        }
                        Switch(
                            checked = prefs.customSkipIntroEnabled,
                            onCheckedChange = { enabled -> onCustomSkipIntroChange(enabled, null) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = AniLabRed
                            ),
                            modifier = Modifier
                                .focusProperties { canFocus = !isTv }
                                .testTag("player_settings_custom_intro_switch")
                        )
                    }

                    if (prefs.customSkipIntroEnabled) {
                        CustomSkipDurationPicker(
                            presets = introPresets,
                            selectedSeconds = prefs.customSkipIntroSeconds,
                            showCustomInput = showIntroCustomInput,
                            customText = introCustomText,
                            onCustomTextChange = { introCustomText = it },
                            onSelectPreset = { sec ->
                                showIntroCustomInput = false
                                onCustomSkipIntroChange(true, sec)
                            },
                            onSelectCustom = { showIntroCustomInput = true },
                            onApplyCustom = {
                                parseCustomDurationSeconds(introCustomText)?.let { sec ->
                                    onCustomSkipIntroChange(true, sec)
                                }
                            },
                            tagPrefix = "custom_skip_intro"
                        )
                    }

                    HorizontalDivider(color = AniLabBorder)

                    // Custom Skip Outro toggle + presets
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onCustomSkipOutroChange(!prefs.customSkipOutroEnabled, null) }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Custom Skip Outro",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = if (prefs.customSkipOutroEnabled) {
                                    "Triggers last ${PosterResolver.formatTimeSeconds(prefs.customSkipOutroSeconds)} before end"
                                } else {
                                    "Off (uses server timestamps only)"
                                },
                                fontSize = 12.sp,
                                color = AniLabTextSecondary
                            )
                        }
                        Switch(
                            checked = prefs.customSkipOutroEnabled,
                            onCheckedChange = { enabled -> onCustomSkipOutroChange(enabled, null) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = AniLabRed
                            ),
                            modifier = Modifier
                                .focusProperties { canFocus = !isTv }
                                .testTag("player_settings_custom_outro_switch")
                        )
                    }

                    if (prefs.customSkipOutroEnabled) {
                        CustomSkipDurationPicker(
                            presets = outroPresets,
                            selectedSeconds = prefs.customSkipOutroSeconds,
                            showCustomInput = showOutroCustomInput,
                            customText = outroCustomText,
                            onCustomTextChange = { outroCustomText = it },
                            onSelectPreset = { sec ->
                                showOutroCustomInput = false
                                onCustomSkipOutroChange(true, sec)
                            },
                            onSelectCustom = { showOutroCustomInput = true },
                            onApplyCustom = {
                                parseCustomDurationSeconds(outroCustomText)?.let { sec ->
                                    onCustomSkipOutroChange(true, sec)
                                }
                            },
                            tagPrefix = "custom_skip_outro"
                        )
                    }

                    HorizontalDivider(color = AniLabBorder)

                    // Override server skip timestamps toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onOverrideServerSkipChange(!prefs.overrideServerSkip) }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Override server skip timestamps",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = if (prefs.overrideServerSkip) {
                                    "Always replace server timestamps when custom skip is enabled"
                                } else {
                                    "Fallback only when server timestamps are missing"
                                },
                                fontSize = 12.sp,
                                color = AniLabTextSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = prefs.overrideServerSkip,
                            onCheckedChange = onOverrideServerSkipChange,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = AniLabRed
                            ),
                            modifier = Modifier
                                .focusProperties { canFocus = !isTv }
                                .testTag("player_settings_override_skip_switch")
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .tvFocusGlow(shape = RoundedCornerShape(12.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onAutoPlayChange(!prefs.autoPlayNext) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Auto-Play Next Episode",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Switch(
                    checked = prefs.autoPlayNext,
                    onCheckedChange = onAutoPlayChange,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = AniLabRed
                    ),
                    modifier = Modifier.focusProperties { canFocus = !isTv }
                )
            }

            Text(
                text = "Preferred Audio",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = AniLabTextSecondary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AudioType.entries.forEach { audio ->
                    val selected = prefs.defaultAudioType == audio
                    Box(
                        modifier = Modifier
                            .height(38.dp)
                            .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.06f, borderWidth = 2.dp)
                            .clip(RoundedCornerShape(100.dp))
                            .background(if (selected) AniLabRed else AniLabChipInactive)
                            .clickable { onDefaultAudioChange(audio) }
                            .padding(horizontal = 22.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(audio.label, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }

            Text(
                text = "Preferred Dub Language",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = AniLabTextSecondary
            )
            val dubLanguages = remember {
                listOf("English", "Japanese", "Hindi", "Spanish", "French", "German", "Portuguese", "Korean")
            }
            val isPresetDub = dubLanguages.any { it.equals(prefs.preferredDubLanguage, ignoreCase = true) }
            var showCustomDubInput by remember(prefs.preferredDubLanguage) {
                mutableStateOf(!isPresetDub && prefs.preferredDubLanguage.isNotBlank())
            }
            var customDubText by remember(prefs.preferredDubLanguage) {
                mutableStateOf(if (!isPresetDub) prefs.preferredDubLanguage else "")
            }
            LazyRow(
                contentPadding = PaddingValues(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(dubLanguages) { lang ->
                    val selected = !showCustomDubInput && prefs.preferredDubLanguage.equals(lang, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.06f, borderWidth = 2.dp)
                            .clip(RoundedCornerShape(100.dp))
                            .background(if (selected) AniLabRed else AniLabChipInactive)
                            .clickable {
                                showCustomDubInput = false
                                onPreferredDubLanguageChange(lang)
                            }
                            .padding(horizontal = 16.dp)
                            .testTag("settings_dub_lang_$lang"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(lang, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
                item {
                    val customSelected = showCustomDubInput || !isPresetDub
                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.06f, borderWidth = 2.dp)
                            .clip(RoundedCornerShape(100.dp))
                            .background(if (customSelected) AniLabRed else AniLabChipInactive)
                            .clickable { showCustomDubInput = true }
                            .padding(horizontal = 16.dp)
                            .testTag("settings_dub_lang_custom"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Custom", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }
            if (showCustomDubInput || !isPresetDub) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(AniLabCard)
                            .border(1.dp, AniLabBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (customDubText.isEmpty()) {
                            Text("Type dub language (e.g. Arabic, Italian)", fontSize = 12.sp, color = AniLabTextMuted)
                        }
                        BasicTextField(
                            value = customDubText,
                            onValueChange = { customDubText = it },
                            singleLine = true,
                            cursorBrush = SolidColor(AniLabRed),
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_dub_lang_custom_input")
                        )
                    }
                    Button(
                        onClick = {
                            val clean = customDubText.trim()
                            if (clean.isNotEmpty()) {
                                onPreferredDubLanguageChange(clean)
                            }
                        },
                        enabled = customDubText.trim().isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = AniLabRed, contentColor = Color.White),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(40.dp)
                            .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.05f, borderWidth = 2.dp)
                            .testTag("settings_dub_lang_custom_apply")
                    ) {
                        Text("Set", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Text(
                text = "\"More Like This\" Layout",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = AniLabTextSecondary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RelatedLayoutMode.entries.forEach { layoutMode ->
                    val selected = prefs.relatedLayoutMode == layoutMode
                    Box(
                        modifier = Modifier
                            .height(38.dp)
                            .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.05f, borderWidth = 2.dp)
                            .clip(RoundedCornerShape(100.dp))
                            .background(if (selected) AniLabRed else AniLabChipInactive)
                            .clickable { onRelatedLayoutModeChange(layoutMode) }
                            .padding(horizontal = 16.dp)
                            .testTag("settings_related_layout_${layoutMode.name}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(layoutMode.label, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }

            Text(
                text = "Default Quality",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = AniLabTextSecondary
            )
            LazyRow(
                contentPadding = PaddingValues(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(VideoQuality.entries) { quality ->
                    val selected = prefs.defaultQuality == quality
                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.06f, borderWidth = 2.dp)
                            .clip(RoundedCornerShape(100.dp))
                            .background(if (selected) AniLabRed else AniLabChipInactive)
                            .clickable { onDefaultQualityChange(quality) }
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(quality.label, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }

            Surface(
                color = AniLabCard,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .tvFocusGlow(shape = RoundedCornerShape(16.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, AniLabBorder, RoundedCornerShape(16.dp))
                    .clickable { onSearchThreeColumnGridChange(!prefs.searchThreeColumnGrid) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "3-Column Search Results",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (prefs.searchThreeColumnGrid) {
                                "On: Search shows 3 cards per row"
                            } else {
                                "Off: Search shows 2 cards per row (default)"
                            },
                            fontSize = 12.sp,
                            color = AniLabTextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = prefs.searchThreeColumnGrid,
                        onCheckedChange = onSearchThreeColumnGridChange,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = AniLabRed
                        ),
                        modifier = Modifier
                            .focusProperties { canFocus = !isTv }
                            .testTag("player_settings_search_three_grid_switch")
                    )
                }
            }

            Surface(
                color = AniLabCard,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .tvFocusGlow(shape = RoundedCornerShape(16.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, AniLabBorder, RoundedCornerShape(16.dp))
                    .clickable { onOnlyEnglishAndJapaneseSubsChange(!prefs.onlyEnglishAndJapaneseSubs) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Only English & Japanese Subtitles",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (prefs.onlyEnglishAndJapaneseSubs) {
                                "On: Only checks & shows English and Japanese subs"
                            } else {
                                "Off: Checks and displays all subtitle languages"
                            },
                            fontSize = 12.sp,
                            color = AniLabTextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = prefs.onlyEnglishAndJapaneseSubs,
                        onCheckedChange = onOnlyEnglishAndJapaneseSubsChange,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = AniLabRed
                        ),
                        modifier = Modifier
                            .focusProperties { canFocus = !isTv }
                            .testTag("player_settings_only_en_ja_subs_switch")
                    )
                }
            }

            Surface(
                color = AniLabCard,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .tvFocusGlow(shape = RoundedCornerShape(16.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, AniLabBorder, RoundedCornerShape(16.dp))
                    .clickable {
                        onShowOnlyReadyOrEmbedServersChange(!prefs.showOnlyReadyOrEmbedServers)
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Show Only Ready or Embed Servers",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (prefs.showOnlyReadyOrEmbedServers) {
                                "On: Lists only ready/embed servers; backend still tries others"
                            } else {
                                "Off: Lists all servers including on-demand sources"
                            },
                            fontSize = 12.sp,
                            color = AniLabTextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = prefs.showOnlyReadyOrEmbedServers,
                        onCheckedChange = onShowOnlyReadyOrEmbedServersChange,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = AniLabRed
                        ),
                        modifier = Modifier
                            .focusProperties { canFocus = !isTv }
                            .testTag("player_settings_only_ready_or_embed_switch")
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun <T> TuningChoiceRow(
    title: String,
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    tagPrefix: String,
    onSelect: (T) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = AniLabTextSecondary
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                Box(
                    modifier = Modifier
                        .height(34.dp)
                        .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.05f, borderWidth = 2.dp)
                        .clip(RoundedCornerShape(100.dp))
                        .background(if (isSelected) AniLabRed else AniLabChipInactive)
                        .clickable { onSelect(option) }
                        .padding(horizontal = 13.dp)
                        .testTag("${tagPrefix}_$option"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = labelOf(option),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun TuningSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    val isTv = LocalIsTv.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.02f, borderWidth = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = AniLabTextSecondary
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = AniLabRed
            ),
            modifier = Modifier
                .focusProperties { canFocus = !isTv }
                .testTag(testTag)
        )
    }
}

@Composable
fun DiagnosticLogViewerDialog(
    initialFile: String = DiagnosticScreen.STUTTER_LAG.fileName,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val files = remember { DiagnosticScreen.ALL_USER_FILES }
    var selectedFile by remember(initialFile) { mutableStateOf(initialFile) }
    var refreshNonce by remember { mutableIntStateOf(0) }
    val content = remember(selectedFile, refreshNonce) {
        if (selectedFile == DiagnosticScreen.CRASH_REPORT.fileName) {
            AniLabCrashReporter.readCrashReport()
        } else {
            AniLabDiagnosticLogger.readLogFile(selectedFile)
        }
    }
    val summaries = remember(refreshNonce) {
        val base = AniLabDiagnosticLogger.getLogSummaries().associateBy { it.fileName }.toMutableMap()
        val crashText = AniLabCrashReporter.readCrashReport()
        if (crashText.isNotEmpty() || !base.containsKey(DiagnosticScreen.CRASH_REPORT.fileName)) {
            base[DiagnosticScreen.CRASH_REPORT.fileName] = com.example.util.DiagnosticLogSummary(
                fileName = DiagnosticScreen.CRASH_REPORT.fileName,
                sizeBytes = crashText.toByteArray(Charsets.UTF_8).size.toLong(),
                lineCount = if (crashText.isBlank()) 0 else crashText.count { it == '\n' } + if (crashText.endsWith('\n')) 0 else 1
            )
        }
        files.map { name ->
            base[name] ?: com.example.util.DiagnosticLogSummary(name, 0L, 0)
        }
    }
    val rootCauseReport = remember(refreshNonce) {
        AniLabDiagnosticLogger.analyzeRootCauses()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = AniLabSurface,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 28.dp)
                .border(1.dp, AniLabBorder, RoundedCornerShape(20.dp))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Diagnostic Logs",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Refresh",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = AniLabRed,
                            modifier = Modifier
                                .tvFocusGlow(shape = RoundedCornerShape(8.dp), focusedScale = 1.06f, borderWidth = 2.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { refreshNonce++ }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                        Text(
                            text = "Close",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = AniLabTextSecondary,
                            modifier = Modifier
                                .tvFocusGlow(shape = RoundedCornerShape(8.dp), focusedScale = 1.06f, borderWidth = 2.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onDismiss)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Surface(
                    color = AniLabCard,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, AniLabBorder, RoundedCornerShape(12.dp))
                        .testTag("diagnostic_root_cause_card")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Stutter Root-Cause Analysis",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = "Peak ${"%.1f".format(Locale.US, rootCauseReport.peakFrameMs)}ms",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = AniLabRed
                            )
                        }
                        Text(
                            text = "Stutters: ${rootCauseReport.totalStutterEvents} • Severe: ${rootCauseReport.severeLagCount} • Slow Img: ${rootCauseReport.slowImageCount} • GC Stalls: ${rootCauseReport.gcStallCount}",
                            fontSize = 11.sp,
                            color = AniLabTextSecondary
                        )
                        Text(
                            text = "Top Cause: ${rootCauseReport.topCause} | Hotspot: ${rootCauseReport.hottestRowOrScreen}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                        Text(
                            text = rootCauseReport.recommendation,
                            fontSize = 11.sp,
                            color = Color(0xFFE0E4EC)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    files.forEach { fileName ->
                        val active = fileName == selectedFile
                        val count = summaries.firstOrNull { it.fileName == fileName }?.lineCount ?: 0
                        Box(
                            modifier = Modifier
                                .height(34.dp)
                                .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.05f, borderWidth = 2.dp)
                                .clip(RoundedCornerShape(100.dp))
                                .background(if (active) AniLabRed else AniLabChipInactive)
                                .clickable { selectedFile = fileName }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "$fileName ($count)",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(AniLabCard)
                        .border(1.dp, AniLabBorder, RoundedCornerShape(12.dp))
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(12.dp)
                ) {
                    Text(
                        text = content.ifBlank {
                            if (selectedFile == DiagnosticScreen.CRASH_REPORT.fileName) {
                                "No crashes recorded in crash_report.txt yet.\nUncaught exceptions and fatal errors are automatically captured here with device, screen & stack trace."
                            } else if (selectedFile == DiagnosticScreen.SUBTITLES.fileName) {
                                "No subtitle events recorded in subtitles.txt yet.\nPlay any episode and subtitle probes, HTTP statuses, encoding fallbacks, and cue counts appear here automatically."
                            } else {
                                "No entries recorded in $selectedFile yet.\nEnable Performance & Screen Logging and scroll through Home, Search, See All, or Player."
                            }
                        },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = Color(0xFFE0E4EC)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            AniLabDiagnosticLogger.clearAllLogs()
                            AniLabCrashReporter.clearCrashReports()
                            refreshNonce++
                        },
                        shape = RoundedCornerShape(100.dp),
                        border = BorderStroke(1.dp, AniLabButtonGray),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.03f, borderWidth = 2.dp)
                    ) {
                        Text("Clear All", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                    Button(
                        onClick = {
                            val text = if (selectedFile == DiagnosticScreen.CRASH_REPORT.fileName) {
                                AniLabCrashReporter.buildShareableCrashText()
                            } else {
                                AniLabDiagnosticLogger.buildCombinedShareText()
                            }
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "AniLab Diagnostic & Crash Logs")
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(intent, "Share AniLab Logs"))
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AniLabRed, contentColor = Color.White),
                        shape = RoundedCornerShape(100.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.03f, borderWidth = 2.dp)
                    ) {
                        Text("Share All", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun CrashDetectedDialog(
    excerpt: String,
    onViewFullLog: () -> Unit,
    onShareLog: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = AniLabDialog,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .border(1.dp, AniLabRed.copy(alpha = 0.75f), RoundedCornerShape(20.dp))
                .testTag("crash_detected_dialog")
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Previous Crash Captured",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = AniLabRed
                )
                Text(
                    text = "AniLab saved a crash report from your last session so you can inspect or share the stack trace.",
                    fontSize = 13.sp,
                    color = AniLabTextSecondary
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AniLabCard)
                        .border(1.dp, AniLabBorder, RoundedCornerShape(12.dp))
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(10.dp)
                ) {
                    Text(
                        text = excerpt.ifBlank { "Crash trace saved in crash_report.txt." },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = Color(0xFFE0E4EC)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(100.dp),
                        border = BorderStroke(1.dp, AniLabButtonGray),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.03f, borderWidth = 2.dp)
                            .testTag("crash_dialog_dismiss_button")
                    ) {
                        Text("Dismiss", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onShareLog,
                        shape = RoundedCornerShape(100.dp),
                        border = BorderStroke(1.dp, AniLabButtonGray),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.03f, borderWidth = 2.dp)
                            .testTag("crash_dialog_share_button")
                    ) {
                        Text("Share", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = onViewFullLog,
                        colors = ButtonDefaults.buttonColors(containerColor = AniLabRed, contentColor = Color.White),
                        shape = RoundedCornerShape(100.dp),
                        modifier = Modifier
                            .weight(1.1f)
                            .height(42.dp)
                            .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.03f, borderWidth = 2.dp)
                            .testTag("crash_dialog_view_button")
                    ) {
                        Text("Full Log", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomSkipDurationPicker(
    presets: List<Int>,
    selectedSeconds: Int,
    showCustomInput: Boolean,
    customText: String,
    onCustomTextChange: (String) -> Unit,
    onSelectPreset: (Int) -> Unit,
    onSelectCustom: () -> Unit,
    onApplyCustom: () -> Unit,
    tagPrefix: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LazyRow(
            contentPadding = PaddingValues(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(presets) { sec ->
                val isSelected = !showCustomInput && selectedSeconds == sec
                Box(
                    modifier = Modifier
                        .height(32.dp)
                        .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.06f, borderWidth = 2.dp)
                        .clip(RoundedCornerShape(100.dp))
                        .background(if (isSelected) AniLabRed else AniLabChipInactive)
                        .clickable { onSelectPreset(sec) }
                        .padding(horizontal = 14.dp)
                        .testTag("${tagPrefix}_preset_$sec"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = PosterResolver.formatTimeSeconds(sec),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
            item {
                val isCustomActive = showCustomInput || selectedSeconds !in presets
                Box(
                    modifier = Modifier
                        .height(32.dp)
                        .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.06f, borderWidth = 2.dp)
                        .clip(RoundedCornerShape(100.dp))
                        .background(if (isCustomActive) AniLabRed else AniLabChipInactive)
                        .clickable(onClick = onSelectCustom)
                        .padding(horizontal = 14.dp)
                        .testTag("${tagPrefix}_custom_chip"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Custom",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }

        if (showCustomInput || selectedSeconds !in presets) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AniLabSurface)
                        .border(1.dp, AniLabBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (customText.isEmpty()) {
                        Text("MM:SS or seconds (e.g. 1:30 or 90)", fontSize = 12.sp, color = AniLabTextMuted)
                    }
                    BasicTextField(
                        value = customText,
                        onValueChange = onCustomTextChange,
                        singleLine = true,
                        cursorBrush = SolidColor(AniLabRed),
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("${tagPrefix}_input")
                    )
                }
                Button(
                    onClick = onApplyCustom,
                    colors = ButtonDefaults.buttonColors(containerColor = AniLabRed, contentColor = Color.White),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(40.dp)
                        .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.05f, borderWidth = 2.dp)
                        .testTag("${tagPrefix}_apply")
                ) {
                    Text("Set", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

private fun parseCustomDurationSeconds(raw: String): Int? {
    val clean = raw.trim()
    if (clean.isEmpty()) return null
    val seconds = if (clean.contains(':')) {
        val parts = clean.split(':')
        val min = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: return null
        val sec = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: return null
        min * 60 + sec
    } else {
        clean.toIntOrNull() ?: return null
    }
    return seconds.coerceIn(10, 600)
}

/**
 * Matches AniLab fragment_mal_sync.xml + fragment_mal_import.xml + fragment_mal_export.xml
 * Upgraded with real MAL public list import/export + AniList username/OAuth two-way sync.
 */
@Composable
fun MalSyncSubScreen(
    watchlist: List<WatchlistEntity>,
    onImportFromMal: (eraseExisting: Boolean, onComplete: (Int) -> Unit) -> Unit = { _, _ -> },
    onBack: () -> Unit,
    prefs: UserPreferences = UserPreferences(),
    onImportFromMalUsername: ((username: String, eraseExisting: Boolean, onResult: (Result<Int>) -> Unit) -> Unit)? = null,
    onImportFromAniList: ((username: String?, eraseExisting: Boolean, onResult: (Result<Int>) -> Unit) -> Unit)? = null,
    onConnectAniListUsername: ((username: String, onResult: (Result<String>) -> Unit) -> Unit)? = null,
    onConnectAniListToken: ((token: String, onResult: (Result<String>) -> Unit) -> Unit)? = null,
    onDisconnectAniList: (() -> Unit)? = null,
    onBuildMalExport: ((format: String, onResult: (Result<String>) -> Unit) -> Unit)? = null,
    onSaveMalToken: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Import, 1 = Export
    var syncSource by remember { mutableStateOf("MAL") } // "MAL" or "ANILIST"
    var usernameInput by remember(syncSource, prefs.malUsername, prefs.anilistUsername) {
        mutableStateOf(
            if (syncSource == "MAL") prefs.malUsername else prefs.anilistUsername
        )
    }
    var tokenInput by remember { mutableStateOf("") }
    var malTokenInput by remember(prefs.malAccessToken) { mutableStateOf(prefs.malAccessToken) }
    var showTokenInput by remember { mutableStateOf(false) }
    var showMalTokenInput by remember { mutableStateOf(false) }
    var eraseExisting by remember { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }
    var importStatus by remember { mutableStateOf<String?>(null) }

    var exportFormat by remember { mutableStateOf("XML") }
    var isExporting by remember { mutableStateOf(false) }
    var exportedPreview by remember { mutableStateOf<String?>(null) }

    BackHandler { onBack() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .navigationBarsPadding()
            .testTag("mal_sync_screen")
    ) {
        SubScreenTopBar(
            title = "MAL / AniList Sync",
            onBack = onBack,
            backTestTag = "mal_sync_back"
        )

        val isTv = LocalIsTv.current
        // bg_tab_indicator Import / Export tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .height(38.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("Import", "Export").forEachIndexed { idx, label ->
                val selected = selectedTab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .tvFocusGlow(shape = RoundedCornerShape(8.dp), focusedScale = 1.03f, borderWidth = 2.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { selectedTab = idx },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) AniLabRed else AniLabTextMuted
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(if (selected) 3.dp else 2.dp)
                            .background(if (selected) AniLabRed else AniLabBorder)
                    )
                }
            }
        }

        if (selectedTab == 0) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    listOf("MAL" to "MyAnimeList", "ANILIST" to "AniList").forEach { (key, label) ->
                        val active = syncSource == key
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.04f, borderWidth = 2.dp)
                                .clip(RoundedCornerShape(100.dp))
                                .background(if (active) AniLabRed else AniLabChipInactive)
                                .border(
                                    1.dp,
                                    if (active) AniLabRed else AniLabBorder,
                                    RoundedCornerShape(100.dp)
                                )
                                .clickable {
                                    syncSource = key
                                    importStatus = null
                                }
                                .testTag("sync_source_${key.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                if (prefs.anilistUsername.isNotBlank() && syncSource == "ANILIST") {
                    Surface(
                        color = AniLabCard,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, AniLabBorder, RoundedCornerShape(12.dp))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "AniList Linked: ${prefs.anilistUsername}",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Text(
                                    text = if (prefs.anilistAccessToken.isNotBlank()) {
                                        "Two-way watchlist & episode sync active"
                                    } else {
                                        "Read-only sync (link token for two-way push)"
                                    },
                                    fontSize = 12.sp,
                                    color = AniLabTextSecondary
                                )
                            }
                            Text(
                                text = "Disconnect",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = AniLabRed,
                                modifier = Modifier
                                    .tvFocusGlow(shape = RoundedCornerShape(8.dp), focusedScale = 1.06f, borderWidth = 2.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        onDisconnectAniList?.invoke()
                                        importStatus = "Disconnected AniList account."
                                    }
                                    .padding(8.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                }

                AniLabInputField(
                    value = usernameInput,
                    onValueChange = { usernameInput = it },
                    hint = if (syncSource == "MAL") "MAL username" else "AniList username"
                )

                if (syncSource == "MAL" && onSaveMalToken != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (showMalTokenInput) {
                            "Hide MAL OAuth Token"
                        } else if (prefs.malAccessToken.isNotBlank()) {
                            "MAL OAuth Token Connected • Edit"
                        } else {
                            "Optional: Add MAL OAuth Token (for Personalized Suggestions)"
                        },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (prefs.malAccessToken.isNotBlank()) AniLabRed else Color.White,
                        modifier = Modifier
                            .tvFocusGlow(shape = RoundedCornerShape(8.dp), focusedScale = 1.03f, borderWidth = 2.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showMalTokenInput = !showMalTokenInput }
                            .padding(horizontal = 6.dp, vertical = 6.dp)
                            .testTag("mal_token_toggle")
                    )
                    if (showMalTokenInput) {
                        Spacer(modifier = Modifier.height(6.dp))
                        AniLabInputField(
                            value = malTokenInput,
                            onValueChange = { malTokenInput = it },
                            hint = "MAL OAuth2 Bearer access token"
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    onSaveMalToken(malTokenInput.trim())
                                    importStatus = if (malTokenInput.isBlank()) {
                                        "Cleared MAL OAuth token."
                                    } else {
                                        "Saved MAL OAuth token for Personalized Suggestions."
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AniLabCard, contentColor = Color.White),
                                shape = RoundedCornerShape(100.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.03f, borderWidth = 2.dp)
                                    .testTag("mal_token_save_button")
                            ) {
                                Text("Save MAL Token", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                            if (prefs.malAccessToken.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        malTokenInput = ""
                                        onSaveMalToken("")
                                        importStatus = "Cleared MAL OAuth token."
                                    },
                                    shape = RoundedCornerShape(100.dp),
                                    modifier = Modifier
                                        .height(42.dp)
                                        .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.04f, borderWidth = 2.dp)
                                ) {
                                    Text("Clear", fontSize = 13.sp, color = Color.White)
                                }
                            }
                        }
                    }
                }

                if (syncSource == "ANILIST") {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Link Username",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = AniLabRed,
                            modifier = Modifier
                                .tvFocusGlow(shape = RoundedCornerShape(8.dp), focusedScale = 1.05f, borderWidth = 2.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    val user = usernameInput.trim()
                                    if (user.isEmpty()) {
                                        importStatus = "Enter an AniList username first."
                                    } else {
                                        isBusy = true
                                        onConnectAniListUsername?.invoke(user) { res ->
                                            isBusy = false
                                            importStatus = res.fold(
                                                onSuccess = { name -> "Linked AniList user '$name'." },
                                                onFailure = { err -> err.message ?: "Unable to link AniList user." }
                                            )
                                        }
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                        )
                        Text(
                            text = "•",
                            fontSize = 13.sp,
                            color = AniLabTextMuted,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )
                        Text(
                            text = if (showTokenInput) "Hide OAuth Token" else "Paste AniList OAuth Token",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier
                                .tvFocusGlow(shape = RoundedCornerShape(8.dp), focusedScale = 1.05f, borderWidth = 2.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showTokenInput = !showTokenInput }
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                        )
                    }
                    if (showTokenInput) {
                        Spacer(modifier = Modifier.height(8.dp))
                        AniLabInputField(
                            value = tokenInput,
                            onValueChange = { tokenInput = it },
                            hint = "AniList OAuth access token"
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = {
                                val tok = tokenInput.trim()
                                if (tok.isEmpty()) {
                                    importStatus = "Paste an AniList access token first."
                                } else {
                                    isBusy = true
                                    onConnectAniListToken?.invoke(tok) { res ->
                                        isBusy = false
                                        importStatus = res.fold(
                                            onSuccess = { name -> "Authenticated AniList user '$name' for two-way sync." },
                                            onFailure = { err -> err.message ?: "Invalid AniList token." }
                                        )
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AniLabCard, contentColor = Color.White),
                            shape = RoundedCornerShape(100.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                        ) {
                            Text("Verify & Connect Token", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = if (syncSource == "MAL") {
                        "- Imports your public MyAnimeList anime list via MAL & AniList IDs."
                    } else {
                        "- Imports Watching, Completed, Paused, Dropped & Plan to Watch lists directly from AniList."
                    },
                    fontSize = 14.sp,
                    color = AniLabTextSecondary,
                    lineHeight = 20.sp
                )
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.02f, borderWidth = 2.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { eraseExisting = !eraseExisting }
                        .padding(end = 8.dp)
                ) {
                    Checkbox(
                        checked = eraseExisting,
                        onCheckedChange = { eraseExisting = it },
                        colors = CheckboxDefaults.colors(checkedColor = AniLabRed),
                        modifier = Modifier.focusProperties { canFocus = !isTv }
                    )
                    Text(
                        text = "Erase existing list?",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                Text(
                    text = "Delete all anime in your list before processing the import, otherwise entries merge with your existing list.",
                    fontSize = 13.sp,
                    color = AniLabTextSecondary,
                    lineHeight = 19.sp
                )
                if (importStatus != null) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = importStatus.orEmpty(),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AniLabRed
                    )
                }
                Spacer(modifier = Modifier.height(24.dp))
                Button(
                    enabled = !isBusy,
                    onClick = {
                        val user = usernameInput.trim()
                        if (syncSource == "MAL") {
                            if (user.isBlank()) {
                                importStatus = "Please enter your MAL username."
                            } else if (onImportFromMalUsername != null) {
                                isBusy = true
                                importStatus = "Importing from MAL user '$user'..."
                                onImportFromMalUsername.invoke(user, eraseExisting) { res ->
                                    isBusy = false
                                    importStatus = res.fold(
                                        onSuccess = { count -> "Imported $count anime from MAL user '$user' into My List." },
                                        onFailure = { err -> err.message ?: "Failed to import from MAL." }
                                    )
                                }
                            } else {
                                onImportFromMal(eraseExisting) { count ->
                                    importStatus = "Imported $count anime from MAL user '$user' into My List."
                                }
                            }
                        } else {
                            if (user.isBlank() && prefs.anilistAccessToken.isBlank()) {
                                importStatus = "Enter your AniList username or link a token first."
                            } else if (onImportFromAniList != null) {
                                isBusy = true
                                importStatus = "Importing from AniList..."
                                onImportFromAniList.invoke(user.ifBlank { null }, eraseExisting) { res ->
                                    isBusy = false
                                    importStatus = res.fold(
                                        onSuccess = { count -> "Imported $count anime from AniList into My List." },
                                        onFailure = { err -> err.message ?: "Failed to import from AniList." }
                                    )
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AniLabRed, contentColor = Color.White),
                    shape = RoundedCornerShape(100.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.02f, borderWidth = 2.5.dp)
                        .testTag("mal_sync_import_button")
                ) {
                    Text(
                        text = if (isBusy) "Importing..." else "Import",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 16.dp)
            ) {
                Text(
                    text = "Exports your My List with verified MyAnimeList IDs to XML, JSON, or shareable URLs.",
                    fontSize = 14.sp,
                    color = AniLabTextSecondary,
                    lineHeight = 20.sp
                )
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = "Export format",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf("TEXT", "XML", "JSON").forEach { fmt ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.05f, borderWidth = 2.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { exportFormat = fmt }
                                .padding(end = 10.dp)
                        ) {
                            RadioButton(
                                selected = exportFormat == fmt,
                                onClick = { exportFormat = fmt },
                                colors = RadioButtonDefaults.colors(selectedColor = AniLabRed),
                                modifier = Modifier.focusProperties { canFocus = !isTv }
                            )
                            Text(fmt, fontSize = 14.sp, color = Color.White)
                        }
                    }
                }

                if (exportedPreview != null) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Export Output",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = "Share",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = AniLabRed,
                            modifier = Modifier
                                .tvFocusGlow(shape = RoundedCornerShape(8.dp), focusedScale = 1.06f, borderWidth = 2.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(android.content.Intent.EXTRA_SUBJECT, "AniLab Watchlist Export ($exportFormat)")
                                        putExtra(android.content.Intent.EXTRA_TEXT, exportedPreview.orEmpty())
                                    }
                                    runCatching {
                                        context.startActivity(android.content.Intent.createChooser(shareIntent, "Share Watchlist Export"))
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = exportedPreview.orEmpty(),
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        color = AniLabTextSecondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(AniLabCard)
                            .padding(14.dp)
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))
                Button(
                    enabled = !isExporting,
                    onClick = {
                        if (onBuildMalExport != null) {
                            isExporting = true
                            onBuildMalExport.invoke(exportFormat) { res ->
                                isExporting = false
                                exportedPreview = res.getOrElse { err ->
                                    err.message ?: "Export failed."
                                }
                            }
                        } else {
                            exportedPreview = when (exportFormat) {
                                "JSON" -> watchlist.joinToString(prefix = "[\n", postfix = "\n]", separator = ",\n") {
                                    "  {\"id\": \"${it.animeId}\", \"title\": \"${it.title}\", \"status\": \"${it.status}\"}"
                                }
                                "XML" -> watchlist.joinToString(prefix = "<myanimelist>\n", postfix = "\n</myanimelist>", separator = "\n") {
                                    "  <anime><series_title>${it.title}</series_title><my_status>${it.status}</my_status></anime>"
                                }
                                else -> if (watchlist.isEmpty()) {
                                    "No titles currently in My List."
                                } else {
                                    watchlist.joinToString("\n") {
                                        "https://myanimelist.net/anime/${it.animeId} — ${it.title} (${it.status})"
                                    }
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AniLabRed, contentColor = Color.White),
                    shape = RoundedCornerShape(100.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.02f, borderWidth = 2.5.dp)
                ) {
                    Text(
                        text = if (isExporting) "Generating..." else "Export",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
fun GenresSubScreen(
    onGenreClick: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val isTv = LocalIsTv.current
    var searchQuery by remember { mutableStateOf("") }
    val allGenres = remember {
        com.example.data.remote.anilist.AniListMapper.dedupeGenres(
            com.example.data.remote.anilist.AniListMapper.DEFAULT_ANILIST_GENRES + listOf(
                "Boys Love",
                "Girls Love",
                "Gourmet",
                "Harem",
                "Historical",
                "Isekai",
                "Josei",
                "Martial Arts",
                "Military",
                "Music",
                "Parody",
                "Samurai",
                "School",
                "Seinen",
                "Shoujo",
                "Shounen",
                "Space",
                "Super Power",
                "Vampire"
            )
        )
    }
    val filteredGenres = remember(searchQuery, allGenres) {
        val q = searchQuery.trim()
        if (q.isEmpty()) allGenres else allGenres.filter { it.contains(q, ignoreCase = true) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("genres_settings_screen")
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
                    .focusProperties { canFocus = !isTv }
                    .testTag("genres_settings_back")
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_back),
                    contentDescription = "Back",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
            Text(
                text = "Genres",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                ),
                color = Color.White
            )
        }
        Surface(
            color = AniLabDialog,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, AniLabBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isTv) 28.dp else 16.dp, vertical = 6.dp)
                .tvFocusGlow(shape = RoundedCornerShape(12.dp), focusedScale = 1.01f, borderWidth = 2.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_search),
                    contentDescription = null,
                    tint = AniLabTextMuted,
                    modifier = Modifier.size(18.dp)
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Filter genres...",
                            color = AniLabTextMuted,
                            fontSize = 14.sp
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = Color.White,
                            fontSize = 14.sp
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        if (isTv) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 190.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                gridItems(filteredGenres) { genre ->
                    val slug = genre.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
                    Surface(
                        color = AniLabDialog,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(0.5.dp, AniLabBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusGlow(shape = RoundedCornerShape(12.dp), focusedScale = 1.04f, borderWidth = 2.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onGenreClick(genre) }
                            .testTag("settings_genre_$slug")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = genre,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp
                                ),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Image(
                                painter = painterResource(id = R.drawable.ic_arrow_right),
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                colorFilter = ColorFilter.tint(AniLabTextMuted)
                            )
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filteredGenres) { genre ->
                    val slug = genre.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
                    Surface(
                        color = AniLabDialog,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(0.5.dp, AniLabBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onGenreClick(genre) }
                            .testTag("settings_genre_$slug")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = genre,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 15.sp
                                ),
                                color = Color.White
                            )
                            Image(
                                painter = painterResource(id = R.drawable.ic_arrow_right),
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                colorFilter = ColorFilter.tint(AniLabTextMuted)
                            )
                        }
                    }
                }
            }
        }
    }
}
