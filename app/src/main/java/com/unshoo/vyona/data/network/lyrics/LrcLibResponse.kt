package com.unshoo.vyona.data.network.lyrics

data class LrcLibResponse(
    val id: Long = 0,
    val name: String = "",
    val artistName: String = "",
    val albumName: String = "",
    val duration: Double = 0.0,
    val syncedLyrics: String? = null,
    val plainLyrics: String? = null
)
