package com.anilili.data.settings

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object SettingsStore {
    private const val PREFS_NAME = "anilili_lean_settings"
    private const val KEY_LAST_PIPE_ORIGIN = "last_working_pipe_origin"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _hideAdultContent = MutableStateFlow(false)
    val hideAdultContent: StateFlow<Boolean> = _hideAdultContent.asStateFlow()

    private val _disabledProviders = MutableStateFlow<Set<String>>(emptySet())
    val disabledProviders: StateFlow<Set<String>> = _disabledProviders.asStateFlow()

    private val _lastWorkingPipeOrigin = MutableStateFlow("")
    val lastWorkingPipeOrigin: StateFlow<String> = _lastWorkingPipeOrigin.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = p
        _lastWorkingPipeOrigin.value = p.getString(KEY_LAST_PIPE_ORIGIN, "").orEmpty()
    }

    fun setLastWorkingPipeOrigin(origin: String) {
        _lastWorkingPipeOrigin.value = origin
        prefs?.edit()?.putString(KEY_LAST_PIPE_ORIGIN, origin)?.apply()
    }

    fun setHideAdultContent(hide: Boolean) {
        _hideAdultContent.value = hide
    }

    fun setDisabledProviders(disabled: Set<String>) {
        _disabledProviders.value = disabled
    }
}
