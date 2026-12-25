@file:OptIn(ExperimentalLayoutApi::class)

package com.pixel.player.presentation.screens

import android.net.Uri
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MicExternalOn
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Piano
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.window.core.layout.WindowSizeClass
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.components.ImageCropView
import com.pixel.player.data.model.PlaylistShapeType
import com.pixel.player.data.model.SmartPlaylistRule
import com.pixel.player.presentation.components.SongPickerBottomBar
import com.pixel.player.presentation.components.SongPickerSelectionPane
import com.pixel.player.presentation.selection.SongPickerSelection
import com.pixel.player.presentation.components.ConnectedToggleButtonRow
import com.pixel.player.presentation.components.DialogSystemBarsStyle
import com.pixel.player.presentation.components.rememberSyncedSliderState
import com.pixel.player.presentation.components.sliderSemantics
import com.pixel.player.ui.theme.RoundedSans
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import com.pixel.player.utils.shapes.RoundedStarShape
import com.pixel.player.utils.resolvePlaylistCoverContentColor
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Matrix
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Surface
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.sharedPlayerViewModel
import androidx.media3.common.util.UnstableApi
import androidx.compose.material3.MediumExtendedFloatingActionButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults


import kotlinx.coroutines.launch
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import com.pixel.player.R
import com.pixel.player.presentation.utils.rememberPickerLauncher
import kotlinx.collections.immutable.persistentListOf

data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
private fun smartPlaylistRuleTitle(rule: SmartPlaylistRule): String =
    stringResource(
        when (rule) {
            SmartPlaylistRule.TOP_PLAYED -> R.string.presentation_batch_f_smart_rule_top_played_title
            SmartPlaylistRule.RECENTLY_PLAYED -> R.string.presentation_batch_f_smart_rule_recently_played_title
            SmartPlaylistRule.FORGOTTEN_FAVORITES -> R.string.presentation_batch_f_smart_rule_forgotten_favorites_title
            SmartPlaylistRule.NEW_GEMS -> R.string.presentation_batch_f_smart_rule_new_gems_title
        }
    )

@Composable
private fun smartPlaylistRuleSubtitle(rule: SmartPlaylistRule): String =
    stringResource(
        when (rule) {
            SmartPlaylistRule.TOP_PLAYED -> R.string.presentation_batch_f_smart_rule_top_played_subtitle
            SmartPlaylistRule.RECENTLY_PLAYED -> R.string.presentation_batch_f_smart_rule_recently_played_subtitle
            SmartPlaylistRule.FORGOTTEN_FAVORITES -> R.string.presentation_batch_f_smart_rule_forgotten_favorites_subtitle
            SmartPlaylistRule.NEW_GEMS -> R.string.presentation_batch_f_smart_rule_new_gems_subtitle
        }
    )

private enum class PlaylistCreationMode {
    MANUAL,
    SMART
}

private val CropOffsetSaver = listSaver<Offset, Float>(
    save = { listOf(it.x, it.y) },
    restore = { (x, y) -> Offset(x, y) }
)

private val SongPickerSelectionSaver = listSaver<SongPickerSelection, String>(
    save = { selection -> selection.ids.toList() },
    restore = { ids -> SongPickerSelection(ids) }
)

@Composable
fun CreatePlaylistDialog(
    visible: Boolean,
    /** Whether the playlist is being saved; the dialog cannot create another one meanwhile. */
    isCreating: Boolean,
    onDismiss: () -> Unit,
    onCreate: (String, String?, Int?, String?, List<String>, Float, Float, Float, String?, Float?, Float?, Float?, Float?, String?) -> Unit
) {
    val transitionState = remember { MutableTransitionState(false) }
    transitionState.targetState = visible

    if (transitionState.currentState || transitionState.targetState) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            DialogSystemBarsStyle(background = MaterialTheme.colorScheme.surface)
            AnimatedVisibility(
                visibleState = transitionState,
                enter = slideInVertically(initialOffsetY = { it / 6 }) + fadeIn(animationSpec = tween(220)),
                exit = slideOutVertically(targetOffsetY = { it / 6 }) + fadeOut(animationSpec = tween(200)),
                label = "create_playlist_dialog"
            ) {
                CreatePlaylistContent(
                    isCreating = isCreating,
                    onDismiss = onDismiss,
                    onCreate = onCreate
                )
            }
        }
    }
}

@Composable
fun EditPlaylistDialog(
    visible: Boolean,
    currentName: String,
    currentImageUri: String?,
    currentColor: Int?,
    currentIconName: String?,
    currentShapeType: PlaylistShapeType?,
    currentShapeDetail1: Float?,
    currentShapeDetail2: Float?,
    currentShapeDetail3: Float?,
    currentShapeDetail4: Float?,
    onDismiss: () -> Unit,
    onSave: (String, String?, Int?, String?, Float, Float, Float, String?, Float?, Float?, Float?, Float?) -> Unit
) {
    val transitionState = remember { MutableTransitionState(false) }
    transitionState.targetState = visible

    if (transitionState.currentState || transitionState.targetState) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            DialogSystemBarsStyle(background = MaterialTheme.colorScheme.surface)
            AnimatedVisibility(
                visibleState = transitionState,
                enter = slideInVertically(initialOffsetY = { it / 6 }) + fadeIn(animationSpec = tween(220)),
                exit = slideOutVertically(targetOffsetY = { it / 6 }) + fadeOut(animationSpec = tween(200)),
                label = "edit_playlist_dialog"
            ) {
                 EditPlaylistContent(
                    initialName = currentName,
                    initialImageUri = currentImageUri,
                    initialColor = currentColor,
                    initialIconName = currentIconName,
                    initialShapeType = currentShapeType,
                    initialShapeDetail1 = currentShapeDetail1,
                    initialShapeDetail2 = currentShapeDetail2,
                    initialShapeDetail3 = currentShapeDetail3,
                    initialShapeDetail4 = currentShapeDetail4,
                    onDismiss = onDismiss,
                    onSave = onSave
                )
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun CreatePlaylistContent(
    isCreating: Boolean,
    onDismiss: () -> Unit,
    onCreate: (String, String?, Int?, String?, List<String>, Float, Float, Float, String?, Float?, Float?, Float?, Float?, String?) -> Unit,
    playerViewModel: PlayerViewModel = sharedPlayerViewModel()
) {
    val context = LocalContext.current

    var playlistName by rememberSaveable { mutableStateOf("") }
    
    var currentStep by rememberSaveable { mutableStateOf(0) }
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    var creationMode by rememberSaveable { mutableStateOf(PlaylistCreationMode.MANUAL) }
    var selectedSmartRule by rememberSaveable { mutableStateOf(SmartPlaylistRule.TOP_PLAYED) }
    
    val songSelection = rememberSaveable(saver = SongPickerSelectionSaver) { SongPickerSelection() }
    
    var selectedImageUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var showCropUi by rememberSaveable { mutableStateOf(false) }
    var imageBitmap by remember(selectedImageUri) { mutableStateOf<ImageBitmap?>(null) }

    var cropScale by rememberSaveable { androidx.compose.runtime.mutableFloatStateOf(1f) }
    var cropOffset by rememberSaveable(stateSaver = CropOffsetSaver) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }

    val defaultColor = MaterialTheme.colorScheme.primaryContainer.toArgb()
    var selectedColor by rememberSaveable { mutableStateOf<Int?>(defaultColor) }
    var selectedIconName by rememberSaveable { mutableStateOf<String?>("MusicNote") }

    var selectedShapeType by rememberSaveable { mutableStateOf(PlaylistShapeType.Circle) }
    
    var smoothRectCornerRadius by rememberSaveable { androidx.compose.runtime.mutableFloatStateOf(20f) }
    var smoothRectSmoothness by rememberSaveable { androidx.compose.runtime.mutableFloatStateOf(60f) }
    
    var starCurve by rememberSaveable { androidx.compose.runtime.mutableDoubleStateOf(0.15) }
    var starRotation by rememberSaveable { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var starScale by rememberSaveable { androidx.compose.runtime.mutableFloatStateOf(1f) }
    var starSides by rememberSaveable { androidx.compose.runtime.mutableIntStateOf(5) }

    LaunchedEffect(selectedImageUri) {
         if (selectedImageUri != null) {
             val loader = coil.Coil.imageLoader(context)
             val request = ImageRequest.Builder(context)
                 .data(selectedImageUri)
                 .size(1024, 1024)
                 .precision(coil.size.Precision.INEXACT)
                 .allowHardware(false)
                 .build()
             
             val result = loader.execute(request)
             val drawable = result.drawable
             if (drawable is android.graphics.drawable.BitmapDrawable) {
                 imageBitmap = drawable.bitmap.asImageBitmap()
             }
         } else {
             imageBitmap = null
             cropScale = 1f
             cropOffset = androidx.compose.ui.geometry.Offset.Zero
         }
    }

    val imagePickerLauncher = rememberPickerLauncher(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            selectedImageUri = it
            cropScale = 1f
            cropOffset = androidx.compose.ui.geometry.Offset.Zero
            showCropUi = true
        }
    }
    
    BackHandler(enabled = showCropUi || (currentStep == 1 && creationMode == PlaylistCreationMode.MANUAL)) {
        when {
            showCropUi -> showCropUi = false
            currentStep == 1 -> currentStep = 0
        }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    AnimatedContent(targetState = if (showCropUi) 2 else currentStep, label = "Title Animation") { displayStep ->
                        Text(
                            when (displayStep) {
                                2 -> stringResource(R.string.presentation_batch_f_edit_cover_title)
                                0 -> {
                                    if (creationMode == PlaylistCreationMode.SMART) {
                                        stringResource(R.string.presentation_batch_f_new_smart_playlist)
                                    } else {
                                        stringResource(R.string.presentation_batch_f_new_playlist)
                                    }
                                }
                                else -> stringResource(R.string.presentation_batch_f_add_songs)
                            },
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 24.sp,
                                textGeometricTransform = TextGeometricTransform(scaleX = 1.2f),
                            ),
                            fontFamily = RoundedSans,
                            fontWeight = FontWeight.Bold
                        )
                    }
                },
                navigationIcon = {
                    FilledIconButton(
                        modifier = Modifier.padding(start = 6.dp),
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        onClick = {
                            when {
                                showCropUi -> showCropUi = false
                                currentStep == 1 && creationMode == PlaylistCreationMode.MANUAL -> currentStep = 0
                                else -> onDismiss()
                            }
                        }
                    ) {
                        Icon(
                            if (showCropUi || (currentStep == 1 && creationMode == PlaylistCreationMode.MANUAL)) {
                                Icons.AutoMirrored.Rounded.ArrowBack
                            } else {
                                Icons.Rounded.Close
                            },
                            contentDescription = stringResource(R.string.presentation_batch_f_cd_back_or_cancel)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            )
        },
        floatingActionButton = {
            if (!showCropUi && !(currentStep == 1 && creationMode == PlaylistCreationMode.MANUAL)) {
                val canProceed = !isCreating && !(currentStep == 0 && playlistName.isBlank())
                val actionLabel = stringResource(
                    if (currentStep == 0 && creationMode == PlaylistCreationMode.MANUAL) {
                        R.string.presentation_batch_f_next
                    } else {
                        R.string.presentation_batch_f_create
                    }
                )
                MediumExtendedFloatingActionButton(
                    text = { Text(actionLabel) },
                    icon = { 
                        Icon(
                            if (currentStep == 0 && creationMode == PlaylistCreationMode.MANUAL) {
                                Icons.AutoMirrored.Rounded.ArrowForward
                            } else {
                                Icons.Rounded.Check
                            }, 
                            // The button hides its text from screen readers; the icon names it.
                            contentDescription = actionLabel
                        ) 
                    },
                    onClick = {
                        if (isCreating) return@MediumExtendedFloatingActionButton
                        if (currentStep == 0) {
                            if (playlistName.isNotBlank()) {
                                if (creationMode == PlaylistCreationMode.MANUAL) {
                                    currentStep = 1
                                } else {
                                    val imageUriString = if(selectedTab == 1) selectedImageUri?.toString() else null
                                    val color = if(selectedTab == 2) selectedColor else null
                                    val icon = if(selectedTab == 2) selectedIconName else null

                                    val scale = if(selectedTab == 1) cropScale else 1f
                                    val panX = if(selectedTab == 1) cropOffset.x else 0f
                                    val panY = if(selectedTab == 1) cropOffset.y else 0f

                                    val shapeTypeForSave = if (selectedTab == 2) selectedShapeType.name else null
                                    val (d1, d2, d3, d4) = if (selectedTab == 2) {
                                        when (selectedShapeType) {
                                            PlaylistShapeType.SmoothRect -> Quadruple(smoothRectCornerRadius, smoothRectSmoothness, 0f, 0f)
                                            PlaylistShapeType.Star -> Quadruple(starCurve.toFloat(), starRotation, starScale, starSides.toFloat())
                                            else -> Quadruple(0f, 0f, 0f, 0f)
                                        }
                                    } else Quadruple(null, null, null, null)

                                    onCreate(
                                        playlistName,
                                        imageUriString,
                                        color,
                                        icon,
                                        emptyList(),
                                        scale,
                                        panX,
                                        panY,
                                        shapeTypeForSave,
                                        d1, d2, d3, d4,
                                        selectedSmartRule.storageKey
                                    )
                                }
                            }
                        } else {
                            val imageUriString = if(selectedTab == 1) selectedImageUri?.toString() else null
                            val color = if(selectedTab == 2) selectedColor else null
                            val icon = if(selectedTab == 2) selectedIconName else null
                            
                            val scale = if(selectedTab == 1) cropScale else 1f
                            val panX = if(selectedTab == 1) cropOffset.x else 0f
                            val panY = if(selectedTab == 1) cropOffset.y else 0f
                            
                            val shapeTypeForSave = if (selectedTab == 2) selectedShapeType.name else null
                            val (d1, d2, d3, d4) = if (selectedTab == 2) {
                                when (selectedShapeType) {
                                    PlaylistShapeType.SmoothRect -> Quadruple(smoothRectCornerRadius, smoothRectSmoothness, 0f, 0f)
                                    PlaylistShapeType.Star -> Quadruple(starCurve.toFloat(), starRotation, starScale, starSides.toFloat())
                                    else -> Quadruple(0f, 0f, 0f, 0f)
                                }
                            } else Quadruple(null, null, null, null)

                            onCreate(
                                playlistName, 
                                imageUriString, 
                                color, 
                                icon, 
                                songSelection.ids.toList(),
                                scale,
                                panX,
                                panY,
                                shapeTypeForSave,
                                d1, d2, d3, d4,
                                null
                            )
                        }
                    },
                    expanded = true,
                    shape = CircleShape,
                    modifier = Modifier
                        .padding(bottom = 8.dp, end = 8.dp)
                        .height(56.dp),
                    containerColor = if (canProceed) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = if (canProceed) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
                )
            }
        },
        bottomBar = {
            if (currentStep == 1 && creationMode == PlaylistCreationMode.MANUAL) {
                SongPickerBottomBar(
                    confirmLabel = stringResource(R.string.presentation_batch_f_create),
                    confirmDescription = stringResource(R.string.presentation_batch_f_create),
                    enabled = !isCreating,
                    playerViewModel = playerViewModel,
                    onConfirm = {
                        val imageUriString = if (selectedTab == 1) selectedImageUri?.toString() else null
                        val color = if (selectedTab == 2) selectedColor else null
                        val icon = if (selectedTab == 2) selectedIconName else null

                        val scale = if (selectedTab == 1) cropScale else 1f
                        val panX = if (selectedTab == 1) cropOffset.x else 0f
                        val panY = if (selectedTab == 1) cropOffset.y else 0f

                        val shapeTypeForSave = if (selectedTab == 2) selectedShapeType.name else null
                        val (d1, d2, d3, d4) = if (selectedTab == 2) {
                            when (selectedShapeType) {
                                PlaylistShapeType.SmoothRect -> Quadruple(smoothRectCornerRadius, smoothRectSmoothness, 0f, 0f)
                                PlaylistShapeType.Star -> Quadruple(starCurve.toFloat(), starRotation, starScale, starSides.toFloat())
                                else -> Quadruple(0f, 0f, 0f, 0f)
                            }
                        } else Quadruple(null, null, null, null)

                        onCreate(
                            playlistName,
                            imageUriString,
                            color,
                            icon,
                            songSelection.ids.toList(),
                            scale,
                            panX,
                            panY,
                            shapeTypeForSave,
                            d1, d2, d3, d4,
                            null
                        )
                    }
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.surface
    ) { paddingValues ->
        val stepStates = rememberSaveableStateHolder()
        AnimatedContent(
            targetState = currentStep,
            transitionSpec = {
                val towards = if (targetState > initialState) SlideDirection.Start else SlideDirection.End
                slideIntoContainer(towards) + fadeIn() togetherWith slideOutOfContainer(towards) + fadeOut()
            },
            modifier = Modifier.padding(top = paddingValues.calculateTopPadding()),
            label = "Step Transition"
        ) { step ->
            // Going back a step finds its search and scroll position as they were.
            stepStates.SaveableStateProvider(step) {
                if (step == 0) {
                     PlaylistFormContent(
                         playlistName = playlistName,
                         onNameChange = { playlistName = it },
                         selectedTab = selectedTab,
                         onTabChange = { selectedTab = it },
                         selectedImageUri = selectedImageUri,
                         showCropUi = showCropUi,
                         onShowCropUiChange = { showCropUi = it },
                         cropScale = cropScale,
                         onCropScaleChange = { cropScale = it },
                         cropOffset = cropOffset,
                         onCropOffsetChange = { cropOffset = it },
                         imageBitmap = imageBitmap,
                         imagePickerLauncher = imagePickerLauncher,
                         selectedColor = selectedColor,
                         onColorChange = { selectedColor = it },
                         selectedIconName = selectedIconName,
                         onIconChange = { selectedIconName = it },
                         selectedShapeType = selectedShapeType,
                         onShapeTypeChange = { selectedShapeType = it },
                         smoothRectCornerRadius = smoothRectCornerRadius,
                         onSmoothRectCornerRadiusChange = { smoothRectCornerRadius = it },
                         smoothRectSmoothness = smoothRectSmoothness,
                         onSmoothRectSmoothnessChange = { smoothRectSmoothness = it },
                         starSides = starSides,
                         onStarSidesChange = { starSides = it },
                         starCurve = starCurve,
                         onStarCurveChange = { starCurve = it },
                         starRotation = starRotation,
                         onStarRotationChange = { starRotation = it },
                         starScale = starScale,
                         onStarScaleChange = { starScale = it },
                         creationMode = creationMode,
                         onCreationModeChange = { creationMode = it },
                         selectedSmartRule = selectedSmartRule,
                         onSmartRuleChange = { selectedSmartRule = it },
                         onImageUriChange = { selectedImageUri = it }
                     )
                } else {
                    SongPickerSelectionPane(
                        selection = songSelection,
                        modifier = Modifier
                            .fillMaxSize()
                            .imePadding(),
                        contentPadding = PaddingValues(top = 8.dp, bottom = paddingValues.calculateBottomPadding()),
                        playerViewModel = playerViewModel
                    )
                }
            }
        }
    }
}

@Composable
fun EditPlaylistContent(
    initialName: String,
    initialImageUri: String?,
    initialColor: Int?,
    initialIconName: String?,
    initialShapeType: PlaylistShapeType?,
    initialShapeDetail1: Float?,
    initialShapeDetail2: Float?,
    initialShapeDetail3: Float?,
    initialShapeDetail4: Float?,
    onDismiss: () -> Unit,
    onSave: (String, String?, Int?, String?, Float, Float, Float, String?, Float?, Float?, Float?, Float?) -> Unit
) {
    val context = LocalContext.current
    
    var playlistName by rememberSaveable { mutableStateOf(initialName) }
    
    var selectedTab by rememberSaveable { 
        mutableStateOf(
            when {
                initialImageUri != null -> 1 
                initialColor != null || initialIconName != null -> 2
                else -> 0
            }
        )
    }

    var selectedImageUri by rememberSaveable { mutableStateOf<Uri?>(initialImageUri?.let { Uri.parse(it) }) }
    var showCropUi by rememberSaveable { mutableStateOf(false) }
    var imageBitmap by remember(selectedImageUri) { mutableStateOf<ImageBitmap?>(null) }
    
    var cropScale by rememberSaveable { androidx.compose.runtime.mutableFloatStateOf(1f) }
    var cropOffset by rememberSaveable(stateSaver = CropOffsetSaver) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }

    val defaultColor = MaterialTheme.colorScheme.primaryContainer.toArgb()
    var selectedColor by rememberSaveable { mutableStateOf(initialColor ?: defaultColor) }
    var selectedIconName by rememberSaveable { mutableStateOf(initialIconName ?: "MusicNote") }

    var selectedShapeType by rememberSaveable { mutableStateOf(initialShapeType ?: PlaylistShapeType.Circle) }
    
    var smoothRectCornerRadius by rememberSaveable { androidx.compose.runtime.mutableFloatStateOf(initialShapeDetail1 ?: 20f) }
    var smoothRectSmoothness by rememberSaveable { androidx.compose.runtime.mutableFloatStateOf(initialShapeDetail2 ?: 60f) }
    
    var starCurve by rememberSaveable { androidx.compose.runtime.mutableDoubleStateOf(initialShapeDetail1?.toDouble() ?: 0.15) }
    var starRotation by rememberSaveable { androidx.compose.runtime.mutableFloatStateOf(initialShapeDetail2 ?: 0f) }
    var starScale by rememberSaveable { androidx.compose.runtime.mutableFloatStateOf(initialShapeDetail3 ?: 1f) }
    var starSides by rememberSaveable { androidx.compose.runtime.mutableIntStateOf(initialShapeDetail4?.toInt() ?: 5) }

    val searchQuery = ""

    LaunchedEffect(selectedImageUri) {
         if (selectedImageUri != null) {
             val loader = coil.Coil.imageLoader(context)
             val request = ImageRequest.Builder(context)
                 .data(selectedImageUri)
                 .size(1024, 1024)
                 .precision(coil.size.Precision.INEXACT)
                 .allowHardware(false)
                 .build()
             val result = loader.execute(request)
             val drawable = result.drawable
             if (drawable is android.graphics.drawable.BitmapDrawable) {
                 imageBitmap = drawable.bitmap.asImageBitmap()
             }
         } else {
             imageBitmap = null
             cropScale = 1f
             cropOffset = androidx.compose.ui.geometry.Offset.Zero
         }
    }

    val imagePickerLauncher = rememberPickerLauncher(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            selectedImageUri = it
            cropScale = 1f
            cropOffset = androidx.compose.ui.geometry.Offset.Zero
            showCropUi = true
            selectedTab = 1
        }
    }

    BackHandler(enabled = showCropUi) {
        showCropUi = false
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        stringResource(R.string.presentation_batch_f_edit_playlist),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 24.sp,
                            textGeometricTransform = TextGeometricTransform(scaleX = 1.2f),
                        ),
                        fontFamily = RoundedSans,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    FilledIconButton(
                        modifier = Modifier.padding(start = 6.dp),
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        onClick = {
                            if (showCropUi) showCropUi = false else onDismiss()
                        }
                    ) {
                        Icon(
                            if (showCropUi) Icons.AutoMirrored.Rounded.ArrowBack else Icons.Rounded.Close,
                            contentDescription = stringResource(if (showCropUi) R.string.presentation_batch_f_cd_back_or_cancel else R.string.presentation_batch_f_cd_close)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            )
        },
        floatingActionButton = {
            if (!showCropUi) {
                MediumExtendedFloatingActionButton(
                    text = { Text(stringResource(R.string.presentation_batch_f_save)) },
                    icon = { Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.presentation_batch_f_save)) },
                    onClick = {
                        if (playlistName.isBlank()) return@MediumExtendedFloatingActionButton
                        val imageUriString = if(selectedTab == 1) selectedImageUri?.toString() else null
                        val color = if(selectedTab == 2) selectedColor else null
                        val icon = if(selectedTab == 2) selectedIconName else null
                        
                        val scale = if(selectedTab == 1) cropScale else 1f
                        val panX = if(selectedTab == 1) cropOffset.x else 0f
                        val panY = if(selectedTab == 1) cropOffset.y else 0f
                        
                        val shapeTypeForSave = if (selectedTab == 2) selectedShapeType.name else null
                        val (d1, d2, d3, d4) = if (selectedTab == 2) {
                            when (selectedShapeType) {
                                PlaylistShapeType.SmoothRect -> Quadruple(smoothRectCornerRadius, smoothRectSmoothness, 0f, 0f)
                                PlaylistShapeType.Star -> Quadruple(starCurve.toFloat(), starRotation, starScale, starSides.toFloat())
                                else -> Quadruple(0f, 0f, 0f, 0f)
                            }
                        } else Quadruple(null, null, null, null)

                        onSave(
                            playlistName,
                            imageUriString,
                            color,
                            icon,
                            scale,
                            panX,
                            panY,
                            shapeTypeForSave,
                            d1, d2, d3, d4
                        )
                    },
                    expanded = true,
                    shape = CircleShape,
                    modifier = Modifier
                        .padding(bottom = 8.dp, end = 8.dp)
                        .height(56.dp),
                    containerColor = if (playlistName.isBlank()) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = if (playlistName.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f) else MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.surface
    ) { paddingValues ->
         PlaylistFormContent(
             modifier = Modifier.padding(top = paddingValues.calculateTopPadding()),
             playlistName = playlistName,
             onNameChange = { playlistName = it },
             selectedTab = selectedTab,
             onTabChange = { selectedTab = it },
             selectedImageUri = selectedImageUri,
             showCropUi = showCropUi,
             onShowCropUiChange = { showCropUi = it },
             cropScale = cropScale,
             onCropScaleChange = { cropScale = it },
             cropOffset = cropOffset,
             onCropOffsetChange = { cropOffset = it },
             imageBitmap = imageBitmap,
             imagePickerLauncher = imagePickerLauncher,
             selectedColor = selectedColor,
             onColorChange = { selectedColor = it },
             selectedIconName = selectedIconName,
             onIconChange = { selectedIconName = it },
             selectedShapeType = selectedShapeType,
             onShapeTypeChange = { selectedShapeType = it },
             smoothRectCornerRadius = smoothRectCornerRadius,
             onSmoothRectCornerRadiusChange = { smoothRectCornerRadius = it },
             smoothRectSmoothness = smoothRectSmoothness,
             onSmoothRectSmoothnessChange = { smoothRectSmoothness = it },
             starSides = starSides,
             onStarSidesChange = { starSides = it },
             starCurve = starCurve,
             onStarCurveChange = { starCurve = it },
             starRotation = starRotation,
             onStarRotationChange = { starRotation = it },
             starScale = starScale,
             onStarScaleChange = { starScale = it },
             showCreationModeSelector = false,
             creationMode = PlaylistCreationMode.MANUAL,
             onCreationModeChange = { },
             selectedSmartRule = SmartPlaylistRule.TOP_PLAYED,
             onSmartRuleChange = { },
             onImageUriChange = { selectedImageUri = it }
         )
    }
}


@kotlin.OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlaylistFormContent(
    modifier: Modifier = Modifier,
    playlistName: String,
    onNameChange: (String) -> Unit,
    selectedTab: Int,
    onTabChange: (Int) -> Unit,
    selectedImageUri: Uri?,
    showCropUi: Boolean,
    onShowCropUiChange: (Boolean) -> Unit,
    cropScale: Float,
    onCropScaleChange: (Float) -> Unit,
    cropOffset: androidx.compose.ui.geometry.Offset,
    onCropOffsetChange: (androidx.compose.ui.geometry.Offset) -> Unit,
    imageBitmap: ImageBitmap?,
    imagePickerLauncher: androidx.activity.result.ActivityResultLauncher<String>,
    selectedColor: Int?,
    onColorChange: (Int) -> Unit,
    selectedIconName: String?,
    onIconChange: (String) -> Unit,
    selectedShapeType: PlaylistShapeType,
    onShapeTypeChange: (PlaylistShapeType) -> Unit,
    smoothRectCornerRadius: Float,
    onSmoothRectCornerRadiusChange: (Float) -> Unit,
    smoothRectSmoothness: Float,
    onSmoothRectSmoothnessChange: (Float) -> Unit,
    starSides: Int,
    onStarSidesChange: (Int) -> Unit,
    starCurve: Double,
    onStarCurveChange: (Double) -> Unit,
    starRotation: Float,
    onStarRotationChange: (Float) -> Unit,
    starScale: Float,
    onStarScaleChange: (Float) -> Unit,
    showCreationModeSelector: Boolean = true,
    creationMode: PlaylistCreationMode,
    onCreationModeChange: (PlaylistCreationMode) -> Unit,
    selectedSmartRule: SmartPlaylistRule,
    onSmartRuleChange: (SmartPlaylistRule) -> Unit,
    onImageUriChange: (Uri?) -> Unit
) {
    if (showCropUi) {
         Box(
             modifier = modifier
                 .fillMaxSize()
                 .padding(16.dp)
                 .clip(RoundedCornerShape(24.dp))
                 .background(MaterialTheme.colorScheme.surface)
         ) {
             if (imageBitmap != null) {
                 val instructions = @Composable {
                     Text(
                         text = stringResource(R.string.presentation_batch_f_adjust_cover_title),
                         style = MaterialTheme.typography.headlineSmall,
                         textAlign = TextAlign.Center,
                         modifier = Modifier.padding(horizontal = 24.dp)
                     )
                     Spacer(Modifier.height(8.dp))
                     Text(
                         text = stringResource(R.string.presentation_batch_f_adjust_cover_hint),
                         style = MaterialTheme.typography.bodySmall,
                         color = MaterialTheme.colorScheme.onSurfaceVariant,
                         textAlign = TextAlign.Center,
                         modifier = Modifier.padding(horizontal = 32.dp)
                     )
                 }
                 // The largest square the space has room for, so it never runs over the rest.
                 val cropArea = @Composable { areaModifier: Modifier ->
                     Box(modifier = areaModifier, contentAlignment = Alignment.Center) {
                         Box(
                             modifier = Modifier
                                 .aspectRatio(1f)
                                 .padding(16.dp)
                                 .clip(RoundedCornerShape(32.dp))
                         ) {
                             ImageCropView(
                                 imageBitmap = imageBitmap,
                                 modifier = Modifier.fillMaxSize(),
                                 scale = cropScale,
                                 pan = cropOffset,
                                 enabled = true,
                                 onCrop = { scale, pan ->
                                     onCropScaleChange(scale)
                                     onCropOffsetChange(pan)
                                 }
                             )
                         }
                     }
                 }
                 val doneButton = @Composable { buttonModifier: Modifier ->
                     Button(
                         onClick = { onShowCropUiChange(false) },
                         modifier = buttonModifier
                             .padding(24.dp)
                             .heightIn(min = 56.dp),
                         shape = CircleShape
                     ) {
                         Icon(Icons.Rounded.Check, contentDescription = null)
                         Spacer(Modifier.width(8.dp))
                         Text(stringResource(R.string.presentation_batch_f_done))
                     }
                 }

                 // In a short window, such as a phone in landscape, the text would leave the photo no room.
                 if (LocalConfiguration.current.screenHeightDp < 480) {
                     Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                         cropArea(Modifier.weight(1f).fillMaxHeight())
                         Column(
                             modifier = Modifier
                                 .weight(1f)
                                 .verticalScroll(rememberScrollState()),
                             horizontalAlignment = Alignment.CenterHorizontally
                         ) {
                             instructions()
                             doneButton(Modifier)
                         }
                     }
                 } else {
                     Column(
                         modifier = Modifier.fillMaxSize(),
                         horizontalAlignment = Alignment.CenterHorizontally
                     ) {
                         Spacer(Modifier.height(32.dp))
                         instructions()
                         cropArea(Modifier.weight(1f).fillMaxWidth())
                         doneButton(Modifier.align(Alignment.End))
                     }
                 }
             } else {
                 ContainedLoadingIndicator(modifier = Modifier.align(Alignment.Center))
             }
         }
         return
    }

    val coverPreview: @Composable () -> Unit = {
        AnimatedContent(
             targetState = selectedTab,
             transitionSpec = {
                 fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(220))
             },
             label = "preview_transition",
             modifier = Modifier
                 .fillMaxWidth()
                 .padding(top = 8.dp, bottom = 4.dp)
        ) { targetTab ->
             Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp),
                contentAlignment = Alignment.Center
            ) {
                when (targetTab) {
                    0 -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(180.dp)
                                    .clip(RoundedCornerShape(32.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                contentAlignment = Alignment.Center
                            ) {
                                 Icon(
                                    Icons.Rounded.GridView,
                                    contentDescription = null,
                                    modifier = Modifier.size(80.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                            Text(
                                stringResource(R.string.presentation_batch_f_auto_generated_collage),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    1 -> {
                         if (imageBitmap != null) {
                             Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                 Box(
                                    modifier = Modifier
                                        .size(180.dp)
                                        .clip(RoundedCornerShape(32.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                 ) {
                                     ImageCropView(
                                         imageBitmap = imageBitmap,
                                         modifier = Modifier.fillMaxSize(),
                                         scale = cropScale,
                                         pan = cropOffset,
                                         enabled = false,
                                         onCrop = { _, _ -> }
                                     )
                                 }
                                 Spacer(Modifier.height(12.dp))
                                 Row(
                                     horizontalArrangement = Arrangement.spacedBy(8.dp),
                                     modifier = Modifier.padding(horizontal = 16.dp)
                                 ) {
                                     FilledTonalButton(
                                         onClick = { imagePickerLauncher.launch("image/*") },
                                         contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                         modifier = Modifier.heightIn(min = 40.dp).weight(1f)
                                     ) {
                                         Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                                         Spacer(Modifier.width(8.dp))
                                         Text(stringResource(R.string.presentation_batch_f_change), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                     }
                                     Button(
                                         onClick = { onImageUriChange(null) },
                                         contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                         modifier = Modifier.heightIn(min = 40.dp).weight(1f),
                                         colors = ButtonDefaults.buttonColors(
                                             containerColor = MaterialTheme.colorScheme.error,
                                             contentColor = MaterialTheme.colorScheme.onError
                                         )
                                     ) {
                                         Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                                         Spacer(Modifier.width(8.dp))
                                         Text(stringResource(R.string.presentation_batch_f_remove), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                     }
                                 }
                             }
                         } else {
                             Box(
                                modifier = Modifier
                                    .size(180.dp)
                                    .clip(RoundedCornerShape(32.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                    .clickable { imagePickerLauncher.launch("image/*") },
                                contentAlignment = Alignment.Center
                             ) {
                                 Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                     Icon(
                                         Icons.Rounded.AddPhotoAlternate,
                                         contentDescription = stringResource(R.string.presentation_batch_f_cd_add_photo),
                                         modifier = Modifier.size(56.dp),
                                         tint = MaterialTheme.colorScheme.primary
                                     )
                                     Spacer(Modifier.height(12.dp))
                                     Text(stringResource(R.string.presentation_batch_f_pick_image), style = MaterialTheme.typography.titleSmall)
                                 }
                             }
                         }
                    }
                    2 -> {
                         AnimatedContent(
                             targetState = selectedShapeType,
                             transitionSpec = {
                                 fadeIn(animationSpec = tween(300)) + scaleIn(initialScale = 0.8f) togetherWith 
                                 fadeOut(animationSpec = tween(300)) + scaleOut(targetScale = 0.8f)
                             },
                             label = "shape_transition"
                         ) { currentShapeType ->
                             val currentShape: Shape = when(currentShapeType) {
                                 PlaylistShapeType.Circle -> CircleShape
                                 PlaylistShapeType.SmoothRect -> AbsoluteSmoothCornerShape(
                                     cornerRadiusTL = smoothRectCornerRadius.dp,
                                     smoothnessAsPercentTR = smoothRectSmoothness.toInt(),
                                     cornerRadiusTR = smoothRectCornerRadius.dp,
                                     smoothnessAsPercentTL = smoothRectSmoothness.toInt(),
                                     cornerRadiusBR = smoothRectCornerRadius.dp,
                                     smoothnessAsPercentBR = smoothRectSmoothness.toInt(),
                                     cornerRadiusBL = smoothRectCornerRadius.dp,
                                     smoothnessAsPercentBL = smoothRectSmoothness.toInt(),
                                 )
                                 PlaylistShapeType.RotatedPill -> {
                                     androidx.compose.foundation.shape.GenericShape { size, _ ->
                                         val w = size.width
                                         val h = size.height
                                         val pillW = w * 0.75f
                                         val offset = (w - pillW) / 2
                                         addRoundRect(RoundRect(offset, 0f, offset + pillW, h, CornerRadius(pillW/2, pillW/2)))
                                     }
                                 }
                                 PlaylistShapeType.Star -> RoundedStarShape(
                                     sides = starSides,
                                     curve = starCurve,
                                     rotation = starRotation
                                 )
                             }
                             
                             val shapeMod = if(currentShapeType == PlaylistShapeType.RotatedPill) Modifier.graphicsLayer(rotationZ = 45f) else Modifier
                             val iconMod = if(currentShapeType == PlaylistShapeType.RotatedPill) Modifier.graphicsLayer(rotationZ = -45f) else Modifier
                             val scaleMod = if(currentShapeType == PlaylistShapeType.Star) Modifier.graphicsLayer(scaleX = starScale, scaleY = starScale) else Modifier

                             Box(
                                 modifier = Modifier
                                     .size(180.dp)
                                     .then(scaleMod)
                                     .then(shapeMod)
                                     .clip(currentShape)
                                     .background(selectedColor?.let { Color(it) }
                                         ?: MaterialTheme.colorScheme.primaryContainer),
                                 contentAlignment = Alignment.Center
                             ) {
                                 if (selectedIconName != null) {
                                     val icon = getIconByName(selectedIconName) ?: Icons.Rounded.MusicNote
                                     Icon(
                                         imageVector = icon,
                                         contentDescription = null,
                                         modifier = Modifier
                                             .size(80.dp)
                                             .then(iconMod),
                                         tint = selectedColor?.let { getThemeContentColor(it, MaterialTheme.colorScheme) } 
                                               ?: MaterialTheme.colorScheme.onPrimaryContainer
                                     )
                                 }
                             }
                         }
                    }
                }
            }
        }
    }

    // A short window has no room to keep the preview above the options, so it scrolls with them.
    val isShortWindow = !currentWindowAdaptiveInfoV2().windowSizeClass
        .isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)

    Column(modifier = modifier
        .fillMaxSize()
        .imePadding()) {
        if (!isShortWindow) coverPreview()

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (isShortWindow) coverPreview()

            OutlinedTextField(
                value = playlistName,
                onValueChange = onNameChange,
                placeholder = { Text(stringResource(R.string.presentation_batch_f_playlist_name_label)) },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp),
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent
                )
            )
            
            Spacer(modifier = Modifier.height(8.dp))

            if (showCreationModeSelector) {
                val creationModes = persistentListOf(
                    stringResource(R.string.presentation_batch_f_creation_mode_manual),
                    stringResource(R.string.presentation_batch_f_creation_mode_smart)
                )
                ConnectedToggleButtonRow(
                    labels = creationModes,
                    selectedIndex = if (creationMode == PlaylistCreationMode.SMART) 1 else 0,
                    onSelect = { index ->
                        onCreationModeChange(
                            if (index == 1) PlaylistCreationMode.SMART else PlaylistCreationMode.MANUAL
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp)
                )
            }

            AnimatedVisibility(visible = creationMode == PlaylistCreationMode.SMART) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.presentation_batch_f_smart_rule),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SmartPlaylistRule.entries.forEach { rule ->
                            FilterChip(
                                selected = selectedSmartRule == rule,
                                onClick = { onSmartRuleChange(rule) },
                                label = { Text(smartPlaylistRuleTitle(rule)) },
                                shape = CircleShape
                            )
                        }
                    }

                    Text(
                        text = smartPlaylistRuleSubtitle(selectedSmartRule),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            val tabs = persistentListOf(
                stringResource(R.string.presentation_batch_f_tab_default),
                stringResource(R.string.presentation_batch_f_tab_image),
                stringResource(R.string.presentation_batch_f_tab_icon)
            )
            ConnectedToggleButtonRow(
                labels = tabs,
                selectedIndex = selectedTab,
                onSelect = onTabChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp)
            )
        
            AnimatedVisibility(visible = selectedTab == 2) {
                 Column(
                     modifier = Modifier.padding(top = 14.dp),
                     verticalArrangement = Arrangement.spacedBy(16.dp)
                 ) {
                     Text(
                         modifier = Modifier.padding(start = 22.dp),
                         text = stringResource(R.string.presentation_batch_f_background_color),
                         style = MaterialTheme.typography.titleSmall,
                         color = MaterialTheme.colorScheme.onSurfaceVariant
                     )
                     
                     val colors = listOf( 
                         MaterialTheme.colorScheme.primary.toArgb(),
                         MaterialTheme.colorScheme.primaryContainer.toArgb(),
                         MaterialTheme.colorScheme.secondary.toArgb(),
                         MaterialTheme.colorScheme.secondaryContainer.toArgb(),
                         MaterialTheme.colorScheme.tertiary.toArgb(),
                         MaterialTheme.colorScheme.tertiaryContainer.toArgb(),
                         MaterialTheme.colorScheme.error.toArgb(),
                         MaterialTheme.colorScheme.errorContainer.toArgb(),
                         MaterialTheme.colorScheme.surfaceContainerHigh.toArgb(),
                         MaterialTheme.colorScheme.inverseSurface.toArgb()
                     )
                     
                     FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                     ) {
                         colors.forEach { color ->
                             val isSelected = selectedColor == color
                             val cornerRadius by animateDpAsState(targetValue = if (isSelected) 12.dp else 24.dp, label = "CornerRadius")
                             
                             Box(
                                 modifier = Modifier
                                     .size(52.dp)
                                    .clip(RoundedCornerShape(cornerRadius))
                                     .background(if (isSelected) Color(color) else Color.Transparent)
                                    .border(
                                        width = if (isSelected) 3.dp else 0.dp,
                                        color = if (isSelected) Color(color) else Color.Transparent,
                                        shape = RoundedCornerShape(cornerRadius)
                                    ),
                                 contentAlignment = Alignment.Center
                             ) {
                                  Box(
                                     modifier = Modifier
                                         .size(if (isSelected) 42.dp else 48.dp)
                                        .clip(RoundedCornerShape(if (isSelected) 8.dp else cornerRadius))
                                        .background(Color(color))
                                         .clickable { onColorChange(color) }
                                  )
                             }
                         }
                         CustomCoverColorSwatch(
                             customColor = selectedColor?.takeIf { it !in colors },
                             onColorChange = onColorChange
                         )
                     }
                     
                     Spacer(Modifier.height(8.dp))

                     Text(
                         modifier = Modifier.padding(start = 22.dp),
                         text = stringResource(R.string.presentation_batch_f_icon_symbol),
                         style = MaterialTheme.typography.titleSmall,
                         color = MaterialTheme.colorScheme.onSurfaceVariant
                     )

                     val icons = listOf(
                        "MusicNote", "Headphones", "Album", "Mic", "Speaker", "Favorite", "Piano", "Queue"
                     )
                     
                     FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                     ) {
                         icons.forEach { iconName ->
                             val isSelected = selectedIconName == iconName
                             val cornerRadius by animateDpAsState(targetValue = if (isSelected) 12.dp else 24.dp, label = "CornerRadius")

                             Box(
                                 modifier = Modifier
                                     .size(52.dp)
                                     .clip(RoundedCornerShape(cornerRadius))
                                     .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
                                     .clickable { onIconChange(iconName) },
                                 contentAlignment = Alignment.Center
                             ) {
                                 Icon(
                                     imageVector = getIconByName(iconName) ?: Icons.Rounded.MusicNote,
                                     contentDescription = null,
                                     tint = if(isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                 )
                             }
                         }
                     }

                     Spacer(Modifier.height(16.dp))

                     Text(
                         modifier = Modifier.padding(start = 22.dp),
                         text = stringResource(R.string.presentation_batch_f_shape_style),
                         style = MaterialTheme.typography.titleSmall,
                         color = MaterialTheme.colorScheme.onSurfaceVariant
                     )

                     LazyRow(
                         modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                         horizontalArrangement = Arrangement.spacedBy(2.dp),
                         contentPadding = PaddingValues(horizontal = 16.dp)
                     ) {
                         item {
                             PlaylistShapeType.entries.forEach { shapeType ->
                                 val isSelected = selectedShapeType == shapeType
                                 val previewShape = when(shapeType) {
                                     PlaylistShapeType.Circle -> CircleShape
                                     PlaylistShapeType.SmoothRect -> AbsoluteSmoothCornerShape(12.dp, 60, 12.dp, 60, 12.dp, 60, 12.dp, 60)
                                     PlaylistShapeType.RotatedPill -> androidx.compose.foundation.shape.GenericShape { size, _ ->
                                         val w = size.width
                                         val h = size.height
                                         val pillW = w * 0.75f
                                         val offset = (w - pillW) / 2
                                         addRoundRect(RoundRect(offset, 0f, offset + pillW, h, CornerRadius(pillW/2, pillW/2)))
                                     }
                                     PlaylistShapeType.Star -> RoundedStarShape(5, 0.15, 0f)
                                 }

                                 val rotationM = if(shapeType == PlaylistShapeType.RotatedPill) Modifier.graphicsLayer(rotationZ = 45f) else Modifier
                                 val cornerRadius by animateDpAsState(targetValue = if (isSelected) 12.dp else 24.dp, label = "CornerRadius")

                                 Row(modifier = Modifier.padding(2.dp)) {
                                     Spacer(Modifier.width(2.dp))
                                     Column(
                                         horizontalAlignment = Alignment.CenterHorizontally,
                                         modifier = Modifier
                                             .clip(RoundedCornerShape(cornerRadius))
                                             .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
                                             .clickable { onShapeTypeChange(shapeType) }
                                             .padding(12.dp)
                                     ) {
                                         Box(
                                             modifier = Modifier
                                                 .size(50.dp)
                                                 .then(rotationM)
                                                 .clip(previewShape)
                                                 .background(if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant),
                                             contentAlignment = Alignment.Center
                                         ) {}
                                     }
                                     Spacer(Modifier.width(2.dp))
                                 }
                             }
                         }
                     }
                     
                     AnimatedVisibility(visible = selectedShapeType == PlaylistShapeType.SmoothRect) {
                         Column(
                             modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp),
                             verticalArrangement = Arrangement.spacedBy(16.dp)
                         ) {
                             Text(stringResource(R.string.presentation_batch_f_shape_parameters), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                             ShapeParameterCard(stringResource(R.string.presentation_batch_f_corner_radius), smoothRectCornerRadius, 0f..50f, onSmoothRectCornerRadiusChange, { it.toInt().toString() })
                             ShapeParameterCard(stringResource(R.string.presentation_batch_f_smoothness), smoothRectSmoothness, 0f..100f, onSmoothRectSmoothnessChange, { "${it.toInt()}%" })
                         }
                     }
                     
                     AnimatedVisibility(visible = selectedShapeType == PlaylistShapeType.Star) {
                         Column(
                             modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp),
                             verticalArrangement = Arrangement.spacedBy(16.dp)
                         ) {
                             Text(stringResource(R.string.presentation_batch_f_shape_parameters), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                             ShapeParameterCard(stringResource(R.string.presentation_batch_f_sides), starSides.toFloat(), 3f..20f, { onStarSidesChange(it.roundToInt().coerceIn(3, 20)) }, { it.roundToInt().toString() }, steps = 16)
                             ShapeParameterCard(stringResource(R.string.presentation_batch_f_curve), starCurve.toFloat(), 0f..0.5f, { onStarCurveChange(it.toDouble()) }, { String.format(Locale.US, "%.2f", it) })
                             ShapeParameterCard(stringResource(R.string.presentation_batch_f_rotation), starRotation, 0f..360f, onStarRotationChange, { "${it.toInt()}°" })
                             ShapeParameterCard(stringResource(R.string.presentation_batch_f_scale), starScale, 0.5f..1.5f, onStarScaleChange, { String.format(Locale.US, "%.1fx", it) })
                         }
                     }
                 }
            }
            Spacer(Modifier.height(100.dp))
        }
    }
}




fun getIconByName(name: String?): ImageVector? {
    return when (name) {
        "MusicNote" -> Icons.Rounded.MusicNote
        "Headphones" -> Icons.Rounded.Headphones
        "Album" -> Icons.Rounded.Album
        "Mic" -> Icons.Rounded.MicExternalOn 
        "Speaker" -> Icons.Rounded.Speaker
        "Favorite" -> Icons.Rounded.Favorite
        "Piano" -> Icons.Rounded.Piano
        "Queue" -> Icons.AutoMirrored.Rounded.QueueMusic
        else -> null
    }
}

@Composable
fun ShapeParameterCard(
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    valueDisplay: (Float) -> String,
    steps: Int = 0
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                     text = title,
                     style = MaterialTheme.typography.labelMedium,
                     color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                     text = valueDisplay(value),
                     style = MaterialTheme.typography.labelLarge,
                     color = MaterialTheme.colorScheme.onSurface,
                     fontWeight = FontWeight.Bold
                )
            }
            
            ThickSlider(
                value = value,
                onValueChange = onValueChange,
                valueRange = valueRange,
                steps = steps,
                modifier = Modifier.sliderSemantics(title, valueDisplay(value))
            )
        }
    }
}

@Composable
private fun ThickSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0
) {
    Slider(
        state = rememberSyncedSliderState(value = value, steps = steps, valueRange = valueRange),
        onValueChange = onValueChange,
        modifier = modifier,
        colors = SliderDefaults.colors(
             thumbColor = MaterialTheme.colorScheme.primary,
             activeTrackColor = MaterialTheme.colorScheme.primary,
             inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
        ),
        thumb = {
             Box(
                 modifier = Modifier
                    .size(width = 6.dp, height = 18.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
             )
        },
        track = { sliderState ->
            SliderDefaults.Track(
                sliderState = sliderState,
                modifier = Modifier.height(8.dp),
                thumbTrackGapSize = 0.dp,
                trackInsideCornerSize = 4.dp,
                drawStopIndicator = null
            )
        }
    )
}


fun getThemeContentColor(colorArgb: Int, scheme: androidx.compose.material3.ColorScheme): Color {
    return resolvePlaylistCoverContentColor(colorArgb, scheme)
}

/**
 * The last swatch of the cover color row: opens [CustomCoverColorDialog], and shows the picked
 * color while it is [customColor] (a color that is none of the theme swatches).
 */
@Composable
private fun CustomCoverColorSwatch(
    customColor: Int?,
    onColorChange: (Int) -> Unit
) {
    var showDialog by remember { mutableStateOf(false) }
    val isSelected = customColor != null
    val cornerRadius by animateDpAsState(targetValue = if (isSelected) 12.dp else 24.dp, label = "CustomColorCornerRadius")
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(shape)
            .background(customColor?.let { Color(it) } ?: MaterialTheme.colorScheme.surfaceContainer)
            .border(
                width = if (isSelected) 3.dp else 1.dp,
                color = customColor?.let { Color(it) } ?: MaterialTheme.colorScheme.outlineVariant,
                shape = shape
            )
            .clickable { showDialog = true },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Palette,
            contentDescription = stringResource(R.string.oss_playlist_custom_color),
            tint = customColor?.let { getThemeContentColor(it, MaterialTheme.colorScheme) }
                ?: MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    if (showDialog) {
        CustomCoverColorDialog(
            initialColorArgb = customColor ?: MaterialTheme.colorScheme.primary.toArgb(),
            onDismiss = { showDialog = false },
            onConfirm = { argb ->
                onColorChange(argb)
                showDialog = false
            }
        )
    }
}

private fun hexOf(argb: Int): String = String.format(Locale.US, "%06X", argb and 0xFFFFFF)

/**
 * HSV sliders and a hex field, kept in sync both ways, for a playlist cover color. Cover colors
 * are stored as arbitrary ARGB ints, so any color the dialog produces can be saved as-is.
 */
@Composable
private fun CustomCoverColorDialog(
    initialColorArgb: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    val initialHsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initialColorArgb, it) } }
    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember { mutableFloatStateOf(initialHsv[1]) }
    var brightness by remember { mutableFloatStateOf(initialHsv[2]) }
    var hexText by remember { mutableStateOf(hexOf(initialColorArgb)) }
    val currentArgb = android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, brightness))
    // Until the field holds six hex digits the sliders keep the last valid color, but Done waits.
    val hexValid = hexText.length == 6

    fun applyHsv(h: Float, s: Float, v: Float) {
        hue = h
        saturation = s
        brightness = v
        hexText = hexOf(android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)))
    }

    Dialog(onDismissRequest = onDismiss) {
        // Bounded by the window so short or landscape windows scroll the body instead of pushing
        // the actions off-screen.
        BoxWithConstraints {
            ElevatedCard(
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.heightIn(max = maxHeight * 0.92f)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = stringResource(R.string.oss_playlist_custom_color),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(currentArgb))
                        )
                        ColorChannelSlider(
                            label = stringResource(R.string.oss_playlist_custom_color_hue),
                            value = hue,
                            onValueChange = { applyHsv(it, saturation, brightness) },
                            valueRange = 0f..360f
                        )
                        ColorChannelSlider(
                            label = stringResource(R.string.oss_playlist_custom_color_saturation),
                            value = saturation,
                            onValueChange = { applyHsv(hue, it, brightness) },
                            valueRange = 0f..1f
                        )
                        ColorChannelSlider(
                            label = stringResource(R.string.oss_playlist_custom_color_brightness),
                            value = brightness,
                            onValueChange = { applyHsv(hue, saturation, it) },
                            valueRange = 0f..1f
                        )
                        OutlinedTextField(
                            value = hexText,
                            onValueChange = { input ->
                                hexText = input.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
                                    .take(6)
                                    .uppercase(Locale.US)
                                if (hexText.length == 6) {
                                    val hsv = FloatArray(3)
                                    android.graphics.Color.colorToHSV(0xFF000000.toInt() or hexText.toInt(16), hsv)
                                    hue = hsv[0]
                                    saturation = hsv[1]
                                    brightness = hsv[2]
                                }
                            },
                            label = { Text(stringResource(R.string.oss_playlist_custom_color_hex)) },
                            prefix = { Text("#") },
                            isError = !hexValid,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.cancel))
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { onConfirm(currentArgb) },
                            enabled = hexValid
                        ) {
                            Text(stringResource(R.string.presentation_batch_f_done))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorChannelSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val valueText = if (valueRange.endInclusive > 1f) {
            "${value.roundToInt()}°"
        } else {
            NumberFormat.getPercentInstance(LocalConfiguration.current.locales[0]).format(value)
        }
        ThickSlider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier.sliderSemantics(label, valueText)
        )
    }
}
