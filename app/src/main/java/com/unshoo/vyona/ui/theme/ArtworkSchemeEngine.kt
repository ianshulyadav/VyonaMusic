package com.unshoo.vyona.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.Log
import androidx.compose.ui.graphics.Color
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ArtworkSchemeEngine {
    private const val TAG = "ArtworkSchemeEngine"

    suspend fun extract(context: Context, artworkUri: Any?): ColorSchemePair? {
        if (artworkUri == null) return null
        return withContext(Dispatchers.IO) {
            try {
                val request = ImageRequest.Builder(context)
                    .data(artworkUri)
                    .allowHardware(false) // required for pixel access
                    .build()
                val result = context.imageLoader.execute(request)
                val bitmap = if (result is SuccessResult) {
                    (result.drawable as? BitmapDrawable)?.bitmap
                } else null
                if (bitmap == null) return@withContext null
                
                // Extract seed color and generate scheme pair using PixelPlayer's logic
                val config = ColorExtractionConfig()
                val seed = extractSeedColor(bitmap, config)
                generateColorSchemeFromSeed(seed, AlbumArtPaletteStyle.EXPRESSIVE)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to extract colors from artwork", e)
                null
            }
        }
    }
}
