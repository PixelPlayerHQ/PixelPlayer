package com.pixel.player.data.media

import android.content.Context
import androidx.annotation.StringRes

/**
 * Something the user typed cannot be saved as a tag. [text] tells them what to change; the
 * arguments of [textRes] can be string resources themselves, such as the name of a field.
 */
class InvalidTagsException(@param:StringRes private val textRes: Int, private vararg val args: Any) :
    IllegalArgumentException("Tag edit rejected: ${args.joinToString()}") {

    fun text(context: Context): String = context.getString(
        textRes,
        *args.map { if (it is FieldName) context.getString(it.nameRes) else it }.toTypedArray()
    )

    /** The name of a form field, in the language of the app. */
    data class FieldName(@param:StringRes val nameRes: Int)
}
