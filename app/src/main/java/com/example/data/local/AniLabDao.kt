package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AniLabDao {

    @Query("SELECT * FROM watchlist ORDER BY isPinned DESC, updatedAtMillis DESC")
    fun observeWatchlist(): Flow<List<WatchlistEntity>>

    @Query("SELECT * FROM watchlist WHERE animeId = :animeId LIMIT 1")
    fun observeWatchlistEntry(animeId: String): Flow<WatchlistEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWatchlist(entry: WatchlistEntity)

    @Query("UPDATE watchlist SET isPinned = :pinned WHERE animeId = :animeId")
    suspend fun setWatchlistPinned(animeId: String, pinned: Boolean)

    @Query("DELETE FROM watchlist WHERE animeId = :animeId")
    suspend fun removeWatchlist(animeId: String)

    @Query("SELECT * FROM watch_progress ORDER BY updatedAtMillis DESC")
    fun observeWatchProgress(): Flow<List<WatchProgressEntity>>

    @Query("SELECT * FROM watch_progress WHERE animeId = :animeId LIMIT 1")
    fun observeAnimeProgress(animeId: String): Flow<WatchProgressEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWatchProgress(progress: WatchProgressEntity)

    @Query("DELETE FROM watch_progress WHERE animeId = :animeId")
    suspend fun removeWatchProgress(animeId: String)

    @Query("DELETE FROM watch_progress")
    suspend fun clearAllProgress()

    @Query("SELECT * FROM downloads ORDER BY downloadedAtMillis DESC")
    fun observeDownloads(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE animeId = :animeId AND episodeNumber = :episodeNumber AND downloadState = 'COMPLETED' LIMIT 1")
    suspend fun getDownloadForEpisode(animeId: String, episodeNumber: Int): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE animeId = :animeId AND downloadState = 'COMPLETED' ORDER BY episodeNumber ASC")
    suspend fun getCompletedDownloadsForAnime(animeId: String): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE animeId = :animeId ORDER BY episodeNumber ASC")
    suspend fun getAllDownloadsForAnime(animeId: String): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE id = :downloadId LIMIT 1")
    suspend fun getDownloadById(downloadId: String): DownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDownload(download: DownloadEntity)

    @Query("DELETE FROM downloads WHERE id = :downloadId")
    suspend fun removeDownload(downloadId: String)

    @Query("SELECT * FROM search_history ORDER BY searchedAtMillis DESC LIMIT 10")
    fun observeSearchHistory(): Flow<List<SearchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearchQuery(item: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE query = :query")
    suspend fun deleteSearchQuery(query: String)

    @Query("DELETE FROM search_history")
    suspend fun clearSearchHistory()

    @Query("SELECT * FROM cached_anime_details WHERE animeId = :animeId LIMIT 1")
    suspend fun getCachedAnimeDetail(animeId: String): CachedAnimeDetailEntity?

    @Query("SELECT * FROM cached_anime_details ORDER BY updatedAtMillis DESC LIMIT 100")
    suspend fun getRecentCachedAnimeDetails(): List<CachedAnimeDetailEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCachedAnimeDetail(entry: CachedAnimeDetailEntity)

    @Query("UPDATE watchlist SET subEpisodes = :subEpisodes, dubEpisodes = :dubEpisodes, totalEpisodes = :totalEpisodes WHERE animeId = :animeId")
    suspend fun updateWatchlistEpisodeCounts(animeId: String, subEpisodes: Int, dubEpisodes: Int, totalEpisodes: Int)

    @Query("SELECT * FROM cached_home_feed WHERE feedKey = :feedKey LIMIT 1")
    suspend fun getCachedHomeFeed(feedKey: String = "home_default"): CachedHomeFeedEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCachedHomeFeed(entry: CachedHomeFeedEntity)

    @Query("DELETE FROM cached_home_feed")
    suspend fun clearCachedHomeFeed()
}
