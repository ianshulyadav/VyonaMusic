package com.unshoo.vyona.presentation.viewmodel

import com.unshoo.vyona.data.model.Lyrics
import com.unshoo.vyona.data.network.lyrics.LrcLibResponse

sealed interface LyricsSearchUiState {
    object Idle : LyricsSearchUiState
    object Loading : LyricsSearchUiState
    data class Success(val lyrics: Lyrics) : LyricsSearchUiState
    data class NotFound(val message: String, val allowManualSearch: Boolean = true) : LyricsSearchUiState
    data class Error(val message: String) : LyricsSearchUiState
    data class PickResult(val query: String, val results: List<LyricsSearchResult>) : LyricsSearchUiState
}

data class LyricsSearchResult(
    val record: LrcLibResponse? = null,
    val lyrics: Lyrics? = null,
    val rawLyrics: String = ""
)
