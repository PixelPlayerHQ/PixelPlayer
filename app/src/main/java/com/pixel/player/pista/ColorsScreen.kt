package com.pixel.player.pista

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.preferences.AppThemeMode
import com.pixel.player.data.preferences.ThemePreference
import com.pixel.player.presentation.viewmodel.SettingsViewModel
import kotlinx.coroutines.launch

private val Accents = listOf(
    0xFFFF7A45.toInt() to R.string.color_ember,
    0xFFF5BD4F.toInt() to R.string.color_gold,
    0xFF5FD6A8.toInt() to R.string.color_jade,
    0xFF6FA3FF.toInt() to R.string.color_blue,
    0xFFB58CFF.toInt() to R.string.color_violet,
    0xFFFF6B8B.toInt() to R.string.color_cherry,
)

private val PistaBase.label: Int
    get() = when (this) {
        PistaBase.TINTA -> R.string.base_ink
        PistaBase.NEGRO -> R.string.base_black
        PistaBase.NOCHE -> R.string.base_night
        PistaBase.PAPEL -> R.string.base_paper
    }

private fun hueOf(color: Int): Float = FloatArray(3).also { android.graphics.Color.colorToHSV(color, it) }[0]

/** The app's colors and the picture behind it. Every change shows at once on this very page. */
@Composable
fun ColorsScreen(onBack: () -> Unit, settingsViewModel: SettingsViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = remember(context) { PistaSettings.get(context) }
    val look by settings.look.collectAsStateWithLifecycle()
    val uiState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            if (!settings.setBackground(uri)) Toast.makeText(context, R.string.background_failed, Toast.LENGTH_LONG).show()
        }
    }
    fun useBase(base: PistaBase) {
        settings.updateLook(look.copy(base = base))
        settingsViewModel.setAppThemeMode(if (base.isDark) AppThemeMode.DARK else AppThemeMode.LIGHT)
    }

    PistaPage(stringResource(R.string.colors_title), onBack) {
        PistaHeading(stringResource(R.string.colors_accent))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Accents.forEach { (accent, name) ->
                val isSelected = accent == look.accent
                val label = stringResource(name)
                Box(
                    Modifier
                        .weight(1f)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(accent))
                        .selectable(isSelected, role = Role.RadioButton) { settings.updateLook(look.copy(accent = accent)) }
                        .semantics { contentDescription = label },
                    Alignment.Center,
                ) {
                    if (isSelected) Icon(painterResource(R.drawable.pista_check), null, Modifier.size(26.dp), onAccent(Color(accent)))
                }
            }
        }
        Text(stringResource(R.string.colors_any), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val anyLabel = stringResource(R.string.colors_any)
        Box(contentAlignment = Alignment.Center) {
            Box(
                Modifier.fillMaxWidth().height(14.dp).clip(CircleShape)
                    .background(Brush.horizontalGradient(List(13) { Color.hsv((it * 30f) % 360f, 0.62f, 1f) }))
            )
            Slider(
                value = hueOf(look.accent),
                onValueChange = { hue ->
                    settings.updateLook(look.copy(accent = Color.hsv(hue.coerceIn(0f, 359f), 0.62f, 1f).toArgb()))
                },
                valueRange = 0f..359f,
                colors = SliderDefaults.colors(
                    activeTrackColor = Color.Transparent,
                    inactiveTrackColor = Color.Transparent,
                    thumbColor = MaterialTheme.colorScheme.onBackground,
                ),
                modifier = Modifier.semantics { contentDescription = anyLabel },
            )
        }

        PistaHeading(stringResource(R.string.colors_base))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PistaBase.entries.forEach { base ->
                val isSelected = base == look.base
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .selectable(isSelected, role = Role.RadioButton) { useBase(base) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .background(base.pageColor, RoundedCornerShape(14.dp))
                            .border(
                                if (isSelected) 3.dp else 1.dp,
                                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                RoundedCornerShape(14.dp),
                            ),
                        Alignment.Center,
                    ) { Text("Aa", color = base.textColor, fontWeight = FontWeight.Bold, fontSize = 18.sp) }
                    Text(stringResource(base.label), fontSize = 13.sp, maxLines = 1, color = MaterialTheme.colorScheme.onBackground)
                }
            }
        }

        PistaHeading(stringResource(R.string.background_title))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                Text(stringResource(if (look.backgroundVersion == 0L) R.string.background_choose else R.string.background_change))
            }
            if (look.backgroundVersion != 0L) {
                OutlinedButton(onClick = settings::clearBackground) { Text(stringResource(R.string.background_remove)) }
            }
        }
        if (look.backgroundVersion != 0L) {
            val dimLabel = stringResource(R.string.background_dim)
            Text(dimLabel, fontSize = 14.sp, color = MaterialTheme.colorScheme.onBackground)
            Slider(
                value = look.backgroundDim,
                onValueChange = { settings.updateLook(look.copy(backgroundDim = it)) },
                valueRange = 0.4f..0.95f,
                modifier = Modifier.semantics { contentDescription = dimLabel },
            )
        }

        PistaSwitch(
            stringResource(R.string.colors_from_cover),
            stringResource(R.string.colors_from_cover_detail),
            uiState.globalNowPlayingThemeEnabled,
        ) { enabled ->
            settingsViewModel.setGlobalNowPlayingThemeEnabled(enabled)
            settingsViewModel.setPlayerThemePreference(if (enabled) ThemePreference.ALBUM_ART else ThemePreference.DYNAMIC)
        }
        TextButton(onClick = {
            settings.updateLook(PistaLook(backgroundVersion = look.backgroundVersion, backgroundDim = look.backgroundDim))
            settingsViewModel.setAppThemeMode(AppThemeMode.DARK)
        }) { Text(stringResource(R.string.colors_reset)) }
    }
}
