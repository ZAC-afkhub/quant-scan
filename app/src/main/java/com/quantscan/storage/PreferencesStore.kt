package com.quantscan.storage

import android.content.Context
import com.quantscan.core.QuantScanConfig
import com.quantscan.security.KeystoreManager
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

    fun saveEncryptedAgentKey(rawPrivateKeyHex: String, keystoreManager: KeystoreManager): Boolean {
        return runCatching {
            val encrypted = keystoreManager.encrypt(rawPrivateKeyHex.trim())
            prefs.edit().putString(KEY_ENCRYPTED_AGENT_KEY, encrypted).apply()
            true
        }.getOrDefault(false)
    }

    fun loadAgentKey(keystoreManager: KeystoreManager): String? {
        val encrypted = prefs.getString(KEY_ENCRYPTED_AGENT_KEY, null) ?: return null
        return keystoreManager.decrypt(encrypted)
    }

    fun hasAgentKey(): Boolean = !prefs.getString(KEY_ENCRYPTED_AGENT_KEY, null).isNullOrBlank()

    fun clearAgentKey() {
        prefs.edit().remove(KEY_ENCRYPTED_AGENT_KEY).apply()
    }

    companion object {
        private const val KEY_CONFIG = "quant_scan_config_json"
        private const val KEY_ENCRYPTED_AGENT_KEY = "quant_scan_agent_key_enc"
    }
}
