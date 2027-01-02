package com.pixel.player.desktop.ui

import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import com.pixel.player.desktop.Host

/** Command on a Mac, Control elsewhere. */
internal val KeyEvent.isCommandPressed: Boolean get() = if (Host.isMac) isMetaPressed else isCtrlPressed
internal val PointerKeyboardModifiers.isCommandPressed: Boolean get() = if (Host.isMac) isMetaPressed else isCtrlPressed

/** Control and a click are a secondary click on every Mac. */
internal val PointerKeyboardModifiers.isMenuPressed: Boolean get() = Host.isMac && isCtrlPressed
