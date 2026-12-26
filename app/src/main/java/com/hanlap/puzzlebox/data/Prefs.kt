package com.hanlap.puzzlebox.data

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    private const val NAME = "puzzlebox_prefs"

    private fun sp(context: Context): SharedPreferences =
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun getBestTime(context: Context, key: String): Int =
        sp(context).getInt("best_time_$key", -1)

    fun saveBestTime(context: Context, key: String, seconds: Int): Boolean {
        val current = getBestTime(context, key)
        return if (current == -1 || seconds < current) {
            sp(context).edit().putInt("best_time_$key", seconds).apply()
            true
        } else {
            false
        }
    }

    fun getCaroScore(context: Context, player: String): Int =
        sp(context).getInt("caro_score_$player", 0)

    fun incCaroScore(context: Context, player: String): Int {
        val next = getCaroScore(context, player) + 1
        sp(context).edit().putInt("caro_score_$player", next).apply()
        return next
    }

    fun resetCaroScores(context: Context) {
        sp(context).edit().remove("caro_score_X").remove("caro_score_O").apply()
    }

    fun formatTime(seconds: Int): String {
        val m = seconds / 60
        val s = seconds % 60
        return String.format("%02d:%02d", m, s)
    }
}
