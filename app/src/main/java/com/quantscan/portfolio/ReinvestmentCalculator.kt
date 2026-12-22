package com.quantscan.portfolio

/**
 * Calcula alocação de reinvestimento SOMENTE sobre lucro realizado e reconciliado.
 * Lucro não realizado é explicitamente ignorado.
 */
object ReinvestmentCalculator {

    fun calculate(
        realizedProfitUsd: Double,
        unrealizedProfitUsd: Double,
        config: ReinvestmentConfig,
        isReconciled: Boolean
    ): ReinvestmentCalculation {
        val pct = config.percentOfRealizedProfit.coerceIn(0.0, 100.0)
        if (!config.enabled || !isReconciled || realizedProfitUsd <= 0.0) {
            return ReinvestmentCalculation(
                realizedProfitUsd = realizedProfitUsd,
                unrealizedProfitIgnoredUsd = unrealizedProfitUsd,
                reinvestmentPercent = pct,
                allocatedToReinvestUsd = 0.0,
                retainedReserveUsd = realizedProfitUsd.coerceAtLeast(0.0),
                isReconciled = isReconciled
            )
        }
        val reinvest = realizedProfitUsd * (pct / 100.0)
        val retained = realizedProfitUsd - reinvest
        return ReinvestmentCalculation(
            realizedProfitUsd = realizedProfitUsd,
            unrealizedProfitIgnoredUsd = unrealizedProfitUsd,
            reinvestmentPercent = pct,
            allocatedToReinvestUsd = reinvest,
            retainedReserveUsd = retained,
            isReconciled = true
        )
    }
}
