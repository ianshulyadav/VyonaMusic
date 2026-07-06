package com.unshoo.vyona.data.media

import android.net.Uri

data class CoverArtUpdate(
    val uri: Uri?,
    val isRemoved: Boolean = false
)
