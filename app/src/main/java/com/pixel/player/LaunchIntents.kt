package com.pixel.player

import android.content.Intent
import android.os.Bundle

/**
 * Whether a benchmark started the app, which skips setup, the splash and the dialogs and opens
 * Home whatever the launch tab. MainActivity is exported, so release builds ignore an extra that
 * any other app could send.
 */
internal fun Intent.isBenchmarkLaunch(buildType: String = BuildConfig.BUILD_TYPE): Boolean =
    buildType != "release" && getBooleanExtra("is_benchmark", false)

/** Whether a benchmark also asks for the local library to be rebuilt from scratch. */
internal fun Intent.requestsBenchmarkRebuild(buildType: String = BuildConfig.BUILD_TYPE): Boolean =
    isBenchmarkLaunch(buildType) && getBooleanExtra("benchmark_rebuild_database", false)

/** Whether the user just opened the app, and not a notification, widget, shortcut or file that leads somewhere. */
internal fun Intent.isPlainLaunch(): Boolean =
    action == Intent.ACTION_MAIN && !getBooleanExtra("ACTION_SHOW_PLAYER", false)

/**
 * Whether the intent an activity is created with is new. Android hands out the task's original
 * intent again when it restores the activity or reopens the task from Recents; acting on it then
 * would replace the queue long after the request.
 */
internal fun Intent.isNewRequest(savedInstanceState: Bundle?): Boolean =
    savedInstanceState == null && flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0
