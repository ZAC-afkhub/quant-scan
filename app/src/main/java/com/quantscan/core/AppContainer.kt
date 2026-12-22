package com.quantscan.core

import android.content.Context
import com.quantscan.execution.HyperliquidExchangeClient
import com.quantscan.market.HyperliquidApiClient
import com.quantscan.market.HyperliquidWebSocketClient
import com.quantscan.quant.QuantEngine
import com.quantscan.risk.RiskEngine
import com.quantscan.security.KeystoreManager
import com.quantscan.simulation.BacktestEngine
import com.quantscan.storage.DiagnosticLogEntity
import com.quantscan.storage.PreferencesStore
import com.quantscan.storage.QuantScanDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: QuantScanDatabase = QuantScanDatabase.getInstance(context)
    val preferencesStore: PreferencesStore = PreferencesStore(context)
    val keystoreManager: KeystoreManager = KeystoreManager()

    val logger: DiagnosticsLogger = DiagnosticsLogger { entry ->
        appScope.launch {
            runCatching {
                database.diagnosticLogDao().insert(
                    DiagnosticLogEntity(
                        timestampMs = entry.timestampMs,
                        level = entry.level.name,
                        tag = entry.tag,
                        message = entry.message
                    )
                )
            }
        }
    }

    val apiClient: HyperliquidApiClient = HyperliquidApiClient(logger = logger)
    val exchangeClient: HyperliquidExchangeClient = HyperliquidExchangeClient(logger = logger)
    val webSocketClient: HyperliquidWebSocketClient = HyperliquidWebSocketClient(logger = logger)
    val quantEngine: QuantEngine = QuantEngine()
    val riskEngine: RiskEngine = RiskEngine()
    val backtestEngine: BacktestEngine = BacktestEngine()
}
