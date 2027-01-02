package com.pixel.player.desktop.ui.language

/** Czech and Slovak: 1, then 2 to 4, and the rest. */
internal fun westSlavicPlural(count: Int, one: String, few: String, other: String) = when (count) {
    1 -> one
    in 2..4 -> few
    else -> other
}

/** Russian goes by the last digit, but not for 11 to 14. */
internal fun russianPlural(count: Int, one: String, few: String, many: String) = when {
    count % 100 in 11..14 -> many
    count % 10 == 1 -> one
    count % 10 in 2..4 -> few
    else -> many
}

/** Arabic has a dual, and goes by the last two digits from 3 on. */
internal fun arabicPlural(count: Int, one: String, two: String, few: String, many: String, other: String) = when {
    count == 1 -> one
    count == 2 -> two
    count % 100 in 3..10 -> few
    count % 100 in 11..99 -> many
    else -> other
}
