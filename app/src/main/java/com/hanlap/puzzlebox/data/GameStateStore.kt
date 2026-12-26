package com.hanlap.puzzlebox.data

import android.content.Context
import android.content.SharedPreferences

/**
 * Lightweight auto-save store for all 4 games using SharedPreferences.
 */
object GameStateStore {
    private const val NAME = "puzzlebox_autosave"

    private fun sp(context: Context): SharedPreferences =
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun save(context: Context, gameKey: String, data: String) {
        sp(context).edit().putString("save_$gameKey", data).apply()
    }

    fun load(context: Context, gameKey: String): String? =
        sp(context).getString("save_$gameKey", null)

    fun clear(context: Context, gameKey: String) {
        sp(context).edit().remove("save_$gameKey").apply()
    }
}
