package com.example.piippari

import android.content.Context
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class WorkoutRepository(context: Context) {

    private val prefs = context.getSharedPreferences("piippari_prefs", Context.MODE_PRIVATE)
    private val gson = Gson()

    fun savePresets(presets: List<WorkoutPreset>) {
        val json = gson.toJson(presets)
        prefs.edit {
            putString("presets_key", json)
        }
    }

    fun loadPresets(): List<WorkoutPreset> {
        val json = prefs.getString("presets_key", null) ?: return emptyList()
        val type = object : TypeToken<List<WorkoutPreset>>() {}.type
        return gson.fromJson(json, type) ?: emptyList()
    }

    fun saveHistory(history: List<WorkoutRecord>) {
        val json = gson.toJson(history)
        prefs.edit {
            putString("history_key", json)
        }
    }

    fun loadHistory(): List<WorkoutRecord> {
        val json = prefs.getString("history_key", null) ?: return emptyList()
        val type = object : TypeToken<List<WorkoutRecord>>() {}.type
        return gson.fromJson(json, type) ?: emptyList()
    }
}
