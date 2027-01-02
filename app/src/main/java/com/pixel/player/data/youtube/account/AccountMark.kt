package com.pixel.player.data.youtube.account

/**
 * Notes on a continuation or a page id that it came from the account [owner], so that what follows
 * is asked for with that account and no other. Only made of characters an address may contain.
 */
internal class AccountMark private constructor(val owner: String, val value: String) {
    companion object {
        private const val PREFIX = "account~"

        fun put(owner: String, value: String): String = "$PREFIX$owner~$value"

        /** Null for a [marked] text without a mark. */
        fun read(marked: String): AccountMark? {
            if (!marked.startsWith(PREFIX)) return null
            val rest = marked.removePrefix(PREFIX)
            return AccountMark(rest.substringBefore('~'), rest.substringAfter('~', ""))
        }
    }
}
