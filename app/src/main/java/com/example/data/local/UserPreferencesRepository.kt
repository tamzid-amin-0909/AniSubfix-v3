package com.example.data.local

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AudioType
import com.example.data.model.ServerMode
import com.example.data.model.VideoQuality
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "anilab_prefs")

enum class BitmapMode(val label: String, val tag: String) {
    AUTO_HARDWARE("Auto (Hardware)", "hw"),
    RGB_565("RGB_565 (Low RAM)", "565"),
    ARGB_8888("Software ARGB_8888", "8888")
}

enum class PosterQualityPreset(val label: String, val scaleFactor: Float, val tag: String) {
    FAST_LOW_RAM("Fast (165×220)", 0.73f, "low"),
    STANDARD("Standard (225×300)", 1.0f, "std"),
    SHARP("Sharp (300×400)", 1.33f, "hi"),
    ORIGINAL("Original Image", 0f, "orig")
}

enum class RelatedLayoutMode(val label: String) {
    SLIDER("Slider"),
    GRID_2("2 Grids"),
    GRID_3("3 Grids")
}

enum class CardLayerMode(val label: String, val tag: String) {
    AUTO("Standard", "auto"),
    HARDWARE_LAYER("GPU Layer Cache", "gpu")
}

enum class ScreenTransitionStyle(val label: String, val tag: String) {
    SLIDE_AND_FADE("Slide + Fade", "slide"),
    FADE_ONLY("Fade Only", "fade"),
    NONE("Instant", "none")
}

enum class MorphStyle(
    val label: String,
    val tag: String,
    val modeIndex: Int,
    val subtitle: String
) {
    OFF("Off", "off", 0, "No morphing — crisp instant switches"),
    LOVE_HEART("Love Heart", "love", 1, "Expanding glowing heart melt"),
    LIQUID_WAVE("Liquid Wave", "liquid", 2, "Fluid sine wave displacement"),
    LAVA_FLOW("Lava Flow", "lava", 3, "Molten rising lava blobs"),
    WATER_RIPPLE("Water Ripple", "ripple", 4, "Concentric pond ripples"),
    VORTEX_SWIRL("Vortex Swirl", "swirl", 5, "Twisting whirlpool pull"),
    LIQUID_GLASS("Liquid Glass", "glass", 6, "Refracted prismatic glass"),
    INK_BLEED("Ink Bleed", "ink", 7, "Watercolor ink bloom"),
    PIXEL_MELT("Pixel Melt", "pixel", 8, "Dissolving mosaic blocks"),
    WAVE_CURTAIN("Wave Curtain", "curtain", 9, "Parting liquid ribbons"),
    RADIAL_BLOOM("Radial Bloom", "bloom", 10, "Petal-lobed iris burst"),
    HEAT_HAZE("Heat Haze", "heat", 11, "Rising mirage shimmer"),
    GLITCH_WAVE("Glitch Wave", "glitch", 12, "RGB scanline wave slice"),
    DIAMOND_MORPH("Diamond Morph", "diamond", 13, "Expanding diamond prism"),
    SPIRAL_WIPE("Spiral Wipe", "spiral", 14, "Curled spiral sweep"),
    BUBBLE_RISE("Bubble Rise", "bubbles", 15, "Merging floating bubbles"),
    WIND_DRIFT("Wind Drift", "wind", 16, "Silky horizontal breeze"),
    STARBURST("Starburst", "star", 17, "Five-point radiant star"),
    CHECKER_MELT("Checker Melt", "checker", 18, "Undulating liquid tiles"),
    MELTING_DRIP("Melting Drip", "drip", 19, "Paint drips sliding down"),
    PORTAL_ZOOM("Portal Zoom", "portal", 20, "Curved radial lens pull");

    companion object {
        const val DEFAULT_INTENSITY = 0f
        const val MIN_INTENSITY = 0f
        const val MAX_INTENSITY = 1.6f
        const val DEFAULT_DURATION_MS = 320
        const val MIN_DURATION_MS = 180
        const val MAX_DURATION_MS = 1200

        val activeStyles: List<MorphStyle> get() = entries.filter { it != OFF }
    }
}

enum class MorphPage(
    val label: String,
    val tag: String
) {
    HOME("Home", "home"),
    SCHEDULE("Schedule", "schedule"),
    MY_LIST("My List", "my_list"),
    PROFILE("Profile", "profile"),
    SEARCH("Search", "search"),
    EXPLORE("Explore & Genres", "explore"),
    DETAILS("Details", "details"),
    DETAIL_POSTERS("Detail Posters", "detail_posters"),
    NOTIFICATIONS("Notifications", "notifications");

    companion object {
        fun fromRoute(route: String?): MorphPage? {
            if (route.isNullOrBlank()) return null
            return when {
                route == "home" -> HOME
                route == "schedule" -> SCHEDULE
                route == "my_list" -> MY_LIST
                route == "profile" -> PROFILE
                route == "search" -> SEARCH
                route == "filter" || route.startsWith("explore") || route.startsWith("category") -> EXPLORE
                route.startsWith("detail") -> DETAILS
                route == "notifications" -> NOTIFICATIONS
                else -> null
            }
        }

        fun isEnabledForTransition(
            fromRoute: String?,
            toRoute: String?,
            disabledPages: Set<String>
        ): Boolean {
            val fromPage = fromRoute?.let(::fromRoute)
            val toPage = toRoute?.let(::fromRoute)
            // Keep Details -> Home completely normal with no morph animation.
            if (fromPage == DETAILS && toPage == HOME) return false
            if (disabledPages.isEmpty()) return true
            if (fromPage != null && fromPage.tag in disabledPages) return false
            if (toPage != null && toPage.tag in disabledPages) return false
            return true
        }
    }
}

enum class BottomChromeAnimStyle(val label: String, val tag: String) {
    SLIDE_AND_FADE("Slide + Fade", "slide"),
    FADE_ONLY("Fade Only", "fade"),
    NONE("Instant", "none")
}

enum class PerformancePreset(val label: String) {
    RECOMMENDED("Recommended Smooth"),
    ULTRA_LITE("Ultra-Lite Zero Lag"),
    FULL_MOTION("Full Motion")
}

enum class CatalogSource(val label: String, val subtitle: String) {
    MAL("MyAnimeList", "Uses official MyAnimeList API v2"),
    ANILIST("AniList", "Uses AniList GraphQL API"),
    MIXED("Mixed", "Combines both MyAnimeList & AniList catalogs")
}

@Immutable
data class UserPreferences(
    val defaultAudioType: AudioType = AudioType.SUB,
    val defaultQuality: VideoQuality = VideoQuality.P1080,
    val autoPlayNext: Boolean = true,
    val skipIntroEnabled: Boolean = true,
    val serverMode: ServerMode = ServerMode.NORMAL,
    val isSignedIn: Boolean = false,
    val displayName: String = "Demo",
    val email: String = "demo@anilab.app",
    val avatarIndex: Int = 0,
    val rememberMe: Boolean = true,
    val subtitleSizeSp: Int = 22,
    val subtitleStyleIndex: Int = 0,
    val subtitleColorIndex: Int = 0,
    val subtitleBottomDp: Int = 18,
    val subtitleShadowRadius: Float = 3.2f,
    val subtitleBgOpacity: Int = 38,
    val useTestApi: Boolean = false,
    val customSkipIntroEnabled: Boolean = false,
    val customSkipIntroSeconds: Int = 85,
    val customSkipOutroEnabled: Boolean = false,
    val customSkipOutroSeconds: Int = 90,
    val overrideServerSkip: Boolean = false,
    val searchThreeColumnGrid: Boolean = false,
    val reduceAnimations: Boolean = false,
    val loggingEnabled: Boolean = false,
    val hasCompletedOnboarding: Boolean = false,
    val lastAnnouncementDate: String = "",
    val bitmapMode: BitmapMode = BitmapMode.AUTO_HARDWARE,
    val posterQualityPreset: PosterQualityPreset = PosterQualityPreset.ORIGINAL,
    val cardLayerMode: CardLayerMode = CardLayerMode.AUTO,
    val screenTransitionStyle: ScreenTransitionStyle = ScreenTransitionStyle.SLIDE_AND_FADE,
    val morphStyle: MorphStyle = MorphStyle.OFF,
    val morphIntensity: Float = MorphStyle.DEFAULT_INTENSITY,
    val morphDurationMs: Int = MorphStyle.DEFAULT_DURATION_MS,
    val morphEdgeGlowEnabled: Boolean = false,
    val morphDisabledPages: Set<String> = emptySet(),
    val bottomChromeAnimStyle: BottomChromeAnimStyle = BottomChromeAnimStyle.SLIDE_AND_FADE,
    val heroAutoSlideEnabled: Boolean = true,
    val paceImagesDuringScroll: Boolean = true,
    val imageCrossfadeEnabled: Boolean = true,
    val imageDecodeConcurrency: Int = 1,
    val anilistAccessToken: String = "",
    val anilistUserId: Int = 0,
    val anilistUsername: String = "",
    val malUsername: String = "",
    val malAccessToken: String = "",
    val showAdultServers: Boolean = true,
    val onlyEnglishAndJapaneseSubs: Boolean = true,
    val showOnlyReadyOrEmbedServers: Boolean = true,
    val catalogSource: CatalogSource = CatalogSource.MIXED,
    val preferredDubLanguage: String = "English",
    val relatedLayoutMode: RelatedLayoutMode = RelatedLayoutMode.SLIDER,
    val relatedLayoutUserSet: Boolean = false,
    val usePureBlackBackground: Boolean = false,
    val homeCardScale: Float = 1.0f,
    val showRatingBadge: Boolean = true,
    val showHdBadge: Boolean = true,
    val showHomeCardTitle: Boolean = false,
    val showDetailTitleArt: Boolean = false,
    val detailTitleArtUserSet: Boolean = false,
    val showEpisodeImages: Boolean = false,
    val episodeImagesUserSet: Boolean = false,
    val summonRarityTitles: Map<String, String> = emptyMap(),
    val commentsBackendUrl: String = DEFAULT_COMMENTS_BACKEND_URL,
    val commentUserId: String = "",
    val commentAvatarUrl: String = "",
    val commentAvatarName: String = ""
) {
    companion object {
        const val MIN_HOME_CARD_SCALE = 0.75f
        const val MAX_HOME_CARD_SCALE = 1.35f
        const val DEFAULT_HOME_CARD_SCALE = 1.0f
        const val DEFAULT_COMMENTS_BACKEND_URL = "https://anilabcomments.teambd144.workers.dev"
    }
}

object ProfileNameValidator {
    const val MAX_LENGTH = 13
    private val VALID_REGEX = Regex("^[A-Za-z0-9-]{1,$MAX_LENGTH}$")

    fun sanitizeInput(raw: String): String =
        raw.filter { (it in 'A'..'Z') || (it in 'a'..'z') || (it in '0'..'9') || it == '-' }
            .take(MAX_LENGTH)

    fun isValid(raw: String): Boolean = VALID_REGEX.matches(raw.trim())

    fun validationError(raw: String): String? {
        val clean = sanitizeInput(raw)
        return when {
            clean.isBlank() -> "Enter a valid name (A-Z, a-z, 0-9, -)."
            clean.equals("Demo", ignoreCase = true) -> "Please choose your own name (not Demo)."
            com.example.data.remote.comments.ReservedNameFilter.isReserved(clean) ->
                "Names like Admin, Owner, Mod, or Staff are reserved."
            com.example.data.remote.comments.ProfanityFilter.containsProfanity(clean) ->
                "Inappropriate words are not allowed in username."
            else -> null
        }
    }
}

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val DEFAULT_AUDIO = stringPreferencesKey("default_audio")
        val DEFAULT_QUALITY = stringPreferencesKey("default_quality")
        val AUTO_PLAY_NEXT = booleanPreferencesKey("auto_play_next")
        val SKIP_INTRO = booleanPreferencesKey("skip_intro")
        val SERVER_MODE = stringPreferencesKey("server_mode")
        val IS_SIGNED_IN = booleanPreferencesKey("is_signed_in")
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val EMAIL = stringPreferencesKey("email")
        val AVATAR_INDEX = intPreferencesKey("avatar_index")
        val REMEMBER_ME = booleanPreferencesKey("remember_me")
        val SUB_SIZE_SP = intPreferencesKey("sub_size_sp")
        val SUB_STYLE_IDX = intPreferencesKey("sub_style_idx")
        val SUB_COLOR_IDX = intPreferencesKey("sub_color_idx")
        val SUB_BOTTOM_DP = intPreferencesKey("sub_bottom_dp")
        val SUB_SHADOW_RADIUS = floatPreferencesKey("sub_shadow_radius")
        val SUB_BG_OPACITY = intPreferencesKey("sub_bg_opacity")
        val USE_TEST_API = booleanPreferencesKey("use_test_api")
        val CUSTOM_SKIP_INTRO_ENABLED = booleanPreferencesKey("custom_skip_intro_enabled")
        val CUSTOM_SKIP_INTRO_SECONDS = intPreferencesKey("custom_skip_intro_seconds")
        val CUSTOM_SKIP_OUTRO_ENABLED = booleanPreferencesKey("custom_skip_outro_enabled")
        val CUSTOM_SKIP_OUTRO_SECONDS = intPreferencesKey("custom_skip_outro_seconds")
        val OVERRIDE_SERVER_SKIP = booleanPreferencesKey("override_server_skip")
        val SEARCH_THREE_COLUMN_GRID = booleanPreferencesKey("search_three_column_grid")
        val REDUCE_ANIMATIONS = booleanPreferencesKey("reduce_animations")
        val LOGGING_ENABLED = booleanPreferencesKey("logging_enabled")
        val HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
        val LAST_ANNOUNCEMENT_DATE = stringPreferencesKey("last_announcement_date")
        val BITMAP_MODE = stringPreferencesKey("perf_bitmap_mode")
        val POSTER_QUALITY_PRESET = stringPreferencesKey("perf_poster_quality")
        val CARD_LAYER_MODE = stringPreferencesKey("perf_card_layer_mode")
        val SCREEN_TRANSITION_STYLE = stringPreferencesKey("perf_screen_transition_style")
        val MORPH_STYLE = stringPreferencesKey("perf_morph_style")
        val MORPH_INTENSITY = floatPreferencesKey("perf_morph_intensity")
        val MORPH_DURATION_MS = intPreferencesKey("perf_morph_duration_ms")
        val MORPH_EDGE_GLOW_ENABLED = booleanPreferencesKey("perf_morph_edge_glow")
        val MORPH_DISABLED_PAGES = stringPreferencesKey("perf_morph_disabled_pages")
        val BOTTOM_CHROME_ANIM_STYLE = stringPreferencesKey("perf_bottom_chrome_anim_style")
        val HERO_AUTO_SLIDE_ENABLED = booleanPreferencesKey("perf_hero_auto_slide")
        val PACE_IMAGES_DURING_SCROLL = booleanPreferencesKey("perf_pace_images_scroll")
        val IMAGE_CROSSFADE_ENABLED = booleanPreferencesKey("perf_image_crossfade")
        val IMAGE_DECODE_CONCURRENCY = intPreferencesKey("perf_image_decode_concurrency")
        val ANILIST_ACCESS_TOKEN = stringPreferencesKey("anilist_access_token")
        val ANILIST_USER_ID = intPreferencesKey("anilist_user_id")
        val ANILIST_USERNAME = stringPreferencesKey("anilist_username")
        val MAL_USERNAME = stringPreferencesKey("mal_username")
        val MAL_ACCESS_TOKEN = stringPreferencesKey("mal_access_token")
        val SHOW_ADULT_SERVERS = booleanPreferencesKey("show_adult_servers")
        val ONLY_EN_JA_SUBS = booleanPreferencesKey("only_en_ja_subs")
        val SHOW_ONLY_READY_OR_EMBED_SERVERS = booleanPreferencesKey("show_only_ready_or_embed_servers")
        val CATALOG_SOURCE = stringPreferencesKey("catalog_source")
        val PREFERRED_DUB_LANGUAGE = stringPreferencesKey("preferred_dub_language")
        val RELATED_LAYOUT_MODE = stringPreferencesKey("related_layout_mode")
        val RELATED_LAYOUT_USER_SET = booleanPreferencesKey("related_layout_user_set")
        val USE_PURE_BLACK_BG = booleanPreferencesKey("use_pure_black_background")
        val HOME_CARD_SCALE = floatPreferencesKey("home_card_scale")
        val SHOW_RATING_BADGE = booleanPreferencesKey("show_rating_badge")
        val SHOW_HD_BADGE = booleanPreferencesKey("show_hd_badge")
        val SHOW_HOME_CARD_TITLE = booleanPreferencesKey("show_home_card_title")
        val SHOW_DETAIL_TITLE_ART = booleanPreferencesKey("show_detail_title_art")
        val DETAIL_TITLE_ART_USER_SET = booleanPreferencesKey("detail_title_art_user_set")
        val SHOW_EPISODE_IMAGES = booleanPreferencesKey("show_episode_images")
        val EPISODE_IMAGES_USER_SET = booleanPreferencesKey("episode_images_user_set")
        val SUMMON_RARITY_TITLES = stringPreferencesKey("summon_rarity_titles")
        val MIGRATED_MIXED_V119 = booleanPreferencesKey("migrated_mixed_v119")
        val MIGRATED_DECODE_THREAD_1 = booleanPreferencesKey("migrated_decode_thread_1")
        val COMMENTS_BACKEND_URL = stringPreferencesKey("comments_backend_url")
        val COMMENT_USER_ID = stringPreferencesKey("comment_user_id")
        val COMMENT_AVATAR_URL = stringPreferencesKey("comment_avatar_url")
        val COMMENT_AVATAR_NAME = stringPreferencesKey("comment_avatar_name")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        val rawEmail = prefs[Keys.EMAIL].orEmpty()
        val cleanEmail = if (rawEmail.isBlank() || rawEmail.contains("anilab.to", ignoreCase = true)) {
            "demo@anilab.app"
        } else {
            rawEmail
        }
        val rawName = prefs[Keys.DISPLAY_NAME].orEmpty()
        val cleanName = if (rawName.isBlank() || rawName.equals("AniLab Member", ignoreCase = true)) {
            "Demo"
        } else {
            rawName
        }
        UserPreferences(
            defaultAudioType = prefs[Keys.DEFAULT_AUDIO]?.let {
                runCatching { AudioType.valueOf(it) }.getOrNull()
            } ?: AudioType.SUB,
            defaultQuality = prefs[Keys.DEFAULT_QUALITY]?.let {
                runCatching { VideoQuality.valueOf(it) }.getOrNull()
            } ?: VideoQuality.P1080,
            autoPlayNext = prefs[Keys.AUTO_PLAY_NEXT] ?: true,
            skipIntroEnabled = prefs[Keys.SKIP_INTRO] ?: true,
            serverMode = prefs[Keys.SERVER_MODE]?.let {
                runCatching { ServerMode.valueOf(it) }.getOrNull()
            } ?: ServerMode.NORMAL,
            isSignedIn = prefs[Keys.IS_SIGNED_IN] ?: false,
            displayName = cleanName,
            email = cleanEmail,
            avatarIndex = prefs[Keys.AVATAR_INDEX] ?: 0,
            rememberMe = prefs[Keys.REMEMBER_ME] ?: true,
            subtitleSizeSp = prefs[Keys.SUB_SIZE_SP] ?: 22,
            subtitleStyleIndex = prefs[Keys.SUB_STYLE_IDX] ?: 0,
            subtitleColorIndex = prefs[Keys.SUB_COLOR_IDX] ?: 0,
            subtitleBottomDp = prefs[Keys.SUB_BOTTOM_DP] ?: 18,
            subtitleShadowRadius = prefs[Keys.SUB_SHADOW_RADIUS] ?: 3.2f,
            subtitleBgOpacity = prefs[Keys.SUB_BG_OPACITY] ?: 38,
            useTestApi = prefs[Keys.USE_TEST_API] ?: false,
            customSkipIntroEnabled = prefs[Keys.CUSTOM_SKIP_INTRO_ENABLED] ?: false,
            customSkipIntroSeconds = (prefs[Keys.CUSTOM_SKIP_INTRO_SECONDS] ?: 85).coerceIn(10, 600),
            customSkipOutroEnabled = prefs[Keys.CUSTOM_SKIP_OUTRO_ENABLED] ?: false,
            customSkipOutroSeconds = (prefs[Keys.CUSTOM_SKIP_OUTRO_SECONDS] ?: 90).coerceIn(10, 600),
            overrideServerSkip = prefs[Keys.OVERRIDE_SERVER_SKIP] ?: false,
            searchThreeColumnGrid = prefs[Keys.SEARCH_THREE_COLUMN_GRID] ?: false,
            reduceAnimations = prefs[Keys.REDUCE_ANIMATIONS] ?: false,
            loggingEnabled = prefs[Keys.LOGGING_ENABLED] ?: false,
            hasCompletedOnboarding = prefs[Keys.HAS_COMPLETED_ONBOARDING] ?: false,
            lastAnnouncementDate = prefs[Keys.LAST_ANNOUNCEMENT_DATE] ?: "",
            bitmapMode = prefs[Keys.BITMAP_MODE]?.let {
                runCatching { BitmapMode.valueOf(it) }.getOrNull()
            } ?: BitmapMode.AUTO_HARDWARE,
            posterQualityPreset = prefs[Keys.POSTER_QUALITY_PRESET]?.let {
                runCatching { PosterQualityPreset.valueOf(it) }.getOrNull()
            } ?: PosterQualityPreset.ORIGINAL,
            cardLayerMode = prefs[Keys.CARD_LAYER_MODE]?.let {
                runCatching { CardLayerMode.valueOf(it) }.getOrNull()
            } ?: CardLayerMode.AUTO,
            screenTransitionStyle = prefs[Keys.SCREEN_TRANSITION_STYLE]?.let {
                runCatching { ScreenTransitionStyle.valueOf(it) }.getOrNull()
            } ?: ScreenTransitionStyle.SLIDE_AND_FADE,
            morphStyle = prefs[Keys.MORPH_STYLE]?.let {
                runCatching { MorphStyle.valueOf(it) }.getOrNull()
            } ?: MorphStyle.OFF,
            morphIntensity = (prefs[Keys.MORPH_INTENSITY] ?: MorphStyle.DEFAULT_INTENSITY)
                .coerceIn(MorphStyle.MIN_INTENSITY, MorphStyle.MAX_INTENSITY),
            morphDurationMs = (prefs[Keys.MORPH_DURATION_MS] ?: MorphStyle.DEFAULT_DURATION_MS)
                .coerceIn(MorphStyle.MIN_DURATION_MS, MorphStyle.MAX_DURATION_MS),
            morphEdgeGlowEnabled = prefs[Keys.MORPH_EDGE_GLOW_ENABLED] ?: false,
            morphDisabledPages = prefs[Keys.MORPH_DISABLED_PAGES]
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toSet()
                ?: emptySet(),
            bottomChromeAnimStyle = prefs[Keys.BOTTOM_CHROME_ANIM_STYLE]?.let {
                runCatching { BottomChromeAnimStyle.valueOf(it) }.getOrNull()
            } ?: BottomChromeAnimStyle.SLIDE_AND_FADE,
            heroAutoSlideEnabled = prefs[Keys.HERO_AUTO_SLIDE_ENABLED] ?: true,
            paceImagesDuringScroll = prefs[Keys.PACE_IMAGES_DURING_SCROLL] ?: true,
            imageCrossfadeEnabled = prefs[Keys.IMAGE_CROSSFADE_ENABLED] ?: true,
            imageDecodeConcurrency = if (prefs[Keys.MIGRATED_DECODE_THREAD_1] != true) {
                1
            } else {
                (prefs[Keys.IMAGE_DECODE_CONCURRENCY] ?: 1).coerceIn(1, 3)
            },
            anilistAccessToken = prefs[Keys.ANILIST_ACCESS_TOKEN].orEmpty(),
            anilistUserId = prefs[Keys.ANILIST_USER_ID] ?: 0,
            anilistUsername = prefs[Keys.ANILIST_USERNAME].orEmpty(),
            malUsername = prefs[Keys.MAL_USERNAME].orEmpty(),
            malAccessToken = prefs[Keys.MAL_ACCESS_TOKEN].orEmpty(),
            showAdultServers = true,
            onlyEnglishAndJapaneseSubs = prefs[Keys.ONLY_EN_JA_SUBS] ?: true,
            showOnlyReadyOrEmbedServers = prefs[Keys.SHOW_ONLY_READY_OR_EMBED_SERVERS] ?: true,
            catalogSource = if (prefs[Keys.MIGRATED_MIXED_V119] != true) {
                CatalogSource.MIXED
            } else {
                prefs[Keys.CATALOG_SOURCE]?.let { raw ->
                    when (raw.uppercase()) {
                        "JIKAN", "MAL" -> CatalogSource.MAL
                        else -> runCatching { CatalogSource.valueOf(raw) }.getOrNull()
                    }
                } ?: CatalogSource.MIXED
            },
            preferredDubLanguage = prefs[Keys.PREFERRED_DUB_LANGUAGE]?.trim()?.takeIf { it.isNotEmpty() } ?: "English",
            relatedLayoutMode = prefs[Keys.RELATED_LAYOUT_MODE]?.let {
                runCatching { RelatedLayoutMode.valueOf(it) }.getOrNull()
            } ?: RelatedLayoutMode.SLIDER,
            relatedLayoutUserSet = run {
                val existing = prefs[Keys.RELATED_LAYOUT_MODE]?.let {
                    runCatching { RelatedLayoutMode.valueOf(it) }.getOrNull()
                }
                prefs[Keys.RELATED_LAYOUT_USER_SET]
                    ?: (existing != null && existing != RelatedLayoutMode.SLIDER)
            },
            usePureBlackBackground = prefs[Keys.USE_PURE_BLACK_BG] ?: false,
            homeCardScale = (prefs[Keys.HOME_CARD_SCALE] ?: UserPreferences.DEFAULT_HOME_CARD_SCALE)
                .coerceIn(UserPreferences.MIN_HOME_CARD_SCALE, UserPreferences.MAX_HOME_CARD_SCALE),
            showRatingBadge = prefs[Keys.SHOW_RATING_BADGE] ?: true,
            showHdBadge = prefs[Keys.SHOW_HD_BADGE] ?: true,
            showHomeCardTitle = prefs[Keys.SHOW_HOME_CARD_TITLE] ?: false,
            showDetailTitleArt = prefs[Keys.SHOW_DETAIL_TITLE_ART]
                ?: com.example.util.TvUtils.isAndroidTv(context),
            detailTitleArtUserSet = prefs[Keys.DETAIL_TITLE_ART_USER_SET] ?: false,
            showEpisodeImages = prefs[Keys.SHOW_EPISODE_IMAGES]
                ?: com.example.util.TvUtils.isAndroidTv(context),
            episodeImagesUserSet = prefs[Keys.EPISODE_IMAGES_USER_SET] ?: false,
            summonRarityTitles = parseSummonRarities(prefs[Keys.SUMMON_RARITY_TITLES]),
            commentsBackendUrl = prefs[Keys.COMMENTS_BACKEND_URL]?.trim()
                ?.takeIf { it.startsWith("https://", ignoreCase = true) }
                ?: UserPreferences.DEFAULT_COMMENTS_BACKEND_URL,
            commentUserId = prefs[Keys.COMMENT_USER_ID].orEmpty().trim(),
            commentAvatarUrl = prefs[Keys.COMMENT_AVATAR_URL].orEmpty().trim(),
            commentAvatarName = prefs[Keys.COMMENT_AVATAR_NAME].orEmpty().trim()
        )
    }

    private fun parseSummonRarities(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        raw.split('|').forEach { entry ->
            val idx = entry.indexOf('=')
            if (idx > 0 && idx < entry.lastIndex) {
                val id = entry.substring(0, idx).trim()
                val title = entry.substring(idx + 1).trim()
                if (id.isNotEmpty() && title.isNotEmpty()) {
                    map[id] = title
                }
            }
        }
        return map
    }

    private fun serializeSummonRarities(map: Map<String, String>): String {
        return map.entries.joinToString("|") { (k, v) ->
            "${k.replace("|", "").replace("=", "")}=${v.replace("|", "").replace("=", "")}"
        }
    }

    suspend fun setDefaultAudio(audioType: AudioType) {
        context.dataStore.edit { it[Keys.DEFAULT_AUDIO] = audioType.name }
    }

    suspend fun setDefaultQuality(quality: VideoQuality) {
        context.dataStore.edit { it[Keys.DEFAULT_QUALITY] = quality.name }
    }

    suspend fun setAutoPlayNext(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_PLAY_NEXT] = enabled }
    }

    suspend fun setSkipIntro(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SKIP_INTRO] = enabled }
    }

    suspend fun setServerMode(mode: ServerMode) {
        context.dataStore.edit { it[Keys.SERVER_MODE] = mode.name }
    }

    suspend fun setSignedIn(signedIn: Boolean, displayName: String? = null, email: String? = null) {
        context.dataStore.edit { prefs ->
            prefs[Keys.IS_SIGNED_IN] = signedIn
            val sanitized = displayName?.let(ProfileNameValidator::sanitizeInput).orEmpty()
            if (sanitized.isNotBlank() &&
                !com.example.data.remote.comments.ProfanityFilter.containsProfanity(sanitized) &&
                !com.example.data.remote.comments.ReservedNameFilter.isReserved(sanitized)
            ) {
                prefs[Keys.DISPLAY_NAME] = sanitized
            } else if (signedIn && prefs[Keys.DISPLAY_NAME].isNullOrBlank()) {
                prefs[Keys.DISPLAY_NAME] = "Demo"
            }
            if (!email.isNullOrBlank()) prefs[Keys.EMAIL] = email.trim()
        }
    }

    suspend fun updateProfile(displayName: String, avatarIndex: Int) {
        val sanitized = ProfileNameValidator.sanitizeInput(displayName)
        context.dataStore.edit { prefs ->
            if (ProfileNameValidator.validationError(sanitized) == null) {
                prefs[Keys.DISPLAY_NAME] = sanitized
            }
            prefs[Keys.AVATAR_INDEX] = avatarIndex
        }
    }

    suspend fun setDisplayName(displayName: String) {
        val sanitized = ProfileNameValidator.sanitizeInput(displayName)
        if (ProfileNameValidator.validationError(sanitized) != null) return
        context.dataStore.edit { prefs ->
            prefs[Keys.DISPLAY_NAME] = sanitized
        }
    }

    suspend fun setRememberMe(enabled: Boolean) {
        context.dataStore.edit { it[Keys.REMEMBER_ME] = enabled }
    }

    suspend fun saveSubtitleSettings(
        sizeSp: Int,
        styleIndex: Int,
        colorIndex: Int,
        bottomDp: Int,
        shadowRadius: Float,
        bgOpacity: Int
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SUB_SIZE_SP] = sizeSp.coerceIn(8, 40)
            prefs[Keys.SUB_STYLE_IDX] = styleIndex.coerceIn(0, 4)
            prefs[Keys.SUB_COLOR_IDX] = colorIndex.coerceIn(0, 7)
            prefs[Keys.SUB_BOTTOM_DP] = bottomDp.coerceIn(0, 428)
            prefs[Keys.SUB_SHADOW_RADIUS] = shadowRadius.coerceIn(0f, 32f)
            prefs[Keys.SUB_BG_OPACITY] = bgOpacity.coerceIn(0, 255)
        }
    }

    suspend fun setUseTestApi(enabled: Boolean) {
        context.dataStore.edit { it[Keys.USE_TEST_API] = enabled }
    }

    suspend fun setCustomSkipIntro(enabled: Boolean, seconds: Int? = null) {
        context.dataStore.edit { prefs ->
            prefs[Keys.CUSTOM_SKIP_INTRO_ENABLED] = enabled
            if (seconds != null) {
                prefs[Keys.CUSTOM_SKIP_INTRO_SECONDS] = seconds.coerceIn(10, 600)
            }
        }
    }

    suspend fun setCustomSkipOutro(enabled: Boolean, seconds: Int? = null) {
        context.dataStore.edit { prefs ->
            prefs[Keys.CUSTOM_SKIP_OUTRO_ENABLED] = enabled
            if (seconds != null) {
                prefs[Keys.CUSTOM_SKIP_OUTRO_SECONDS] = seconds.coerceIn(10, 600)
            }
        }
    }

    suspend fun setOverrideServerSkip(enabled: Boolean) {
        context.dataStore.edit { it[Keys.OVERRIDE_SERVER_SKIP] = enabled }
    }

    suspend fun setSearchThreeColumnGrid(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SEARCH_THREE_COLUMN_GRID] = enabled }
    }

    suspend fun setReduceAnimations(enabled: Boolean) {
        context.dataStore.edit { it[Keys.REDUCE_ANIMATIONS] = enabled }
    }

    suspend fun setLoggingEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.LOGGING_ENABLED] = enabled }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.dataStore.edit { it[Keys.HAS_COMPLETED_ONBOARDING] = completed }
    }

    suspend fun setLastAnnouncementDate(dateIso: String) {
        context.dataStore.edit { it[Keys.LAST_ANNOUNCEMENT_DATE] = dateIso }
    }

    suspend fun setBitmapMode(mode: BitmapMode) {
        context.dataStore.edit { it[Keys.BITMAP_MODE] = mode.name }
    }

    suspend fun setPosterQualityPreset(preset: PosterQualityPreset) {
        context.dataStore.edit { it[Keys.POSTER_QUALITY_PRESET] = preset.name }
    }

    suspend fun setCardLayerMode(mode: CardLayerMode) {
        context.dataStore.edit { it[Keys.CARD_LAYER_MODE] = mode.name }
    }

    suspend fun setScreenTransitionStyle(style: ScreenTransitionStyle) {
        context.dataStore.edit { it[Keys.SCREEN_TRANSITION_STYLE] = style.name }
    }

    suspend fun setMorphStyle(style: MorphStyle) {
        context.dataStore.edit { it[Keys.MORPH_STYLE] = style.name }
    }

    suspend fun setMorphIntensity(intensity: Float) {
        val clamped = intensity.coerceIn(MorphStyle.MIN_INTENSITY, MorphStyle.MAX_INTENSITY)
        context.dataStore.edit { it[Keys.MORPH_INTENSITY] = clamped }
    }

    suspend fun setMorphDurationMs(durationMs: Int) {
        val clamped = durationMs.coerceIn(MorphStyle.MIN_DURATION_MS, MorphStyle.MAX_DURATION_MS)
        context.dataStore.edit { it[Keys.MORPH_DURATION_MS] = clamped }
    }

    suspend fun setMorphEdgeGlowEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.MORPH_EDGE_GLOW_ENABLED] = enabled }
    }

    suspend fun setMorphPageEnabled(page: MorphPage, enabled: Boolean) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.MORPH_DISABLED_PAGES]
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toMutableSet()
                ?: mutableSetOf()
            if (enabled) {
                current.remove(page.tag)
            } else {
                current.add(page.tag)
            }
            prefs[Keys.MORPH_DISABLED_PAGES] = current.sorted().joinToString(",")
        }
    }

    suspend fun setBottomChromeAnimStyle(style: BottomChromeAnimStyle) {
        context.dataStore.edit { it[Keys.BOTTOM_CHROME_ANIM_STYLE] = style.name }
    }

    suspend fun setHeroAutoSlideEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.HERO_AUTO_SLIDE_ENABLED] = enabled }
    }

    suspend fun setPaceImagesDuringScroll(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PACE_IMAGES_DURING_SCROLL] = enabled }
    }

    suspend fun setImageCrossfadeEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.IMAGE_CROSSFADE_ENABLED] = enabled }
    }

    suspend fun setImageDecodeConcurrency(concurrency: Int) {
        context.dataStore.edit {
            it[Keys.IMAGE_DECODE_CONCURRENCY] = concurrency.coerceIn(1, 3)
            it[Keys.MIGRATED_DECODE_THREAD_1] = true
        }
    }

    suspend fun applyPerformancePreset(preset: PerformancePreset) {
        context.dataStore.edit { prefs ->
            when (preset) {
                PerformancePreset.RECOMMENDED -> {
                    prefs[Keys.REDUCE_ANIMATIONS] = false
                    prefs[Keys.BITMAP_MODE] = BitmapMode.AUTO_HARDWARE.name
                    prefs[Keys.POSTER_QUALITY_PRESET] = PosterQualityPreset.ORIGINAL.name
                    prefs[Keys.CARD_LAYER_MODE] = CardLayerMode.AUTO.name
                    prefs[Keys.SCREEN_TRANSITION_STYLE] = ScreenTransitionStyle.SLIDE_AND_FADE.name
                    prefs[Keys.MORPH_STYLE] = MorphStyle.OFF.name
                    prefs[Keys.BOTTOM_CHROME_ANIM_STYLE] = BottomChromeAnimStyle.SLIDE_AND_FADE.name
                    prefs[Keys.HERO_AUTO_SLIDE_ENABLED] = true
                    prefs[Keys.PACE_IMAGES_DURING_SCROLL] = true
                    prefs[Keys.IMAGE_CROSSFADE_ENABLED] = true
                    prefs[Keys.IMAGE_DECODE_CONCURRENCY] = 1
                    prefs[Keys.MIGRATED_DECODE_THREAD_1] = true
                }
                PerformancePreset.ULTRA_LITE -> {
                    prefs[Keys.REDUCE_ANIMATIONS] = true
                    prefs[Keys.BITMAP_MODE] = BitmapMode.RGB_565.name
                    prefs[Keys.POSTER_QUALITY_PRESET] = PosterQualityPreset.FAST_LOW_RAM.name
                    prefs[Keys.CARD_LAYER_MODE] = CardLayerMode.AUTO.name
                    prefs[Keys.SCREEN_TRANSITION_STYLE] = ScreenTransitionStyle.NONE.name
                    prefs[Keys.MORPH_STYLE] = MorphStyle.OFF.name
                    prefs[Keys.BOTTOM_CHROME_ANIM_STYLE] = BottomChromeAnimStyle.NONE.name
                    prefs[Keys.HERO_AUTO_SLIDE_ENABLED] = false
                    prefs[Keys.PACE_IMAGES_DURING_SCROLL] = true
                    prefs[Keys.IMAGE_CROSSFADE_ENABLED] = false
                    prefs[Keys.IMAGE_DECODE_CONCURRENCY] = 1
                }
                PerformancePreset.FULL_MOTION -> {
                    prefs[Keys.REDUCE_ANIMATIONS] = false
                    prefs[Keys.BITMAP_MODE] = BitmapMode.AUTO_HARDWARE.name
                    prefs[Keys.POSTER_QUALITY_PRESET] = PosterQualityPreset.ORIGINAL.name
                    prefs[Keys.CARD_LAYER_MODE] = CardLayerMode.AUTO.name
                    prefs[Keys.SCREEN_TRANSITION_STYLE] = ScreenTransitionStyle.SLIDE_AND_FADE.name
                    prefs[Keys.MORPH_STYLE] = MorphStyle.LIQUID_WAVE.name
                    prefs[Keys.BOTTOM_CHROME_ANIM_STYLE] = BottomChromeAnimStyle.SLIDE_AND_FADE.name
                    prefs[Keys.HERO_AUTO_SLIDE_ENABLED] = true
                    prefs[Keys.PACE_IMAGES_DURING_SCROLL] = false
                    prefs[Keys.IMAGE_CROSSFADE_ENABLED] = true
                    prefs[Keys.IMAGE_DECODE_CONCURRENCY] = 3
                }
            }
        }
    }

    suspend fun setAniListSession(token: String, userId: Int, username: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ANILIST_ACCESS_TOKEN] = token.trim()
            prefs[Keys.ANILIST_USER_ID] = userId
            prefs[Keys.ANILIST_USERNAME] = username.trim()
            if (username.isNotBlank()) {
                prefs[Keys.IS_SIGNED_IN] = true
                prefs[Keys.DISPLAY_NAME] = username.trim()
            }
        }
    }

    suspend fun setAniListAccount(accessToken: String, userId: Int, username: String) =
        setAniListSession(token = accessToken, userId = userId, username = username)

    suspend fun clearAniListSession() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.ANILIST_ACCESS_TOKEN)
            prefs.remove(Keys.ANILIST_USER_ID)
            prefs.remove(Keys.ANILIST_USERNAME)
        }
    }

    suspend fun clearAniListAccount() = clearAniListSession()

    suspend fun setMalUsername(username: String) {
        context.dataStore.edit { it[Keys.MAL_USERNAME] = username.trim() }
    }

    suspend fun setMalAccessToken(token: String) {
        context.dataStore.edit { it[Keys.MAL_ACCESS_TOKEN] = token.trim().removePrefix("Bearer ").trim() }
    }

    suspend fun setShowAdultServers(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_ADULT_SERVERS] = enabled }
    }

    suspend fun setOnlyEnglishAndJapaneseSubs(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ONLY_EN_JA_SUBS] = enabled }
    }

    suspend fun setShowOnlyReadyOrEmbedServers(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_ONLY_READY_OR_EMBED_SERVERS] = enabled }
    }

    suspend fun setCatalogSource(source: CatalogSource) {
        context.dataStore.edit {
            it[Keys.CATALOG_SOURCE] = source.name
            it[Keys.MIGRATED_MIXED_V119] = true
        }
    }

    suspend fun setPreferredDubLanguage(language: String) {
        val clean = language.trim().ifBlank { "English" }
        context.dataStore.edit { it[Keys.PREFERRED_DUB_LANGUAGE] = clean }
    }

    suspend fun setRelatedLayoutMode(mode: RelatedLayoutMode) {
        context.dataStore.edit {
            it[Keys.RELATED_LAYOUT_MODE] = mode.name
            it[Keys.RELATED_LAYOUT_USER_SET] = true
        }
    }

    suspend fun setUsePureBlackBackground(enabled: Boolean) {
        context.dataStore.edit { it[Keys.USE_PURE_BLACK_BG] = enabled }
    }

    suspend fun setHomeCardScale(scale: Float) {
        val clamped = scale.coerceIn(UserPreferences.MIN_HOME_CARD_SCALE, UserPreferences.MAX_HOME_CARD_SCALE)
        context.dataStore.edit { it[Keys.HOME_CARD_SCALE] = clamped }
    }

    suspend fun setShowRatingBadge(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_RATING_BADGE] = enabled }
    }

    suspend fun setShowHdBadge(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_HD_BADGE] = enabled }
    }

    suspend fun setShowHomeCardTitle(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_HOME_CARD_TITLE] = enabled }
    }

    suspend fun setShowDetailTitleArt(enabled: Boolean) {
        context.dataStore.edit {
            it[Keys.SHOW_DETAIL_TITLE_ART] = enabled
            it[Keys.DETAIL_TITLE_ART_USER_SET] = true
        }
    }

    suspend fun setShowEpisodeImages(enabled: Boolean) {
        context.dataStore.edit {
            it[Keys.SHOW_EPISODE_IMAGES] = enabled
            it[Keys.EPISODE_IMAGES_USER_SET] = true
        }
    }

    suspend fun applyRemoteTitleArtIfNotUserSet(enabled: Boolean) {
        context.dataStore.edit {
            if (it[Keys.DETAIL_TITLE_ART_USER_SET] != true) {
                it[Keys.SHOW_DETAIL_TITLE_ART] = enabled
            }
        }
    }

    suspend fun applyRemoteEpisodeImagesIfNotUserSet(enabled: Boolean) {
        context.dataStore.edit {
            if (it[Keys.EPISODE_IMAGES_USER_SET] != true) {
                it[Keys.SHOW_EPISODE_IMAGES] = enabled
            }
        }
    }

    suspend fun setSummonRarityTitle(animeId: String, title: String) {
        val cleanId = animeId.trim().replace("|", "").replace("=", "")
        val cleanTitle = title.trim().replace("|", "").replace("=", "")
        if (cleanId.isEmpty() || cleanTitle.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = parseSummonRarities(prefs[Keys.SUMMON_RARITY_TITLES]).toMutableMap()
            current[cleanId] = cleanTitle
            prefs[Keys.SUMMON_RARITY_TITLES] = serializeSummonRarities(current)
        }
    }

    suspend fun removeSummonRarityTitle(animeId: String) {
        val cleanId = animeId.trim()
        if (cleanId.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = parseSummonRarities(prefs[Keys.SUMMON_RARITY_TITLES]).toMutableMap()
            if (current.remove(cleanId) != null) {
                prefs[Keys.SUMMON_RARITY_TITLES] = serializeSummonRarities(current)
            }
        }
    }

    suspend fun applyRemoteRelatedLayoutIfNotUserSet(mode: RelatedLayoutMode) {
        context.dataStore.edit { prefs ->
            val existing = prefs[Keys.RELATED_LAYOUT_MODE]?.let {
                runCatching { RelatedLayoutMode.valueOf(it) }.getOrNull()
            }
            val isUserSet = prefs[Keys.RELATED_LAYOUT_USER_SET]
                ?: (existing != null && existing != RelatedLayoutMode.SLIDER)
            if (!isUserSet) {
                prefs[Keys.RELATED_LAYOUT_MODE] = mode.name
                prefs[Keys.RELATED_LAYOUT_USER_SET] = false
            }
        }
    }

    /**
     * One-time migration for v1.1.9: switches existing users on MAL or AniList to MIXED once,
     * and sets image decode concurrency back to 1 thread for smoother Home startup.
     * After these flags are persisted, any future manual change by the user is preserved.
     */
    suspend fun ensureMigratedToMixedV119() {
        context.dataStore.edit { prefs ->
            if (prefs[Keys.MIGRATED_MIXED_V119] != true) {
                prefs[Keys.CATALOG_SOURCE] = CatalogSource.MIXED.name
                prefs[Keys.MIGRATED_MIXED_V119] = true
            }
            if (prefs[Keys.MIGRATED_DECODE_THREAD_1] != true) {
                prefs[Keys.IMAGE_DECODE_CONCURRENCY] = 1
                prefs[Keys.MIGRATED_DECODE_THREAD_1] = true
            }
        }
    }

    suspend fun setCommentsBackendUrl(url: String) {
        val cleaned = url.trim().trimEnd('/')
        val safeUrl = if (cleaned.isEmpty()) {
            UserPreferences.DEFAULT_COMMENTS_BACKEND_URL
        } else if (cleaned.startsWith("https://", ignoreCase = true)) {
            cleaned
        } else {
            return
        }
        context.dataStore.edit { it[Keys.COMMENTS_BACKEND_URL] = safeUrl }
    }

    suspend fun setCommentCharacterAvatar(name: String, malImageUrl: String) {
        val cleanName = name.trim().take(32)
        val cleanUrl = malImageUrl.trim()
        if (!com.example.data.remote.comments.SafeGifFilter.isSafeMalAvatarUrl(cleanUrl) || cleanName.isEmpty()) return
        context.dataStore.edit { prefs ->
            prefs[Keys.COMMENT_AVATAR_NAME] = cleanName
            prefs[Keys.COMMENT_AVATAR_URL] = cleanUrl
        }
    }

    suspend fun ensureCommentUserId(): String {
        var result = ""
        context.dataStore.edit { prefs ->
            val existing = prefs[Keys.COMMENT_USER_ID].orEmpty().trim()
            if (existing.length >= 12) {
                result = existing
            } else {
                val created = "u_${java.util.UUID.randomUUID().toString().replace("-", "").take(24)}"
                prefs[Keys.COMMENT_USER_ID] = created
                result = created
            }
        }
        return result
    }
}
