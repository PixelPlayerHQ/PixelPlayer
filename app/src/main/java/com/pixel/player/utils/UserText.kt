package com.pixel.player.utils

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.res.stringResource

/**
 * Text for the user, kept as a resource until it is shown, so code without a [Context] can pick it
 * and it always appears in the app's language. Arguments may be [UserText] themselves.
 */
@Immutable
data class UserText(@StringRes val id: Int, val args: List<Any>) {
    fun resolve(context: Context): String =
        if (args.isEmpty()) {
            context.getString(id)
        } else {
            context.getString(id, *args.map { if (it is UserText) it.resolve(context) else it }.toTypedArray())
        }
}

fun userText(@StringRes id: Int, vararg args: Any): UserText = UserText(id, args.asList())

@Composable
fun UserText.asString(): String =
    stringResource(id, *args.map { if (it is UserText) it.asString() else it }.toTypedArray())

/** A failure that can be explained to the user. The message keeps the technical detail for logs. */
class UserTextException(val text: UserText, detail: String?, cause: Throwable? = null) : Exception(detail, cause)

fun Throwable.userText(@StringRes fallback: Int): UserText =
    (this as? UserTextException)?.text ?: com.pixel.player.utils.userText(fallback)
