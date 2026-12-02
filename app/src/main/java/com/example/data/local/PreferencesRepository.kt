package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.Timeframe
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "apexquant_prefs")

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val SELECTED_SYMBOL = stringPreferencesKey("selected_symbol")
        val SELECTED_TIMEFRAME = stringPreferencesKey("selected_timeframe")
        val SHOW_EMA = booleanPreferencesKey("show_ema")
        val SHOW_VWAP = booleanPreferencesKey("show_vwap")
        val SHOW_RSI = booleanPreferencesKey("show_rsi")
        val SHOW_MACD = booleanPreferencesKey("show_macd")
    }

    val selectedSymbol: Flow<String> = context.dataStore.data.map { it[Keys.SELECTED_SYMBOL] ?: "BTC-USD" }
    val selectedTimeframe: Flow<Timeframe> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.SELECTED_TIMEFRAME] ?: Timeframe.M15.name
        Timeframe.entries.firstOrNull { it.name == raw } ?: Timeframe.M15
    }
    val showEma: Flow<Boolean> = context.dataStore.data.map { it[Keys.SHOW_EMA] ?: true }
    val showVwap: Flow<Boolean> = context.dataStore.data.map { it[Keys.SHOW_VWAP] ?: true }
    val showRsi: Flow<Boolean> = context.dataStore.data.map { it[Keys.SHOW_RSI] ?: true }
    val showMacd: Flow<Boolean> = context.dataStore.data.map { it[Keys.SHOW_MACD] ?: false }

    suspend fun setSelectedSymbol(symbol: String) {
        context.dataStore.edit { it[Keys.SELECTED_SYMBOL] = symbol }
    }

    suspend fun setSelectedTimeframe(timeframe: Timeframe) {
        context.dataStore.edit { it[Keys.SELECTED_TIMEFRAME] = timeframe.name }
    }

    suspend fun setIndicatorToggles(ema: Boolean, vwap: Boolean, rsi: Boolean, macd: Boolean) {
        context.dataStore.edit {
            it[Keys.SHOW_EMA] = ema
            it[Keys.SHOW_VWAP] = vwap
            it[Keys.SHOW_RSI] = rsi
            it[Keys.SHOW_MACD] = macd
        }
    }
}
