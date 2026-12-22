package com.quantscan.risk

import com.quantscan.core.MathUtils
import com.quantscan.quant.QuantDecision
import com.quantscan.quant.TradeAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/**
 * Motor de risco independente do QuantEngine.
 * Nenhuma operação (simulada ou real) deve ser executada sem aprovação deste módulo.
 */
class RiskEngine {

    private val _killSwitchActive = MutableStateFlow(false)
    val killSwitchActive: StateFlow<Boolean> = _killSwitchActive.asStateFlow()

    private val _killSwitchReason = MutableStateFlow<String?>(null)
    val killSwitchReason: StateFlow<String?> = _killSwitchReason.asStateFlow()

    fun activateKillSwitch(reason: String = "Acionado manualmente pelo usuário") {
        _killSwitchActive.value = true
        _killSwitchReason.value = reason
    }

    fun resetKillSwitch() {
        _killSwitchActive.value = false
        _killSwitchReason.value = null
    }

    fun calculateFractionalKelly(
        expectedReturn: Double,
        volatility: Double,
        roundTripCostPct: Double,
        confidence: Double,
        fraction: Double
    ): Pair<Double, Double> {
        val variance = (volatility * volatility).coerceAtLeast(1e-6)
        val netEdge = (abs(expectedReturn) - roundTripCostPct) * confidence.coerceIn(0.0, 1.0)
        if (netEdge <= 0.0) return 0.0 to 0.0
        val rawKelly = (netEdge / variance).coerceIn(0.0, 3.0)
        val adjusted = (rawKelly * fraction.coerceIn(0.05, 0.5)).coerceIn(0.0, 1.0)
        return rawKelly to adjusted
    }

    fun estimateCosts(
        notionalUsd: Double,
        fundingRate: Double,
        limits: RiskLimits
    ): CostEstimate {
        val feeUsd = notionalUsd * (limits.takerFeeBps * 2.0 / 10_000.0)
        val slippageUsd = notionalUsd * (limits.slippageBps * 2.0 / 10_000.0)
        val fundingUsd = notionalUsd * abs(fundingRate)
        val totalUsd = feeUsd + slippageUsd + fundingUsd
        val totalPct = MathUtils.safeDiv(totalUsd, notionalUsd, 0.0)
        return CostEstimate(feeUsd, slippageUsd, fundingUsd, totalUsd, totalPct)
    }

    fun evaluate(
        decision: QuantDecision,
        equityUsd: Double,
        currentAssetExposureUsd: Double,
        currentTotalExposureUsd: Double,
        dailyPnlUsd: Double,
        currentDrawdownPct: Double,
        fundingRate: Double,
        dayNtlVolumeUsd: Double,
        limits: RiskLimits
    ): RiskDecision {
        val blocks = mutableListOf<String>()

        if (_killSwitchActive.value) {
            blocks += "KILL SWITCH ativo: ${_killSwitchReason.value ?: "novas ordens bloqueadas"}."
        }
        if (equityUsd <= 0.0) {
            blocks += "Patrimônio líquido inválido ou zerado."
        }
        if (decision.action == TradeAction.NO_TRADE || decision.action == TradeAction.HOLD) {
            blocks += "Sinal não direcional (${decision.action.label})."
        }
        if (dailyPnlUsd <= -(equityUsd * limits.maxDailyLossPct)) {
            blocks += "Circuit breaker: limite de perda diária atingido."
        }
        if (currentDrawdownPct >= limits.maxDrawdownPct) {
            blocks += "Circuit breaker: limite de drawdown (${MathUtils.formatDecimal(limits.maxDrawdownPct * 100, 1)}%) atingido."
        }
        if (abs(decision.calculatedRiskCvar95) > limits.maxCvar95Pct) {
            blocks += "Risco de cauda CVaR 5% (${MathUtils.formatDecimal(abs(decision.calculatedRiskCvar95) * 100, 2)}%) acima do limite."
        }
        if (dayNtlVolumeUsd in 1.0..1_000_000.0) {
            blocks += "Liquidez diária insuficiente para execução segura."
        }

        val roundTripCostPct = ((limits.takerFeeBps * 2.0 + limits.slippageBps * 2.0) / 10_000.0) + abs(fundingRate)
        val (kellyRaw, kellyAdj) = calculateFractionalKelly(
            expectedReturn = decision.expectedReturn,
            volatility = decision.estimatedVolatility.coerceAtLeast(0.005),
            roundTripCostPct = roundTripCostPct,
            confidence = decision.confidence,
            fraction = limits.kellyFraction
        )

        val volMultiplier = decision.volatility.exposureMultiplier.coerceIn(0.2, 1.0)
        val rawTargetNotional = equityUsd * kellyAdj * volMultiplier
        val maxAssetUsd = equityUsd * limits.maxAssetExposurePct * limits.maxLeverage
        val maxTotalUsd = equityUsd * limits.maxTotalExposurePct * limits.maxLeverage
        val remainingAssetUsd = (maxAssetUsd - abs(currentAssetExposureUsd)).coerceAtLeast(0.0)
        val remainingTotalUsd = (maxTotalUsd - abs(currentTotalExposureUsd)).coerceAtLeast(0.0)

        val cappedNotional = minOf(rawTargetNotional, remainingAssetUsd, remainingTotalUsd)
        if (decision.action == TradeAction.BUY || decision.action == TradeAction.SELL) {
            if (cappedNotional < limits.minNotionalUsd) {
                blocks += "Tamanho calculado ($${MathUtils.formatDecimal(cappedNotional, 2)}) abaixo do mínimo ou limite de exposição atingido."
            }
        }

        val costEst = estimateCosts(cappedNotional, fundingRate, limits)
        val effLeverage = MathUtils.safeDiv(currentTotalExposureUsd + cappedNotional, equityUsd, 0.0)
        if (effLeverage > limits.maxLeverage) {
            blocks += "Alavancagem efetiva (${MathUtils.formatDecimal(effLeverage, 2)}x) excede o máximo (${limits.maxLeverage}x)."
        }

        val approved = blocks.isEmpty()
        val finalNotional = if (approved) cappedNotional else 0.0
        val size = if (approved && decision.referencePrice > 0.0) {
            finalNotional / decision.referencePrice
        } else 0.0

        return RiskDecision(
            approved = approved,
            recommendedNotionalUsd = finalNotional,
            recommendedSize = size,
            effectiveLeverage = effLeverage,
            kellyRaw = kellyRaw,
            kellyAdjusted = kellyAdj,
            cvar95 = decision.calculatedRiskCvar95,
            costEstimate = costEst,
            stopLossPrice = decision.suggestedStop,
            takeProfitPrice = decision.suggestedTarget,
            blocks = blocks
        )
    }
}
