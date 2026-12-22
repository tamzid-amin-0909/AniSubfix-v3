package com.example.data.remote.providers

enum class ProviderBackend {
    MIRURO,
    NATIVE
}

typealias ProviderSourceKind = ProviderBackend

data class ProviderDescriptor(
    val id: String,
    val displayName: String,
    val backend: ProviderBackend,
    val isEmbed: Boolean = false,
    val isAdult: Boolean = false,
    val isFast: Boolean = false,
    val declaredLanguage: String? = null,
    val defaultAudioTypes: List<String> = listOf("Sub", "Dub"),
    val priority: Int = 50
) {
    val label: String get() = displayName
    val sourceKind: ProviderBackend get() = backend
    val supportsSub: Boolean get() = defaultAudioTypes.any { it.equals("Sub", ignoreCase = true) }
    val supportsDub: Boolean get() = defaultAudioTypes.any { it.equals("Dub", ignoreCase = true) }
}

/**
 * Unified 46-server registry ported from anilifecommunity/android-and-tv:
 * - 14 Miruro servers (bee, sun, pewe, hop, ally, kiwi, moo, bonk, knob, nun, bun, cog, twin, telli)
 * - 29 SFW Anivexa/Native extractors (including HiAnime, Sudatchi, Anitaku/GoGoAnime)
 * - 3 Optional 18+ servers (hanime, hentaihaven, hstream) gated off by default
 */
object ProviderCatalog {

    val miruroKeys = setOf(
        "bee", "sun", "pewe", "hop", "ally", "kiwi", "moo", "bonk", "knob",
        "nun", "bun", "cog", "twin", "telli"
    )

    val miruroEmbedKeys = setOf("nun", "bun", "cog", "twin")

    val adultKeys = setOf("hanime", "hentaihaven", "hstream")

    val defaultPriority = listOf("bee", "sun", "pewe", "hop", "ally", "kiwi", "moo", "bonk", "knob", "telli", "anichan", "anikoto", "anipm", "zoko", "animepahe", "xfdm")

    /** Preferred scan and display order for Rx / Hentai titles. */
    val rxPriorityOrder = listOf("hanime", "hstream", "hentaihaven", "animepahe", "anipm", "zoko")

    val fastNativeProviders = listOf(
        "anipm", "anichan", "zoko", "anikoto", "allanime", "anizone", "animeheaven"
    )

    val descriptors: List<ProviderDescriptor> = listOf(
        // Ready non-embed Miruro servers first (auto-picked ahead of AniKoto when available)
        ProviderDescriptor("bee", "Bee (Miruro)", ProviderBackend.MIRURO, isFast = true, priority = 1),
        ProviderDescriptor("sun", "Sun (Miruro)", ProviderBackend.MIRURO, isFast = true, priority = 2),
        ProviderDescriptor("pewe", "Pewe (Miruro)", ProviderBackend.MIRURO, isFast = true, priority = 3),
        ProviderDescriptor("hop", "Hop (Miruro)", ProviderBackend.MIRURO, isFast = true, priority = 4),
        ProviderDescriptor("ally", "Ally (Miruro)", ProviderBackend.MIRURO, isFast = true, priority = 5),
        ProviderDescriptor("kiwi", "Kiwi (Miruro)", ProviderBackend.MIRURO, isFast = true, priority = 6),
        ProviderDescriptor("moo", "Moo (Miruro)", ProviderBackend.MIRURO, isFast = true, priority = 7),
        ProviderDescriptor("bonk", "Bonk (Miruro)", ProviderBackend.MIRURO, isFast = true, priority = 8),
        ProviderDescriptor("knob", "Knob (Miruro)", ProviderBackend.MIRURO, priority = 9),
        ProviderDescriptor("telli", "Telli (Miruro)", ProviderBackend.MIRURO, priority = 10),

        // Fast Native Leaders
        ProviderDescriptor("anichan", "AniChan", ProviderBackend.NATIVE, isFast = true, priority = 11),
        ProviderDescriptor("anikoto", "AniKoto (MegaPlay)", ProviderBackend.NATIVE, isFast = true, priority = 12),
        ProviderDescriptor("anipm", "Ani.pm", ProviderBackend.NATIVE, isFast = true, priority = 13),
        ProviderDescriptor("zoko", "Zoko", ProviderBackend.NATIVE, isFast = true, priority = 14),
        ProviderDescriptor("animepahe", "AnimePahe", ProviderBackend.NATIVE, priority = 15),
        ProviderDescriptor("xfdm", "Lili (XFDM)", ProviderBackend.NATIVE, defaultAudioTypes = listOf("Sub"), priority = 16),

        // Miruro Embed Servers (ranked after direct native servers)
        ProviderDescriptor("twin", "Twin (VidHide/Vibe)", ProviderBackend.MIRURO, isEmbed = true, isFast = true, priority = 17),
        ProviderDescriptor("nun", "Nun (Embed)", ProviderBackend.MIRURO, isEmbed = true, priority = 18),
        ProviderDescriptor("bun", "Bun (Embed)", ProviderBackend.MIRURO, isEmbed = true, priority = 19),
        ProviderDescriptor("cog", "Cog (Embed)", ProviderBackend.MIRURO, isEmbed = true, priority = 20),

        // Remaining Native / Anivexa SFW Servers (29 total)
        ProviderDescriptor("hianime", "HiAnime", ProviderBackend.NATIVE, isFast = true, priority = 21),
        ProviderDescriptor("allanime", "MKissa (AllAnime)", ProviderBackend.NATIVE, isFast = true, priority = 22),
        ProviderDescriptor("sudatchi", "Sudatchi", ProviderBackend.NATIVE, priority = 23),
        ProviderDescriptor("anizone", "AniZone", ProviderBackend.NATIVE, isFast = true, defaultAudioTypes = listOf("Sub"), priority = 24),
        ProviderDescriptor("animeheaven", "AnimeHeaven", ProviderBackend.NATIVE, isFast = true, priority = 25),
        ProviderDescriptor("kaa", "KickAssAnime", ProviderBackend.NATIVE, priority = 26),
        ProviderDescriptor("animeonsen", "AnimeOnsen (DASH)", ProviderBackend.NATIVE, defaultAudioTypes = listOf("Sub"), priority = 27),
        ProviderDescriptor("animekai", "AnimeKai", ProviderBackend.NATIVE, priority = 28),
        ProviderDescriptor("reanime", "Reanime (Flixcloud)", ProviderBackend.NATIVE, priority = 29),
        ProviderDescriptor("gogoanime", "Anitaku (GoGo)", ProviderBackend.NATIVE, priority = 30),
        ProviderDescriptor("animegg", "AnimeGG", ProviderBackend.NATIVE, priority = 31),
        ProviderDescriptor("anineko", "AniNeko", ProviderBackend.NATIVE, priority = 32),
        ProviderDescriptor("2dhive", "2Dhive (BabaStream)", ProviderBackend.NATIVE, priority = 33),
        ProviderDescriptor("uniquestream", "UniqueStream", ProviderBackend.NATIVE, priority = 34),
        ProviderDescriptor("anidbapp", "AniDB App", ProviderBackend.NATIVE, priority = 35),
        ProviderDescriptor("rareanimes", "RareAnimes", ProviderBackend.NATIVE, priority = 36),
        ProviderDescriptor("animedekho", "AnimeDekho", ProviderBackend.NATIVE, priority = 37),
        ProviderDescriptor("toonhub", "ToonHub4u", ProviderBackend.NATIVE, priority = 38),
        ProviderDescriptor("animekhor", "AnimeKhor (Donghua)", ProviderBackend.NATIVE, defaultAudioTypes = listOf("Sub"), priority = 39),
        ProviderDescriptor("kartoons", "Kartoons (Hindi)", ProviderBackend.NATIVE, declaredLanguage = "Hindi", defaultAudioTypes = listOf("Dub"), priority = 40),
        ProviderDescriptor("animeav1", "AnimeAV1 (Español)", ProviderBackend.NATIVE, declaredLanguage = "Spanish", priority = 41),
        ProviderDescriptor("rift", "AnimeRift (Arabic)", ProviderBackend.NATIVE, declaredLanguage = "Arabic", priority = 42),
        ProviderDescriptor("onepace", "One Pace", ProviderBackend.NATIVE, defaultAudioTypes = listOf("Sub"), priority = 43),

        // 18+ Adult Servers (promoted to top automatically for Rx / Hentai titles)
        ProviderDescriptor("hanime", "Hanime", ProviderBackend.NATIVE, isAdult = true, defaultAudioTypes = listOf("Sub"), priority = 90),
        ProviderDescriptor("hstream", "HStream (HDash)", ProviderBackend.NATIVE, isAdult = true, defaultAudioTypes = listOf("Sub"), priority = 91),
        ProviderDescriptor("hentaihaven", "Hentai Haven", ProviderBackend.NATIVE, isAdult = true, defaultAudioTypes = listOf("Sub"), priority = 92)
    )

    private val byId = descriptors.associateBy { it.id }

    fun get(providerId: String): ProviderDescriptor? = byId[providerId.lowercase()]

    fun findById(providerId: String): ProviderDescriptor? = get(providerId)

    fun label(providerId: String): String =
        get(providerId)?.displayName ?: providerId.replaceFirstChar { it.uppercase() }

    fun selectableProviders(includeAdult: Boolean): List<ProviderDescriptor> =
        if (includeAdult) descriptors else descriptors.filterNot { it.isAdult }

    fun serversForSettings(showAdultServers: Boolean): List<ProviderDescriptor> =
        selectableProviders(showAdultServers)

    fun isMiruro(providerId: String): Boolean = providerId.lowercase() in miruroKeys

    fun isMiruroServer(providerId: String, serverName: String = ""): Boolean {
        val pid = providerId.lowercase()
        return pid in miruroKeys ||
            pid.startsWith("miruro") ||
            serverName.contains("miruro", ignoreCase = true)
    }

    fun isMiruroEmbed(providerId: String): Boolean = providerId.lowercase() in miruroEmbedKeys

    fun rxPriorityIndex(providerId: String): Int {
        val idx = rxPriorityOrder.indexOf(providerId.lowercase())
        return if (idx >= 0) idx else rxPriorityOrder.size
    }

    fun cleanBaseName(raw: String): String {
        val stripped = raw
            .substringBefore(" • ")
            .substringBefore(" · ")
            .substringBefore("•")
            .substringBefore("·")
            .trim()
        return stripped.ifBlank { raw.trim() }
    }
}
