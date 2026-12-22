package com.quantscan.storage

import android.content.Context
import com.quantscan.core.QuantScanConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class PreferencesStore(context: Context) {
    private val prefs = context.getSharedPreferences("quant_scan_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<QuantScanConfig> = _config.asStateFlow()

    private fun loadConfig(): QuantScanConfig {
        val raw = prefs.getString(KEY_CONFIG, null) ?: return QuantScanConfig()
        return runCatching { json.decodeFromString<QuantScanConfig>(raw) }
            .getOrDefault(QuantScanConfig())
    }

    fun update(transform: (QuantScanConfig) -> QuantScanConfig) {
        val updated = transform(_config.value)
        _config.value = updated
        prefs.edit().putString(KEY_CONFIG, json.encodeToString(updated)).apply()
    }

    fun save(config: QuantScanConfig) {
        _config.value = config
        prefs.edit().putString(KEY_CONFIG, json.encodeToString(config)).apply()
    }

    companion object {
        private const val KEY_CONFIG = "quant_scan_config_json"
    }
}
