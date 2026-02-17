package com.example.piippari

import android.content.Context
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class WorkoutRepository(context: Context) {

    private val prefs = context.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
    private val gson = Gson()

    fun savePresets(presets: List<WorkoutPreset>) {
        val json = gson.toJson(presets)
        prefs.edit {
            putString(Prefs.PRESETS_KEY, json)
        }
    }

    fun loadPresets(): List<WorkoutPreset> {
        val json = prefs.getString(Prefs.PRESETS_KEY, null) ?: return emptyList()
        val type = object : TypeToken<List<WorkoutPreset>>() {}.type
        return gson.fromJson(json, type) ?: emptyList()
    }

    fun saveHistory(history: List<WorkoutLog>) {
        val json = gson.toJson(history)
        prefs.edit {
            putString(Prefs.HISTORY_KEY, json)
        }
    }

    fun loadHistory(): List<WorkoutLog> {
        val json = prefs.getString(Prefs.HISTORY_KEY, null) ?: return emptyList()
        val type = object : TypeToken<List<WorkoutLog>>() {}.type
        return gson.fromJson(json, type) ?: emptyList()
    }
}
