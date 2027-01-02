package com.example.ui.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.BitmapMode
import com.example.data.local.BottomChromeAnimStyle
import com.example.data.local.CardLayerMode
import com.example.data.local.MorphStyle
import com.example.data.local.CatalogSource
import com.example.data.local.PerformancePreset
import com.example.data.local.PosterQualityPreset
import com.example.data.local.RelatedLayoutMode
import com.example.data.local.ScreenTransitionStyle
import com.example.data.local.UserPreferences
import com.example.data.local.WatchlistEntity
import com.example.data.model.AudioType
import com.example.data.model.MalCharacterItem
import com.example.data.model.ServerMode
import com.example.data.model.VideoQuality
import com.example.data.model.WatchlistStatus
import com.example.data.repository.AniLabRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class ProfileUiState(
    val preferences: UserPreferences = UserPreferences(),
    val watchlist: List<WatchlistEntity> = emptyList(),
    val watchlistCount: Int = 0,
    val progressCount: Int = 0,
    val downloadCount: Int = 0
)

class ProfileViewModel(
    private val repository: AniLabRepository
) : ViewModel() {

    val uiState: StateFlow<ProfileUiState> = combine(
        repository.preferencesFlow,
        repository.watchlistFlow,
        repository.watchProgressFlow,
        repository.downloadsFlow
    ) { prefs, watchlist, progress, downloads ->
        repository.syncInterceptorMode(prefs.serverMode)
        ProfileUiState(
            preferences = prefs,
            watchlist = watchlist,
            watchlistCount = watchlist.size,
            progressCount = progress.size,
            downloadCount = downloads.size
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ProfileUiState()
    )

    fun setDefaultAudio(audioType: AudioType) {
        viewModelScope.launch { repository.setDefaultAudio(audioType) }
    }

    fun setDefaultQuality(quality: VideoQuality) {
        viewModelScope.launch { repository.setDefaultQuality(quality) }
    }

    fun setAutoPlayNext(enabled: Boolean) {
        viewModelScope.launch { repository.setAutoPlayNext(enabled) }
    }

    fun setSkipIntro(enabled: Boolean) {
        viewModelScope.launch { repository.setSkipIntro(enabled) }
    }

    fun setServerMode(mode: ServerMode) {
        viewModelScope.launch { repository.setServerMode(mode) }
    }

    fun setUseTestApi(enabled: Boolean) {
        viewModelScope.launch { repository.setUseTestApi(enabled) }
    }

    fun setCustomSkipIntro(enabled: Boolean, seconds: Int? = null) {
        viewModelScope.launch { repository.setCustomSkipIntro(enabled, seconds) }
    }

    fun setCustomSkipOutro(enabled: Boolean, seconds: Int? = null) {
        viewModelScope.launch { repository.setCustomSkipOutro(enabled, seconds) }
    }

    fun setOverrideServerSkip(enabled: Boolean) {
        viewModelScope.launch { repository.setOverrideServerSkip(enabled) }
    }

    fun setSearchThreeColumnGrid(enabled: Boolean) {
        viewModelScope.launch { repository.setSearchThreeColumnGrid(enabled) }
    }

    fun setReduceAnimations(enabled: Boolean) {
        viewModelScope.launch { repository.setReduceAnimations(enabled) }
    }

    fun setLoggingEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setLoggingEnabled(enabled) }
    }

    fun setBitmapMode(mode: BitmapMode) {
        viewModelScope.launch { repository.setBitmapMode(mode) }
    }

    fun setPosterQualityPreset(preset: PosterQualityPreset) {
        viewModelScope.launch { repository.setPosterQualityPreset(preset) }
    }

    fun setCardLayerMode(mode: CardLayerMode) {
        viewModelScope.launch { repository.setCardLayerMode(mode) }
    }

    fun setScreenTransitionStyle(style: ScreenTransitionStyle) {
        viewModelScope.launch { repository.setScreenTransitionStyle(style) }
    }

    fun setMorphStyle(style: MorphStyle) {
        viewModelScope.launch { repository.setMorphStyle(style) }
    }

    fun setMorphIntensity(intensity: Float) {
        viewModelScope.launch { repository.setMorphIntensity(intensity) }
    }

    fun setMorphDurationMs(durationMs: Int) {
        viewModelScope.launch { repository.setMorphDurationMs(durationMs) }
    }

    fun setMorphEdgeGlowEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setMorphEdgeGlowEnabled(enabled) }
    }

    fun setMorphPageEnabled(page: com.example.data.local.MorphPage, enabled: Boolean) {
        viewModelScope.launch { repository.setMorphPageEnabled(page, enabled) }
    }

    fun setBottomChromeAnimStyle(style: BottomChromeAnimStyle) {
        viewModelScope.launch { repository.setBottomChromeAnimStyle(style) }
    }

    fun setHeroAutoSlideEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setHeroAutoSlideEnabled(enabled) }
    }

    fun setPaceImagesDuringScroll(enabled: Boolean) {
        viewModelScope.launch { repository.setPaceImagesDuringScroll(enabled) }
    }

    fun setImageCrossfadeEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setImageCrossfadeEnabled(enabled) }
    }

    fun setImageDecodeConcurrency(concurrency: Int) {
        viewModelScope.launch { repository.setImageDecodeConcurrency(concurrency) }
    }

    fun applyPerformancePreset(preset: PerformancePreset) {
        viewModelScope.launch { repository.applyPerformancePreset(preset) }
    }

    fun signIn(displayName: String? = null, email: String? = null) {
        viewModelScope.launch { repository.setSignedIn(true, displayName, email) }
    }

    fun logOut() {
        viewModelScope.launch { repository.setSignedIn(false) }
    }

    fun updateProfile(displayName: String, avatarIndex: Int) {
        viewModelScope.launch { repository.updateProfile(displayName, avatarIndex) }
    }

    fun setRememberMe(enabled: Boolean) {
        viewModelScope.launch { repository.setRememberMe(enabled) }
    }

    fun saveSubtitleSettings(
        sizeSp: Int,
        styleIndex: Int,
        colorIndex: Int,
        bottomDp: Int,
        shadowRadius: Float,
        bgOpacity: Int
    ) {
        viewModelScope.launch {
            repository.saveSubtitleSettings(
                sizeSp = sizeSp,
                styleIndex = styleIndex,
                colorIndex = colorIndex,
                bottomDp = bottomDp,
                shadowRadius = shadowRadius,
                bgOpacity = bgOpacity
            )
        }
    }

    fun setShowAdultServers(enabled: Boolean) {
        viewModelScope.launch { repository.setShowAdultServers(enabled) }
    }

    fun setOnlyEnglishAndJapaneseSubs(enabled: Boolean) {
        viewModelScope.launch { repository.setOnlyEnglishAndJapaneseSubs(enabled) }
    }

    fun setShowOnlyReadyOrEmbedServers(enabled: Boolean) {
        viewModelScope.launch { repository.setShowOnlyReadyOrEmbedServers(enabled) }
    }

    fun setCatalogSource(source: CatalogSource) {
        viewModelScope.launch { repository.setCatalogSource(source) }
    }

    fun setPreferredDubLanguage(language: String) {
        viewModelScope.launch { repository.setPreferredDubLanguage(language) }
    }

    fun setRelatedLayoutMode(mode: RelatedLayoutMode) {
        viewModelScope.launch { repository.setRelatedLayoutMode(mode) }
    }

    fun setUsePureBlackBackground(enabled: Boolean) {
        viewModelScope.launch { repository.setUsePureBlackBackground(enabled) }
    }

    fun setHomeCardScale(scale: Float) {
        viewModelScope.launch { repository.setHomeCardScale(scale) }
    }

    fun setShowRatingBadge(enabled: Boolean) {
        viewModelScope.launch { repository.setShowRatingBadge(enabled) }
    }

    fun setShowHdBadge(enabled: Boolean) {
        viewModelScope.launch { repository.setShowHdBadge(enabled) }
    }

    fun setShowHomeCardTitle(enabled: Boolean) {
        viewModelScope.launch { repository.setShowHomeCardTitle(enabled) }
    }

    fun setShowDetailTitleArt(enabled: Boolean) {
        viewModelScope.launch { repository.setShowDetailTitleArt(enabled) }
    }

    fun setShowEpisodeImages(enabled: Boolean) {
        viewModelScope.launch { repository.setShowEpisodeImages(enabled) }
    }

    fun setMalAccessToken(token: String) {
        viewModelScope.launch { repository.setMalAccessToken(token) }
    }

    fun connectAniListToken(accessToken: String, onResult: (Result<String>) -> Unit = {}) {
        viewModelScope.launch {
            onResult(repository.connectAniListToken(accessToken))
        }
    }

    fun connectAniListUsername(username: String, onResult: (Result<String>) -> Unit = {}) {
        viewModelScope.launch {
            onResult(repository.connectAniListUsername(username))
        }
    }

    fun disconnectAniList() {
        viewModelScope.launch { repository.disconnectAniList() }
    }

    fun importFromMalUsername(
        username: String,
        eraseExisting: Boolean,
        onResult: (Result<Int>) -> Unit
    ) {
        viewModelScope.launch {
            onResult(repository.importFromMalUsername(username, eraseExisting))
        }
    }

    fun importFromAniListUser(
        username: String?,
        eraseExisting: Boolean,
        onResult: (Result<Int>) -> Unit
    ) {
        viewModelScope.launch {
            onResult(repository.importFromAniListUser(username, eraseExisting))
        }
    }

    fun buildMalExportPayload(
        format: String,
        watchlist: List<WatchlistEntity>,
        onResult: (Result<String>) -> Unit
    ) {
        viewModelScope.launch {
            onResult(repository.buildMalExportPayload(format, watchlist))
        }
    }

    fun importFromMal(eraseExisting: Boolean, onComplete: (Int) -> Unit) {
        viewModelScope.launch {
            val savedUser = uiState.value.preferences.malUsername.trim()
            if (savedUser.isNotEmpty()) {
                val res = repository.importFromMalUsername(savedUser, eraseExisting)
                onComplete(res.getOrDefault(0))
                return@launch
            }
            if (eraseExisting) {
                val current = repository.watchlistFlow.first()
                current.forEach { repository.removeFromWatchlist(it.animeId) }
            }
            val catalog = repository.getCatalog().getOrNull()?.items.orEmpty()
            val toImport = catalog.take(6)
            toImport.forEachIndexed { idx, anime ->
                val status = when {
                    idx < 3 -> WatchlistStatus.WATCHING
                    idx == 3 -> WatchlistStatus.COMPLETED
                    else -> WatchlistStatus.PLAN_TO_WATCH
                }
                repository.setWatchlistStatus(anime, status)
            }
            onComplete(toImport.size)
        }
    }

    fun clearWatchHistory() {
        viewModelScope.launch { repository.clearAllProgress() }
    }

    fun clearSearchHistory() {
        viewModelScope.launch { repository.clearSearchHistory() }
    }

    private val _defaultAvatars = MutableStateFlow<List<MalCharacterItem>>(emptyList())
    val defaultAvatars: StateFlow<List<MalCharacterItem>> = _defaultAvatars.asStateFlow()

    private val _isLoadingAvatars = MutableStateFlow(false)
    val isLoadingAvatars: StateFlow<Boolean> = _isLoadingAvatars.asStateFlow()

    fun loadDefaultProfileAvatars() {
        if (_defaultAvatars.value.isNotEmpty() || _isLoadingAvatars.value) return
        viewModelScope.launch {
            _isLoadingAvatars.value = true
            _defaultAvatars.value = repository.fetchDefaultProfileAvatars()
            _isLoadingAvatars.value = false
        }
    }

    fun selectCharacterProfileAvatar(character: MalCharacterItem) {
        viewModelScope.launch {
            repository.setCommentCharacterAvatar(character.name, character.imageUrl)
        }
    }

    fun setCommentsBackendUrl(url: String) {
        viewModelScope.launch { repository.setCommentsBackendUrl(url) }
    }
}
