package com.pixel.player.desktop.ui

import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.dialogs.FileKitDialogSettings
import io.github.vinceglb.filekit.dialogs.openDirectoryPicker
import io.github.vinceglb.filekit.path

/** The system's dialog for one folder. Null when it was cancelled. */
suspend fun pickMusicFolder(): String? =
    FileKit.openDirectoryPicker(dialogSettings = FileKitDialogSettings(title = Strings.ChooseFolderTitle))?.path
