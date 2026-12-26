package com.pixel.player.pista

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** The page colors a person can choose; [PAPEL] is the only light one. */
enum class PistaBase(val isDark: Boolean) { TINTA(true), NEGRO(true), NOCHE(true), PAPEL(false) }

/** The buttons that can join previous, pause and next in Android's media controls. */
enum class ExtraButton { FAVORITE, SHUFFLE, REPEAT, CLOSE }

@Immutable
data class PistaLook(
    val accent: Int = DEFAULT_ACCENT,
    val base: PistaBase = PistaBase.TINTA,
    /** Changes with every new picture, so that it is read again; 0 without one. */
    val backgroundVersion: Long = 0L,
    /** How much the background picture is darkened, 0 to 1. */
    val backgroundDim: Float = 0.7f,
) {
    companion object {
        const val DEFAULT_ACCENT = 0xFFFF7A45.toInt()
    }
}

@Immutable
data class PistaControls(
    val extraButtons: List<ExtraButton> = listOf(ExtraButton.FAVORITE, ExtraButton.SHUFFLE),
    val showCover: Boolean = true,
    val fullScreenOnLock: Boolean = false,
)

/** What Pista adds to the app's settings. Read synchronously, so the first frame has the right colors. */
class PistaSettings private constructor(private val context: Context) {
    private val preferences = context.getSharedPreferences("pista_settings", Context.MODE_PRIVATE)

    private val _look = MutableStateFlow(
        PistaLook(
            accent = preferences.getInt("accent", PistaLook.DEFAULT_ACCENT),
            base = enumOrNull<PistaBase>(preferences.getString("base", null)) ?: PistaBase.TINTA,
            backgroundVersion = preferences.getLong("background_version", 0L),
            backgroundDim = preferences.getFloat("background_dim", 0.7f),
        )
    )
    val look: StateFlow<PistaLook> = _look.asStateFlow()

    private val _controls = MutableStateFlow(
        PistaControls(
            extraButtons = preferences.getString("extra_buttons", null)
                ?.split(',')
                ?.mapNotNull { enumOrNull<ExtraButton>(it) }
                ?: PistaControls().extraButtons,
            showCover = preferences.getBoolean("show_cover", true),
            fullScreenOnLock = preferences.getBoolean("full_screen_on_lock", false),
        )
    )
    val controls: StateFlow<PistaControls> = _controls.asStateFlow()

    val backgroundFile: File get() = File(context.filesDir, "pista_background.jpg")

    fun updateLook(look: PistaLook) {
        _look.value = look
        preferences.edit {
            putInt("accent", look.accent)
            putString("base", look.base.name)
            putLong("background_version", look.backgroundVersion)
            putFloat("background_dim", look.backgroundDim)
        }
    }

    fun updateControls(controls: PistaControls) {
        _controls.value = controls
        preferences.edit {
            putString("extra_buttons", controls.extraButtons.joinToString(",") { it.name })
            putBoolean("show_cover", controls.showCover)
            putBoolean("full_screen_on_lock", controls.fullScreenOnLock)
        }
    }

    /** Keeps a copy of the picture, so it stays when the original is moved or deleted. */
    suspend fun setBackground(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = decodeSampled(context, uri, maxSide = 1920)
            val temporary = File(context.filesDir, "pista_background.tmp")
            temporary.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            check(temporary.renameTo(backgroundFile))
            updateLook(_look.value.copy(backgroundVersion = System.currentTimeMillis()))
        }.isSuccess
    }

    fun clearBackground() {
        updateLook(_look.value.copy(backgroundVersion = 0L))
        backgroundFile.delete()
    }

    companion object {
        @Volatile
        private var instance: PistaSettings? = null

        fun get(context: Context): PistaSettings = instance ?: synchronized(this) {
            instance ?: PistaSettings(context.applicationContext).also { instance = it }
        }

        private inline fun <reified T : Enum<T>> enumOrNull(name: String?): T? =
            enumValues<T>().firstOrNull { it.name == name }
    }
}

/** Decodes a picture no larger than [maxSide] on its longer side. */
internal fun decodeSampled(context: Context, uri: Uri, maxSide: Int): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val longest = maxOf(info.size.width, info.size.height)
        if (longest > maxSide) {
            val scale = maxSide.toFloat() / longest
            decoder.setTargetSize(
                (info.size.width * scale).toInt().coerceAtLeast(1),
                (info.size.height * scale).toInt().coerceAtLeast(1),
            )
        }
    }
