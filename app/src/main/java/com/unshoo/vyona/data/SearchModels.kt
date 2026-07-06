package com.unshoo.vyona.data

/**
 * Lightweight models for YouTube Music search results.
 * Mirrors what SpatialFlow's InnerTube/YouTubeMusic returns.
 */
data class VyonaSong(
    val videoId: String,
    val title: String,
    val artist: String,
    val durationText: String? = null,
    val thumbnailUrl: String? = null,
    val albumName: String? = null,
    val isExplicit: Boolean = false
)

data class VyonaAlbum(
    val browseId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String? = null,
    val year: String? = null
)

data class VyonaArtist(
    val browseId: String,
    val name: String,
    val thumbnailUrl: String? = null,
    val subscriberCount: String? = null
)

sealed class SearchResultItem {
    data class SongItem(val song: VyonaSong) : SearchResultItem()
    data class AlbumItem(val album: VyonaAlbum) : SearchResultItem()
    data class ArtistItem(val artist: VyonaArtist) : SearchResultItem()
}

enum class SearchFilter(val ytParam: String?) {
    ALL(null),
    SONGS("EgWKAQIIAWoQEAEYAyADKgQIABgBQgUIBBANEAA%3D"),
    ALBUMS("EgWKAQIYAWoQEAEYAyADKgQIABgBQgUIBBANEAA%3D"),
    ARTISTS("EgWKAQIgAWoQEAEYAyADKgQIABgBQgUIBBANEAA%3D"),
    PLAYLISTS("EgWKAQIoAWoQEAEYAyADKgQIABgBQgUIBBANEAA%3D")
}
