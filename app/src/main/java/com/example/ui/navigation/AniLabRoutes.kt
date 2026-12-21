package com.example.ui.navigation

import android.net.Uri

object AniLabRoutes {
    const val ROUTE_SPLASH = "splash"
    const val ROUTE_WELCOME = "welcome"
    const val ROUTE_LOGIN = "login"

    const val ROUTE_HOME = "home"
    const val ROUTE_SCHEDULE = "schedule"
    const val ROUTE_MY_LIST = "my_list"
    const val ROUTE_PROFILE = "profile"

    const val ROUTE_SEARCH = "search"
    const val ROUTE_FILTER = "filter"
    const val ROUTE_EXPLORE = "explore"
    const val ROUTE_EXPLORE_WITH_GENRE = "explore?genre={genre}"
    const val ROUTE_CATEGORY_DETAIL = "category/{title}/{sectionKey}"
    const val ROUTE_NOTIFICATIONS = "notifications"
    const val ROUTE_DETAIL = "detail/{animeId}"
    const val ROUTE_PLAYER = "player/{animeId}/{episodeNumber}?fromDownloads={fromDownloads}&fromContinue={fromContinue}"

    fun explore(genre: String? = null): String {
        return if (genre.isNullOrBlank()) {
            ROUTE_EXPLORE
        } else {
            "explore?genre=${Uri.encode(genre)}"
        }
    }

    fun categoryDetail(title: String, sectionKey: String): String =
        "category/${Uri.encode(title)}/${Uri.encode(sectionKey)}"

    fun detail(animeId: String): String = "detail/${Uri.encode(animeId)}"

    fun player(
        animeId: String,
        episodeNumber: Int,
        fromDownloads: Boolean = false,
        fromContinue: Boolean = false
    ): String =
        "player/${Uri.encode(animeId)}/$episodeNumber?fromDownloads=$fromDownloads&fromContinue=$fromContinue"
}
