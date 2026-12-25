package com.pixel.player.data.favorites

import android.content.SharedPreferences
import io.mockk.every
import io.mockk.mockk

/**
 * SharedPreferences over [map]; every editor call writes to [map] at once. Like Android's encrypted
 * preferences they answer the default for an empty set.
 */
fun mapBackedPrefs(map: MutableMap<String, Any?>): SharedPreferences {
    val editor = mockk<SharedPreferences.Editor>(relaxed = true)
    every { editor.putString(any(), any()) } answers {
        map[firstArg()] = secondArg<String?>()
        editor
    }
    every { editor.putBoolean(any(), any()) } answers {
        map[firstArg()] = secondArg<Boolean>()
        editor
    }
    every { editor.putStringSet(any(), any()) } answers {
        map[firstArg()] = secondArg<Set<String>?>()?.toSet()
        editor
    }
    every { editor.putLong(any(), any()) } answers {
        map[firstArg()] = secondArg<Long>()
        editor
    }
    every { editor.remove(any()) } answers {
        map.remove(firstArg())
        editor
    }
    every { editor.clear() } answers {
        map.clear()
        editor
    }
    every { editor.commit() } returns true
    return mockk(relaxed = true) {
        every { getString(any(), any()) } answers { map[firstArg()] as? String ?: secondArg() }
        every { getBoolean(any(), any()) } answers { map[firstArg()] as? Boolean ?: secondArg() }
        @Suppress("UNCHECKED_CAST")
        every { getStringSet(any(), any()) } answers {
            (map[firstArg()] as? Set<String>)?.takeIf { it.isNotEmpty() } ?: secondArg()
        }
        every { getLong(any(), any()) } answers { map[firstArg()] as? Long ?: secondArg() }
        every { all } answers { map.toMap() }
        every { contains(any()) } answers { firstArg<String>() in map }
        every { edit() } returns editor
    }
}
