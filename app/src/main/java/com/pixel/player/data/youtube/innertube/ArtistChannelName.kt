package com.pixel.player.data.youtube.innertube

/**
 * YouTube keeps the released recordings of an artist in a channel called "Yeat - Topic", and now and
 * then names that channel where the artist belongs. The word is translated, and some languages put
 * it in front, in brackets or after a colon. These are all that YouTube used on 2027-01-01.
 */
private val TOPIC_WORDS = listOf(
    "topic", "konu", "thema", "tema", "thème", "tópico", "тема", "téma", "topik", "주제", "emne", "chủ đề",
    "主题", "主題", "トピック", "temat", "onderwerp", "विषय", "ämne", "aihekanava", "θέμα", "subiect", "נושא",
    "หัวข้อ", "عنوان",
).joinToString("|")

private val TOPIC_BEHIND = Regex("""^(.+?)(?:\s+[-–]\s+|:\s+|\s+\()(?:$TOPIC_WORDS)\)?$""", RegexOption.IGNORE_CASE)
private val TOPIC_IN_FRONT = Regex("""^الموضوع\s+[-–]\s+(.+)$""")

/** The artist whose channel is called [channel]; any other name stays as it is. */
internal fun artistOfChannel(channel: String): String =
    (TOPIC_BEHIND.find(channel) ?: TOPIC_IN_FRONT.find(channel))?.groupValues?.get(1) ?: channel
