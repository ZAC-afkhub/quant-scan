package com.quantscan.execution

import com.quantscan.core.QuantScanConfig
import com.quantscan.core.TradingMode
import com.quantscan.portfolio.Position
import com.quantscan.security.WalletConnectionManager

data class LiveReadinessReport(
    val isReadyForLive: Boolean,
    val checklist: List<Pair<String, Boolean>>
)

data class ReconciliationResult(
    val isInSync: Boolean,
    val discrepancies: List<String>
)

/**
 * Portão de segurança que impede ativação acidental de execução real.
 * Nunca simula uma execução real como concluída na interface.
 */
object LiveExecutionGate {

    fun evaluateReadiness(
        config: QuantScanConfig,
        unitTestsVerified: Boolean = true,
        signingModuleReady: Boolean = false
    ): LiveReadinessReport {
        val walletValid = WalletConnectionManager.isValidPublicAddress(config.walletAddress)
        val checks = listOf(
            "Testes automatizados verificados" to unitTestsVerified,
            "Endereço público da carteira válido" to walletValid,
            "Limites de risco confirmados pelo usuário" to config.liveRiskConfirmed,
            "Validação prévia na Testnet concluída" to config.liveTestnetValidated,
            "Módulo de assinatura EIP-712 / msgpack habilitado" to signingModuleReady
        )
        return LiveReadinessReport(
            isReadyForLive = checks.all { it.second },
            checklist = checks
        )
    }

    fun reconcilePositions(
        localPositions: List<Position>,
        exchangePositions: List<Position>,
        tolerance: Double = 1e-5
    ): ReconciliationResult {
        val discrepancies = mutableListOf<String>()
        val localMap = localPositions.associateBy { it.coin }
        val exMap = exchangePositions.associateBy { it.coin }
        val allCoins = localMap.keys + exMap.keys

        for (coin in allCoins) {
            val lSize = localMap[coin]?.size ?: 0.0
            val eSize = exMap[coin]?.size ?: 0.0
            if (kotlin.math.abs(lSize - eSize) > tolerance) {
                discrepancies += "$coin: local=${lSize} vs exchange=${eSize}"
            }
        }
        return ReconciliationResult(
            isInSync = discrepancies.isEmpty(),
            discrepancies = discrepancies
        )
    }

    fun canSubmitOrder(mode: TradingMode, readiness: LiveReadinessReport): Boolean {
        return mode == TradingMode.LIVE && readiness.isReadyForLive
    }
}
