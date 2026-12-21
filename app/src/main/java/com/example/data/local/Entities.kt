package com.example.data.local

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.PrimaryKey

@Immutable
@Entity(tableName = "watchlist")
data class WatchlistEntity(
    @PrimaryKey val animeId: String,
    val title: String,
    val posterKey: String,
    val accentColor: String,
    val rating: Double,
    val type: String,
    val subEpisodes: Int,
    val dubEpisodes: Int,
    val totalEpisodes: Int,
    val status: String,
    val updatedAtMillis: Long,
    val ageRating: String = "PG-13",
    val quality: String = "HD",
    val isPinned: Boolean = false
)

@Immutable
@Entity(tableName = "watch_progress")
data class WatchProgressEntity(
    @PrimaryKey val animeId: String,
    val title: String,
    val posterKey: String,
    val accentColor: String,
    val episodeNumber: Int,
    val episodeTitle: String,
    val positionSeconds: Int,
    val durationSeconds: Int,
    val audioType: String,
    val updatedAtMillis: Long
)

@Immutable
@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val id: String,
    val animeId: String,
    val animeTitle: String,
    val posterKey: String,
    val episodeNumber: Int,
    val episodeTitle: String,
    val quality: String,
    val sizeMb: Int,
    val downloadedAtMillis: Long,
    val audioType: String = "Sub",
    val subtitleLanguage: String = "Off",
    val localMediaPath: String = "",
    val localSubtitlePath: String? = null,
    val downloadState: String = "COMPLETED",
    val progressPercent: Int = 100,
    val preferredServerId: String = "",
    val targetHeight: Int = 0,
    val streamUrl: String = "",
    val referer: String = "",
    val subtitleUrl: String? = null,
    val streamKind: String = "hls",
    val errorMessage: String? = null
)

@Immutable
@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val searchedAtMillis: Long
)

@Entity(tableName = "cached_anime_details")
data class CachedAnimeDetailEntity(
    @PrimaryKey val animeId: String,
    val malId: Int?,
    val jikanRating: Double,
    val jikanAgeRating: String,
    val responseJson: String,
    val updatedAtMillis: Long
)

@Entity(tableName = "cached_home_feed")
data class CachedHomeFeedEntity(
    @PrimaryKey val feedKey: String,
    val responseJson: String,
    val updatedAtMillis: Long
)

