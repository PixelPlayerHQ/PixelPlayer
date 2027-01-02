package com.pixel.player.desktop.preview

import com.pixel.player.desktop.ui.PanelTab

/** The names match the pictures in `design/mock/out` where there is one. */
val Shots = listOf(
    Shot("songs"),
    Shot("songs-light", isDark = false),
    Shot("songs-wide", 1728, 1080),
    Shot("songs-small", 900, 600),
    Shot("lyrics", playsBoutIt = true) { app.showPanel(PanelTab.Lyrics) },
    Shot("controls", 900, 600, content = { Controls(it) }),
    Shot("controls-light", 900, 600, isDark = false, content = { Controls(it) }),
)
