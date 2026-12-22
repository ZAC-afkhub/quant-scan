package com.quantscan.quant

import com.quantscan.core.MathUtils
import kotlin.math.abs

enum class MarketRegime(val label: String) {
    BULL_TREND("Tendência de Alta"),
    BEAR_TREND("Tendência de Baixa"),
    SIDEWAYS("Mercado Lateral"),
    HIGH_VOL("Alta Volatilidade"),
    LOW_VOL("Baixa Volatilidade")
}

data class RegimeAssessment(
    val currentRegime: MarketRegime,
    val confidence: Double,
    val trendScore: Double,
    val volRatio: Double,
    val regimeSignalBias: Double,
    val probabilities: Map<MarketRegime, Double>
)

/**
 * Classificador estatístico de regimes inspirado em Markov switching com suavização temporal.
 */
object RegimeClassifier {

    fun classify(returns: DoubleArray, volatility: VolatilityEstimate): RegimeAssessment {
        if (returns.size < 20) {
            return RegimeAssessment(
                currentRegime = MarketRegime.SIDEWAYS,
                confidence = 0.2,
                trendScore = 0.0,
                volRatio = 1.0,
                regimeSignalBias = 0.0,
                probabilities = mapOf(MarketRegime.SIDEWAYS to 1.0)
            )
        }

        val recent = returns.copyOfRange(returns.size - 20, returns.size)
        val meanRet = MathUtils.mean(recent)
        val stdRet = MathUtils.stdDev(recent).coerceAtLeast(1e-6)
        val tTrend = (meanRet / (stdRet / kotlin.math.sqrt(recent.size.toDouble()))).coerceIn(-5.0, 5.0)
        val volRatio = volatility.recentToHistoricalRatio

        // Scores não normalizados por regime
        val rawScores = mutableMapOf(
            MarketRegime.HIGH_VOL to ((volRatio - 1.35) * 2.5).coerceAtLeast(0.05),
            MarketRegime.LOW_VOL to ((0.85 - volRatio) * 2.2).coerceAtLeast(0.05),
            MarketRegime.BULL_TREND to ((tTrend - 0.6) * 0.9).coerceAtLeast(0.05),
            MarketRegime.BEAR_TREND to ((-tTrend - 0.6) * 0.9).coerceAtLeast(0.05),
            MarketRegime.SIDEWAYS to (1.8 - abs(tTrend) * 0.45 - abs(volRatio - 1.0) * 0.6).coerceAtLeast(0.05)
        )

        val total = rawScores.values.sum().coerceAtLeast(1e-9)
        val probs = rawScores.mapValues { it.value / total }
        val dominant = probs.maxByOrNull { it.value }!!

        val bias = when (dominant.key) {
            MarketRegime.BULL_TREND -> 0.002 * dominant.value
            MarketRegime.BEAR_TREND -> -0.002 * dominant.value
            else -> 0.0
        }

        return RegimeAssessment(
            currentRegime = dominant.key,
            confidence = dominant.value,
            trendScore = tTrend,
            volRatio = volRatio,
            regimeSignalBias = bias,
            probabilities = probs
        )
    }
}
