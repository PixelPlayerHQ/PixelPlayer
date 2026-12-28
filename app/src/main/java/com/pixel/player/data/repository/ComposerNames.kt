package com.pixel.player.data.repository

private val COMPOSER_SEPARATOR_REGEX = Regex("""[;/\u0000\r\n\u3001\uFF0C]|\s&\s""")
private val COMMA_REGEX = Regex("[,\u060C]")

/** The people a composer tag lists, in tag order. */
internal fun splitComposers(tagValues: List<String>): List<String> =
    tagValues.flatMap { it.split(COMPOSER_SEPARATOR_REGEX) }.flatMap(::splitAtCommas)

/** A comma also divides one name, as in "Bach, Johann Sebastian", so it only separates full names. */
private fun splitAtCommas(names: String): List<String> {
    val parts = names.split(COMMA_REGEX).map(String::trim).filter(String::isNotEmpty)
    return if (parts.size < 2 || parts.all { ' ' in it }) parts else listOf(names.trim())
}
