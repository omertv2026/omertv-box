package com.omertv.box

enum class PlaylistType { M3U, XTREAM, MAG, SINGLE }

data class PlaylistSource(
    val id: String,
    val name: String,
    val type: PlaylistType,
    val urlOrHost: String,
    val username: String = "",
    val password: String = "",
    val macAddress: String = ""
)

data class TvChannel(
    val number: Int,
    val name: String,
    val url: String,
    val category: String,
    val isFavorite: Boolean = false
)
