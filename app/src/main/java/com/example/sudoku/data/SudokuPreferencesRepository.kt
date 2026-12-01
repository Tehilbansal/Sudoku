package com.example.sudoku.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.sudoku.engine.Difficulty
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.sudokuDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "zen_sudoku_prefs"
)

data class DifficultyStats(
    val bestTimeSeconds: Long? = null,
    val solvedCount: Int = 0
)

data class UserPreferences(
    val darkThemeOverride: Boolean? = null,
    val statsByDifficulty: Map<Difficulty, DifficultyStats> = Difficulty.entries.associateWith {
        DifficultyStats()
    }
)

class SudokuPreferencesRepository(private val context: Context) {

    private val darkThemeKey = booleanPreferencesKey("dark_theme_override")

    private fun bestTimeKey(difficulty: Difficulty) =
        longPreferencesKey("best_time_${difficulty.id}")

    private fun solvedCountKey(difficulty: Difficulty) =
        intPreferencesKey("solved_count_${difficulty.id}")

    val preferencesFlow: Flow<UserPreferences> = context.sudokuDataStore.data.map { prefs ->
        val stats = Difficulty.entries.associateWith { diff ->
            val best = prefs[bestTimeKey(diff)]
            val solved = prefs[solvedCountKey(diff)] ?: 0
            DifficultyStats(bestTimeSeconds = best, solvedCount = solved)
        }
        UserPreferences(
            darkThemeOverride = prefs[darkThemeKey],
            statsByDifficulty = stats
        )
    }

    suspend fun setDarkTheme(isDark: Boolean) {
        context.sudokuDataStore.edit { prefs ->
            prefs[darkThemeKey] = isDark
        }
    }

    /**
     * Records a completed puzzle and returns true if this beat the previous best time.
     */
    suspend fun recordVictory(difficulty: Difficulty, elapsedSeconds: Long): Boolean {
        var isNewBest = false
        context.sudokuDataStore.edit { prefs ->
            val countKey = solvedCountKey(difficulty)
            val timeKey = bestTimeKey(difficulty)
            val prevCount = prefs[countKey] ?: 0
            val prevBest = prefs[timeKey]

            prefs[countKey] = prevCount + 1
            if (prevBest == null || elapsedSeconds < prevBest) {
                prefs[timeKey] = elapsedSeconds
                isNewBest = true
            }
        }
        return isNewBest
    }
}
