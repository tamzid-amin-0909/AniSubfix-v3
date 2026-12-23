package com.anilili.data.remote

import android.os.SystemClock
import com.anilili.data.ProviderCatalog
import com.anilili.data.model.EpisodesResult
import com.anilili.data.model.SourceVariant
import com.anilili.data.model.SourcesResult
import com.anilili.diagnostics.DiagnosticsLog
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Miruro's servers — bee, kiwi, hop and the rest — read through the site's catalog API.
 *
 * Named for the pipe it used to speak, which Miruro retired around 2026-10-03 for the REST catalog
 * in [MiruroCatalogApi]; the shapes and the rules for turning them into a catalogue are in
 * [MiruroCatalog]. The public surface is unchanged, so nothing above this class knew.
 */
class PipeClient(
    private val json: Json,
    /**
     * Reads an iframe embed's page over plain HTTP so its stream can play in the app's own player.
     *
     * Optional so the client still constructs without an HTTP client, and so a test can exercise
     * it without a network.
     */
    private val embedResolver: MiruroEmbedResolver? = null,
) {
    @Volatile private var config: Pair<Long, List<MiruroCatalog.ProviderConfig>>? = null
    private val titles = ConcurrentHashMap<Int, MiruroCatalog.Title>()
    private val episodeLists = ConcurrentHashMap<String, List<MiruroCatalog.Episode>>()

    /**
     * Recent `play` responses. One answers every server for an episode, while the resolver asks per
     * server and variant — so without this, walking five servers of one episode was five identical
     * requests. Short-lived because the stream URLs inside are signed.
     */
    private val plays = ConcurrentHashMap<String, Pair<Long, JsonObject>>()

    // ---- episodes ----

    suspend fun getEpisodes(
        anilistId: Int,
        malId: Int? = null,
        isMovie: Boolean = false,
    ): EpisodesResult {
        val providerConfig = providerConfig()
        val title = title(anilistId, malId) ?: return EpisodesResult(emptyList())
        val episodes = episodeList(title.id).ifEmpty {
            if (isMovie) {
                listOf(
                    MiruroCatalog.Episode(
                        number = 1.0,
                        title = "Movie",
                        thumbnail = null,
                        airedOn = null,
                        canonType = "canon",
                        skip = null,
                    )
                )
            } else {
                emptyList()
            }
        }
        if (episodes.isEmpty()) return EpisodesResult(emptyList())
        val sample = runCatching { play(title.id, MiruroCatalog.numberText(episodes.first().number)) }
            .onFailure { DiagnosticsLog.throwable("Miruro catalog sample play failed id=$anilistId", it) }
            .getOrNull()
        val providers = MiruroCatalog.providers(providerConfig, title, episodes, sample)
            .sortedBy { ProviderCatalog.sortKey(it.name) }
        DiagnosticsLog.event(
            "Miruro catalog episodes id=$anilistId episodes=${episodes.size} " +
                "providers=${providers.joinToString(",") { it.name }} sampled=${sample != null}",
        )
        return EpisodesResult(providers)
    }

    suspend fun resolveTitleId(anilistId: Int, malId: Int? = null): String? =
        title(anilistId, malId)?.id

    /**
     * Filler episode numbers reported by Miruro's catalog `canon_type` field (only exact `filler`
     * rows, matching [isFillerEpisode]). Reuses cached title & episode lists and avoids extra play calls.
     */
    suspend fun getFillerEpisodes(anilistId: Int, malId: Int? = null): Set<Int> {
        val resolvedTitle = title(anilistId, malId) ?: return emptySet()
        val episodes = episodeList(resolvedTitle.id)
        if (episodes.isEmpty()) return emptySet()
        return episodes.mapNotNull { ep ->
            if (isFillerEpisode(null, ep.canonType)) {
                ep.number.toInt().takeIf { it > 0 && ep.number == it.toDouble() }
            } else {
                null
            }
        }.toSet()
    }

    suspend fun getWatchPageUrl(
        anilistId: Int,
        malId: Int?,
        episodeNumber: Int,
        audio: String,
    ): String? {
        val titleId = title(anilistId, malId)?.id ?: return null
        val normalizedAudio = if (audio.equals("dub", ignoreCase = true)) "dub" else "sub"
        return "https://www.miruro.to/watch/$titleId?ep=$episodeNumber&audio=$normalizedAudio"
    }

    // ---- sources ----

    suspend fun getSources(
        pipeId: String,
        provider: String,
        variant: SourceVariant,
        anilistId: Int,
    ): SourcesResult {
        val (titleId, episode) = MiruroCatalog.parseEpisodeId(pipeId)
            ?: throw IOException("Miruro episode id from the retired pipe; refresh the episode list")
        val providerConfig = providerConfig()
        val skip = runCatching {
            episodeList(titleId).firstOrNull { it.number == episode.toDoubleOrNull() }?.skip
        }.getOrNull()
        val parsed = MiruroCatalog.sources(providerConfig, provider, variant, play(titleId, episode), skip)
        if (parsed.streams.isEmpty()) {
            throw IOException("Miruro has no ${variant.label} source on $provider for episode $episode")
        }
        if (!ProviderCatalog.isEmbed(provider)) return parsed
        return embedResolver?.resolved(parsed) ?: parsed
    }

    data class MiruroProviderSources(
        val providerLabel: String,
        val isEmbed: Boolean,
        val variant: SourceVariant,
        val sources: SourcesResult,
    )

    data class MiruroEpisodeBundle(
        val titleId: String,
        val episode: String,
        val skip: com.anilili.data.model.SkipTimes?,
        val entries: List<MiruroProviderSources>,
    )

    /**
     * Fetches Miruro's `/api/config`, resolves the AniList/MAL title id, loads the single
     * `/play` payload for [episodeNumber], and extracts every visible Miruro provider
     * (`bee`, `sun`, `pewe`, `hop`, `ally`, `kiwi`, `moo`, `bonk`, `knob`, `nun`, `bun`,
     * `cog`, `twin`, `telli`) translated through `config.streaming[key].label` exactly
     * as Anilife does.
     */
    suspend fun getAllSourcesForEpisode(
        anilistId: Int,
        malId: Int? = null,
        episodeNumber: Int,
    ): MiruroEpisodeBundle? {
        val providerConfig = providerConfig()
        val title = title(anilistId, malId) ?: return null
        val epText = episodeNumber.toString()
        val playJson = play(title.id, epText)
        val skip = runCatching {
            episodeList(title.id).firstOrNull { it.number == episodeNumber.toDouble() }?.skip
        }.getOrNull()
        val (presentSub, presentDub) = MiruroCatalog.providersIn(playJson)
        val byKey = providerConfig.associateBy(MiruroCatalog.ProviderConfig::key)
        val entries = mutableListOf<MiruroProviderSources>()

        for (entry in providerConfig) {
            if (!entry.visible) continue
            val sourceKey = if (entry.isEmbed) {
                val parent = entry.parent?.let(byKey::get)?.takeIf { it.visible } ?: continue
                parent.key
            } else {
                entry.key
            }
            val variants = buildList {
                if (sourceKey in presentSub) add(SourceVariant.GENERIC_SUB)
                if (sourceKey in presentDub) add(SourceVariant.DUB)
            }
            for (variant in variants) {
                val parsed = MiruroCatalog.sources(providerConfig, entry.label, variant, playJson, skip)
                if (parsed.streams.isEmpty()) continue
                val resolved = if (entry.isEmbed || ProviderCatalog.isEmbed(entry.label)) {
                    runCatching { embedResolver?.resolved(parsed) }.getOrNull() ?: parsed
                } else {
                    parsed
                }
                if (resolved.streams.isNotEmpty()) {
                    entries += MiruroProviderSources(
                        providerLabel = entry.label,
                        isEmbed = entry.isEmbed,
                        variant = variant,
                        sources = resolved,
                    )
                }
            }
        }
        DiagnosticsLog.event(
            "Miruro bundle id=$anilistId ep=$episodeNumber entries=${entries.size} " +
                "labels=${entries.map { "${it.providerLabel}:${it.variant.api}" }.distinct().joinToString(",")}",
        )
        return MiruroEpisodeBundle(
            titleId = title.id,
            episode = epText,
            skip = skip,
            entries = entries,
        )
    }

    // ---- catalog requests ----

    private suspend fun providerConfig(): List<MiruroCatalog.ProviderConfig> {
        config?.takeIf { SystemClock.elapsedRealtime() - it.first < CONFIG_TTL_MS }?.let { return it.second }
        val parsed = MiruroCatalog.parseConfig(json, MiruroCatalogApi.get("config"))
        check(parsed.isNotEmpty()) { "Miruro streaming config listed no providers" }
        config = SystemClock.elapsedRealtime() to parsed
        return parsed
    }

    private suspend fun title(anilistId: Int, malId: Int? = null): MiruroCatalog.Title? {
        titles[anilistId]?.let { return it }
        val text = runCatching {
            MiruroCatalogApi.get("v1/anime", mapOf("anilist_id_in" to anilistId.toString(), "limit" to "100"))
        }.getOrNull()
        val direct = text?.let { MiruroCatalog.parseTitle(json, it) }
        if (direct != null) {
            titles[anilistId] = direct
            return direct
        }
        if (malId != null && malId > 0) {
            val byMalText = runCatching {
                MiruroCatalogApi.get("v1/anime", mapOf("mal_id_in" to malId.toString(), "limit" to "100"))
            }.getOrNull()
            val byMal = byMalText?.let { MiruroCatalog.parseTitle(json, it) }
            if (byMal != null) {
                titles[anilistId] = byMal
                return byMal
            }
        }
        return null
    }

    private suspend fun episodeList(titleId: String): List<MiruroCatalog.Episode> {
        episodeLists[titleId]?.let { return it }
        val all = mutableListOf<MiruroCatalog.Episode>()
        var cursor: String? = null
        do {
            // No `kind=regular` any more: since 2026-10-12 the server answers it with
            // `400 Unsupported catalog request`, and the parser drops the specials instead.
            val query = buildMap {
                put("limit", "10000")
                cursor?.let { put("cursor", it) }
            }
            val (page, next) = MiruroCatalog.parseEpisodes(json, MiruroCatalogApi.get("v1/anime/$titleId/episodes", query))
            all += page
            cursor = next
        } while (cursor != null && all.size < MAX_EPISODES)
        if (all.isNotEmpty()) episodeLists[titleId] = all
        return all
    }

    private suspend fun play(titleId: String, episode: String): JsonObject {
        val key = "$titleId:$episode"
        plays[key]?.takeIf { SystemClock.elapsedRealtime() - it.first < PLAY_TTL_MS }?.let { return it.second }
        val text = MiruroCatalogApi.get("v1/anime/$titleId/episodes/$episode/play", budgetMs = PIPE_SOURCE_RESPONSE_TIMEOUT_MS)
        val parsed = json.parseToJsonElement(text) as? JsonObject
            ?: throw IOException("Miruro play response was not an object")
        plays[key] = SystemClock.elapsedRealtime() to parsed
        return parsed
    }

    private companion object {
        const val CONFIG_TTL_MS = 30 * 60_000L
        const val PLAY_TTL_MS = 2 * 60_000L
        const val MAX_EPISODES = 20_000
    }
}

/**
 * Miruro's web client rewrites legacy AnimePahe download pages through this public compatibility
 * worker. Keeping the same rewrite prevents users from being sent to the retired pahe.win host.
 */
internal fun normalizePipeDownloadUrl(url: String): String =
    if (url.startsWith(PAHE_DOWNLOAD_ORIGIN)) {
        PAHE_DOWNLOAD_WORKER + url.removePrefix(PAHE_DOWNLOAD_ORIGIN)
    } else {
        url
    }

private const val PAHE_DOWNLOAD_ORIGIN = "https://pahe.win/"
private const val PAHE_DOWNLOAD_WORKER = "https://orange-leaf-cefa.asd-968.workers.dev/"

/**
 * Whether an episode row is filler, as a viewer means the word.
 *
 * The flag follows animefillerlist's four kinds and is true for two of them: `filler` and
 * `mixed_canon/filler`. The second is a canon episode with some anime-original padding, and it
 * covers Naruto Shippuden's whole opening arc (1-19) — so every provider badged the story's first
 * nineteen episodes FILLER. Where the row names its kind, only `filler` counts.
 */
internal fun isFillerEpisode(flag: Boolean?, kind: String?): Boolean =
    if (kind.isNullOrBlank()) flag ?: false else kind.trim().equals("filler", ignoreCase = true)
