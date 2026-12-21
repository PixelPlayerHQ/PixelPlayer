package com.lostf1sh.pixelplayeross.presentation.settings.icons

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.lostf1sh.pixelplayeross.MainActivity

/**
 * Target of every [AppIcon] launcher alias. It forwards the launcher's intent (with its extras,
 * e.g. the benchmark flag) to [MainActivity] and finishes before drawing anything.
 *
 * It runs in its own task affinity with no history, so MainActivity is always the root of the
 * app's task and disabling an alias never takes the user's task with it.
 */
class IconLauncherActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(
            Intent(intent)
                .setClass(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        finish()
    }
}
