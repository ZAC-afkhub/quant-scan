package com.quantscan.quant

import com.quantscan.core.MathUtils
import kotlin.math.sqrt

data class VolatilityEstimate(
    val ewmaVolatility: Double,
    val realizedVolatility: Double,
    val historicalVolatility: Double,
    val garchVolatility: Double,
    val recentToHistoricalRatio: Double,
    val isVolSpike: Boolean,
    val exposureMultiplier: Double
)

object VolatilityModels {

    /**
     * Calcula volatilidade EWMA (RiskMetrics lambda padrão = 0.94).
     */
    fun ewmaSeries(returns: DoubleArray, lambda: Double = 0.94): DoubleArray {
        if (returns.isEmpty()) return DoubleArray(0)
        val l = lambda.coerceIn(0.5, 0.999)
        val variances = DoubleArray(returns.size)
        val initVar = MathUtils.variance(returns.copyOf(minOf(20, returns.size))).coerceAtLeast(1e-8)
        variances[0] = initVar
        for (i in 1 until returns.size) {
            variances[i] = l * variances[i - 1] + (1.0 - l) * returns[i - 1] * returns[i - 1]
        }
        return DoubleArray(returns.size) { sqrt(variances[it].coerceAtLeast(1e-12)) }
    }

    /**
     * Filtro nativo GARCH(1,1) com parâmetros conservadores estacionários (alpha + beta < 1).
     */
    fun garch11Volatility(
        returns: DoubleArray,
        alpha: Double = 0.08,
        beta: Double = 0.88
    ): Double {
        if (returns.size < 10) return MathUtils.stdDev(returns)
        val persistence = (alpha + beta).coerceAtMost(0.99)
        val longRunVar = MathUtils.variance(returns).coerceAtLeast(1e-8)
        val omega = longRunVar * (1.0 - persistence)
        var h = longRunVar
        for (r in returns) {
            h = (omega + alpha * r * r + beta * h).coerceAtLeast(1e-10)
        }
        return sqrt(h)
    }

    fun estimate(
        returns: DoubleArray,
        lambda: Double = 0.94,
        recentWindow: Int = 20,
        historicalWindow: Int = 100
    ): VolatilityEstimate {
        if (returns.size < 5) {
            return VolatilityEstimate(
                ewmaVolatility = 0.02,
                realizedVolatility = 0.02,
                historicalVolatility = 0.02,
                garchVolatility = 0.02,
                recentToHistoricalRatio = 1.0,
                isVolSpike = false,
                exposureMultiplier = 0.5
            )
        }

        val ewma = ewmaSeries(returns, lambda).last()
        val recentSlice = returns.copyOfRange((returns.size - recentWindow).coerceAtLeast(0), returns.size)
        val histSlice = returns.copyOfRange((returns.size - historicalWindow).coerceAtLeast(0), returns.size)
        val realized = MathUtils.stdDev(recentSlice)
        val historical = MathUtils.stdDev(histSlice).coerceAtLeast(1e-6)
        val garch = garch11Volatility(returns)
        val ratio = MathUtils.safeDiv(maxOf(ewma, realized), historical, 1.0)
        val spike = ratio >= 1.75

        // Redução automática de exposição em regimes de volatilidade elevada
        val multiplier = when {
            ratio >= 2.2 -> 0.35
            ratio >= 1.75 -> 0.55
            ratio >= 1.35 -> 0.75
            ratio <= 0.7 -> 1.0
            else -> 0.90
        }

        return VolatilityEstimate(
            ewmaVolatility = ewma,
            realizedVolatility = realized,
            historicalVolatility = historical,
            garchVolatility = garch,
            recentToHistoricalRatio = ratio,
            isVolSpike = spike,
            exposureMultiplier = multiplier
        )
    }
}
