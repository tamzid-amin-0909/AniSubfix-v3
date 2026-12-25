package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AnimeItem
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Rarity tiers ordered strictly from lowest to highest:
 * Common -> Rare -> Epic -> Legendary (Gold, e.g. 8.6/10) -> Platinum (top masterpiece tier).
 */
enum class ShuffleRarity(
    val title: String,
    val primaryColor: Color,
    val secondaryColor: Color,
    val badgeBg: Color,
    val glowColor: Color
) {
    COMMON(
        title = "Common",
        primaryColor = Color(0xFF4ADE80),
        secondaryColor = Color(0xFF16A34A),
        badgeBg = Color(0xE0082412),
        glowColor = Color(0xFF22C55E)
    ),
    RARE(
        title = "Rare",
        primaryColor = Color(0xFF38BDF8),
        secondaryColor = Color(0xFF0284C7),
        badgeBg = Color(0xE0061E2E),
        glowColor = Color(0xFF0EA5E9)
    ),
    EPIC(
        title = "Epic",
        primaryColor = Color(0xFFC084FC),
        secondaryColor = Color(0xFF9333EA),
        badgeBg = Color(0xE0200B33),
        glowColor = Color(0xFFA855F7)
    ),
    LEGENDARY(
        title = "Legendary",
        primaryColor = Color(0xFFFFD54F),
        secondaryColor = Color(0xFFFF8F00),
        badgeBg = Color(0xE0261A02),
        glowColor = Color(0xFFFFB300)
    ),
    PLATINUM(
        title = "Platinum",
        primaryColor = Color(0xFFE0F2FE),
        secondaryColor = Color(0xFF7DD3FC),
        badgeBg = Color(0xE00B202E),
        glowColor = Color(0xFFBAE6FD)
    );

    companion object {
        fun fromRating(rating: Double): ShuffleRarity = when {
            rating >= 9.0 -> PLATINUM
            rating >= 8.3 -> LEGENDARY
            rating >= 7.6 -> EPIC
            rating >= 6.8 -> RARE
            else -> COMMON
        }

        fun fromTitle(title: String?): ShuffleRarity? {
            if (title.isNullOrBlank()) return null
            val clean = title.trim()
            return entries.firstOrNull { it.title.equals(clean, ignoreCase = true) }
        }
    }
}

/**
 * Tracks the rarity preview title for an anime opened directly from Shuffle so DetailScreen
 * renders the matching rarity glow even if the user hasn't saved it to My List yet.
 */
object ShufflePreviewRegistry {
    @Volatile
    private var lastEntry: Pair<String, String>? = null

    fun markOpenedFromShuffle(animeId: String, rarityTitle: String) {
        lastEntry = animeId to rarityTitle
    }

    fun getForAnime(animeId: String): String? {
        return lastEntry?.takeIf { it.first == animeId }?.second
    }

    fun clearForAnime(animeId: String) {
        if (lastEntry?.first == animeId) lastEntry = null
    }
}

fun isSafeNonRxAnime(item: AnimeItem): Boolean {
    if (item.isAdult) return false
    if (item.ageRating.equals("Rx", ignoreCase = true)) return false
    if (item.genres.any { it.equals("Hentai", ignoreCase = true) }) return false
    return true
}

fun isSafeShuffleGenre(genre: String): Boolean {
    val clean = genre.trim()
    return clean.isNotEmpty() &&
        !clean.equals("All", ignoreCase = true) &&
        !clean.equals("Hentai", ignoreCase = true) &&
        !clean.equals("Rx", ignoreCase = true) &&
        !clean.equals("Adult", ignoreCase = true)
}

@Composable
fun RarityStarIcon(
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val outerR = size.minDimension / 2f
        val innerR = outerR * 0.46f
        val path = Path()
        for (i in 0 until 10) {
            val angle = (-90.0 + i * 36.0) * PI / 180.0
            val r = if (i % 2 == 0) outerR else innerR
            val x = cx + (r * cos(angle)).toFloat()
            val y = cy + (r * sin(angle)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path = path, color = color)
    }
}

@Composable
fun RarityBadgePill(
    rarity: ShuffleRarity,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val shape = RoundedCornerShape(100.dp)
    val borderBrush = Brush.horizontalGradient(listOf(rarity.primaryColor, rarity.secondaryColor))
    Row(
        modifier = modifier
            .clip(shape)
            .background(rarity.badgeBg)
            .border(width = if (compact) 1.dp else 1.5.dp, brush = borderBrush, shape = shape)
            .padding(
                horizontal = if (compact) 8.dp else 14.dp,
                vertical = if (compact) 3.dp else 6.dp
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp)
    ) {
        RarityStarIcon(
            color = rarity.primaryColor,
            modifier = Modifier.size(if (compact) 11.dp else 15.dp)
        )
        Text(
            text = rarity.title,
            color = rarity.primaryColor,
            fontSize = if (compact) 10.sp else 14.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = if (compact) 0.2.sp else 0.4.sp,
            maxLines = 1
        )
    }
}

fun ShuffleRarity.cardBorderBrush(): Brush = Brush.linearGradient(
    colors = listOf(primaryColor, secondaryColor, primaryColor),
    start = Offset.Zero,
    end = Offset(600f, 900f)
)
