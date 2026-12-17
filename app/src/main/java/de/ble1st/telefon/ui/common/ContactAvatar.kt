package de.ble1st.telefon.ui.common

import android.content.Context
import android.graphics.ImageDecoder
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import de.ble1st.telefon.log.TLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Kontaktfotos, verkleinert dekodiert und im Speicher gehalten (keine Bildbibliothek nötig). */
object ContactPhotos {
    private const val TAG = "Photos"
    private val cache = LruCache<String, ImageBitmap>(120)

    fun cached(uri: String): ImageBitmap? = cache.get(uri)

    /** Blockierend (IO). null bei fehlendem Foto oder ohne Berechtigung – nie mit URI im Log. */
    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    fun load(context: Context, uri: String, maxPx: Int): ImageBitmap? {
        cache.get(uri)?.let { return it }
        return try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri.toUri())) { decoder, info, _ ->
                val scale = maxPx.toFloat() / maxOf(info.size.width, info.size.height)
                if (scale < 1f) decoder.setTargetSize((info.size.width * scale).roundToInt(), (info.size.height * scale).roundToInt())
            }.asImageBitmap().also { cache.put(uri, it) }
        } catch (t: Throwable) {
            TLog.d(TAG, "Foto nicht ladbar: ${t.javaClass.simpleName}")
            null
        }
    }
}

/**
 * Rundes Kontaktbild: Foto, sonst Anfangsbuchstabe, sonst [fallback]-Symbol.
 */
@Composable
fun ContactAvatar(
    name: String?,
    photoUri: String?,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    fallback: ImageVector = Icons.Filled.Person,
) {
    val context = LocalContext.current
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }
    val photo by produceState(photoUri?.let(ContactPhotos::cached), photoUri) {
        if (photoUri != null && value == null) value = withContext(Dispatchers.IO) { ContactPhotos.load(context, photoUri, px) }
    }
    Box(
        modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = photo
        val initial = name?.firstOrNull { it.isLetter() }?.uppercaseChar()
        when {
            bitmap != null -> Image(bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            initial != null -> Text(
                initial.toString(),
                style = if (size >= 64.dp) MaterialTheme.typography.displaySmall else MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            else -> Icon(fallback, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(size * 0.6f))
        }
    }
}
