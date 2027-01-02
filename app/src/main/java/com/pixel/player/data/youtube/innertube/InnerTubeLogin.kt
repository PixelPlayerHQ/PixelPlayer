package com.pixel.player.data.youtube.innertube

import kotlinx.serialization.json.JsonObject

/** All that can be asked for with an account. Nothing here changes anything in it. */
enum class InnerTubeAccountEndpoint(val path: String) {
    BROWSE("browse"),
    ACCOUNT_MENU("account/account_menu"),
    ACCOUNTS_LIST("account/accounts_list"),
}

/** What makes a request one of a signed-in user. It opens the account, so it is never logged. */
internal class InnerTubeLogin(
    val headers: Map<String, String>,
    /** The visitor of the session, never the anonymous one. */
    val visitorData: String?,
    /** The channel to act for, or null for the account's own. */
    val onBehalfOfUser: String?,
) {
    override fun toString(): String = "InnerTubeLogin"
}

/** [body] is null if YouTube refused the login with HTTP 401. */
internal class InnerTubeAccountAnswer(val body: JsonObject?, val setCookies: List<String>) {
    override fun toString(): String = "InnerTubeAccountAnswer"
}
