package com.pixel.player.pista

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.presentation.components.AlbumArtCollage
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The songs whose covers float over the library: others every time the app is opened. */
@HiltViewModel
class FloatingCoversViewModel @Inject constructor(musicRepository: MusicRepository) : ViewModel() {
    private val _songs = MutableStateFlow(chosen)
    val songs: StateFlow<ImmutableList<Song>> = _songs.asStateFlow()

    init {
        if (chosen.isEmpty()) viewModelScope.launch {
            // The first start still has to find the music.
            musicRepository.getSongCountFlow().first { it > 0 }
            chosen = musicRepository.getRandomSongs(40)
                .filter { !it.albumArtUriString.isNullOrBlank() }
                .distinctBy { it.albumArtUriString }
                .take(6)
                .toImmutableList()
            _songs.value = chosen
        }
    }

    companion object {
        private var chosen: ImmutableList<Song> = persistentListOf()

        fun chooseOthers() {
            chosen = persistentListOf()
        }
    }
}

private val CoversHeight = 250.dp

/** Puts the floating covers above a list. They fold away as it scrolls and return at its top. */
@OptIn(UnstableApi::class)
@Composable
internal fun FloatingCoversLayout(
    playerViewModel: PlayerViewModel,
    listState: LazyListState,
    isShown: Boolean,
    viewModel: FloatingCoversViewModel = hiltViewModel(),
    content: @Composable () -> Unit,
) {
    val songs by viewModel.songs.collectAsStateWithLifecycle()
    val collage by playerViewModel.homeCollageSettings.collectAsStateWithLifecycle()
    val fullHeight = with(LocalDensity.current) { CoversHeight.toPx() }
    var folded by remember { mutableFloatStateOf(if (listState.canScrollBackward) fullHeight else 0f) }
    val hasCovers = isShown && songs.size >= 3
    val connection = remember(listState, fullHeight) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // Down again only once the list itself is back at its top.
                if (available.y > 0f && listState.canScrollBackward) return Offset.Zero
                val next = (folded - available.y).coerceIn(0f, fullHeight)
                val used = folded - next
                folded = next
                return Offset(0f, used)
            }
        }
    }
    Column(if (hasCovers) Modifier.fillMaxSize().nestedScroll(connection) else Modifier.fillMaxSize()) {
        if (hasCovers) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clipToBounds()
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = fullHeight.roundToInt()))
                        val shown = (placeable.height - folded).roundToInt().coerceAtLeast(0)
                        layout(placeable.width, shown) { placeable.place(0, shown - placeable.height) }
                    }
            ) {
                AlbumArtCollage(
                    songs = songs,
                    modifier = Modifier.fillMaxWidth(),
                    height = CoversHeight,
                    padding = 12.dp,
                    pattern = collage.pattern,
                    motion = collage.motion,
                    spacing = collage.spacing,
                    animate = folded < fullHeight,
                    onSongClick = { playerViewModel.onSongListTapFromLibrary(it) },
                )
                val label = stringResource(R.string.music_shuffle_all)
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 20.dp, bottom = 12.dp)
                        .size(56.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(onClickLabel = label) { playerViewModel.shuffleAllSongs() },
                    Alignment.Center,
                ) { Icon(painterResource(R.drawable.rounded_shuffle_24), label, tint = MaterialTheme.colorScheme.onPrimary) }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
    }
}
