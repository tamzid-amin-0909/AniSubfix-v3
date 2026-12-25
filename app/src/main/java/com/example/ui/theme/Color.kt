package com.example.ui.theme

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color

// Reactive theme toggle: false = original AniLab gray (#181A20), true = pure black (#000000)
internal val aniLabPureBlackState = mutableStateOf(false)

// Exact AniLab color tokens extracted from Anilab.zip resources.arsc (with OLED pure black switch)
val AniLabObsidian: Color
    get() = if (aniLabPureBlackState.value) Color.Black else Color(0xFF121318)      // color_background_app
val AniLabSurface: Color
    get() = if (aniLabPureBlackState.value) Color.Black else Color(0xFF181A20)       // colorPrimary
val AniLabBottomMenu: Color
    get() = if (aniLabPureBlackState.value) Color(0xE6000000) else Color(0xD9181A20) // colorBottomMenu (85% alpha)
val AniLabFloatingBar: Color
    get() = if (aniLabPureBlackState.value) Color(0xFF0A0A0A) else Color(0xFF0D0E11) // colorFloatingLayout
val AniLabCard: Color
    get() = if (aniLabPureBlackState.value) Color(0xFF101012) else Color(0xFF1F222A) // colorButtonOutline / search input
val AniLabCardElevated: Color
    get() = if (aniLabPureBlackState.value) Color(0xFF18181B) else Color(0xFF272A33) // colorButtonInactive
val AniLabChipInactive: Color
    get() = AniLabCardElevated
val AniLabButtonGray: Color
    get() = if (aniLabPureBlackState.value) Color(0xFF1C1C1F) else Color(0xFF2B2D37) // colorSecondary / GrayButton
val AniLabDialog: Color
    get() = if (aniLabPureBlackState.value) Color(0xFF121215) else Color(0xFF2B2F3A) // colorDialog
val AniLabBorder: Color
    get() = if (aniLabPureBlackState.value) Color(0xFF222226) else Color(0xFF292B34) // colorStroke
val AniLabBorderSubtle: Color
    get() = if (aniLabPureBlackState.value) Color(0xFF1A1A1E) else Color(0xFF272732) // colorBorder
val AniLabAvatarBg: Color
    get() = if (aniLabPureBlackState.value) Color(0xFF111114) else Color(0xFF20222B) // color_background_my_profile

val AniLabRed = Color(0xFFD9232E)           // colorRed / colorAccent
val AniLabRedOpacity = Color(0x33D9232E)    // colorRedOpacity
val AniLabRedDark = Color(0xFFCA1D1D)       // colorDanger
val AniLabCoral = AniLabRed
val AniLabCoralBright = Color(0xFFFF4B55)
val AniLabCoralDark = AniLabRedDark

val AniLabFiller = Color(0xFF5A613A)        // colorFiller
val AniLabTag = Color(0xCC121318)           // colorTag
val AniLabAmber = Color(0xFFFFB800)
val AniLabCyan = Color(0xFF22D3EE)
val AniLabEmerald = Color(0xFF10B981)
val AniLabRose = AniLabRed

val AniLabTextPrimary = Color(0xFFFFFFFF)   // white
val AniLabTextBody = Color(0xFFD4D3DC)      // colorText
val AniLabTextSecondary = Color(0xFF898E9A) // colorTitle
val AniLabTextMuted = Color(0xFF9E9E9E)     // colorHint
val AniLabTextGray = Color(0xFF616161)      // colorTextGray
