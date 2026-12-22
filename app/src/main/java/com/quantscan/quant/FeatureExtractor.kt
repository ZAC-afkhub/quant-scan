package com.quantscan.quant

import com.quantscan.core.MathUtils
import com.quantscan.market.Candle
import kotlin.math.abs
import kotlin.math.sqrt

data class FeatureVector(
    val timestampMs: Long,
    val values: DoubleArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FeatureVector) return false
        return timestampMs == other.timestampMs && values.contentEquals(other.values)
    }

    override fun hashCode(): Int = 31 * timestampMs.hashCode() + values.contentHashCode()
}

object FeatureExtractor {

    val FEATURE_NAMES = listOf(
        "mom_short_5",
        "mom_mid_15",
        "mom_long_30",
        "mean_rev_z",
        "volume_anomaly",
        "flow_proxy",
        "ewma_vol",
        "risk_adj_return",
        "funding_rate",
        "liquidity_score",
        "trend_strength",
        "regime_shift"
    )

    const val MIN_LOOKBACK = 35

    /**
     * Extrai vetor de features usando SOMENTE candles <= endIndex (sem look-ahead bias).
     */
    fun extractAt(
        candles: List<Candle>,
        returns: DoubleArray,
        ewmaVols: DoubleArray,
        endIndex: Int,
        fundingRate: Double = 0.0,
        dayNtlVolume: Double = 0.0
    ): FeatureVector? {
        if (endIndex < MIN_LOOKBACK || endIndex >= candles.size || endIndex - 1 >= returns.size) {
            return null
        }

        val closeNow = candles[endIndex].close
        val momShort = MathUtils.safeLogReturn(candles[endIndex - 5].close, closeNow)
        val momMid = MathUtils.safeLogReturn(candles[endIndex - 15].close, closeNow)
        val momLong = MathUtils.safeLogReturn(candles[endIndex - 30].close, closeNow)

        // Reversão à média: z-score do preço em relação à janela móvel de 20 períodos
        val closes20 = DoubleArray(20) { candles[endIndex - 19 + it].close }
        val mean20 = MathUtils.mean(closes20)
        val std20 = MathUtils.stdDev(closes20).coerceAtLeast(1e-8)
        val meanRevZ = -((closeNow - mean20) / std20).coerceIn(-4.0, 4.0)

        // Volume anômalo
        val vols20 = DoubleArray(20) { candles[endIndex - 19 + it].volume }
        val volMean = MathUtils.mean(vols20).coerceAtLeast(1e-8)
        val volAnomaly = ((candles[endIndex].volume / volMean) - 1.0).coerceIn(-2.0, 5.0)

        // Proxy de fluxo comprador/vendedor baseado em posição do fechamento na barra * volume relativo
        val c = candles[endIndex]
        val range = (c.high - c.low).coerceAtLeast(1e-8)
        val barBias = ((c.close - c.open) / range).coerceIn(-1.0, 1.0)
        val flowProxy = barBias * (1.0 + volAnomaly.coerceAtLeast(0.0) * 0.25)

        // Volatilidade EWMA atual
        val retIdx = endIndex - 1
        val ewmaVol = ewmaVols.getOrElse(retIdx) { 0.01 }.coerceAtLeast(1e-6)

        // Retorno ajustado ao risco (Sharpe local curto)
        val retWindow = returns.copyOfRange((retIdx - 14).coerceAtLeast(0), retIdx + 1)
        val riskAdjReturn = MathUtils.safeDiv(
            MathUtils.mean(retWindow),
            MathUtils.stdDev(retWindow).coerceAtLeast(1e-6)
        ).coerceIn(-4.0, 4.0)

        // Score de liquidez (log do volume diário em USD normalizado ou volume da barra)
        val liquidityScore = if (dayNtlVolume > 0.0) {
            (kotlin.math.ln(dayNtlVolume + 1.0) / 20.0).coerceIn(0.0, 1.5)
        } else {
            (kotlin.math.ln((volMean * closeNow) + 1.0) / 18.0).coerceIn(0.0, 1.5)
        }

        // Força de tendência: razão entre deslocamento líquido e caminho total percorrido (Efficiency Ratio)
        var pathSum = 0.0
        for (i in endIndex - 14..endIndex) {
            pathSum += abs(candles[i].close - candles[i - 1].close)
        }
        val netMove = abs(closeNow - candles[endIndex - 15].close)
        val signedSign = if (closeNow >= candles[endIndex - 15].close) 1.0 else -1.0
        val trendStrength = MathUtils.safeDiv(netMove, pathSum) * signedSign

        // Mudança de regime de volatilidade (EWMA recente / EWMA 30 barras atrás)
        val prevVol = ewmaVols.getOrElse((retIdx - 20).coerceAtLeast(0)) { ewmaVol }.coerceAtLeast(1e-6)
        val regimeShift = ((ewmaVol / prevVol) - 1.0).coerceIn(-1.5, 3.0)

        // Funding escalado para mesma ordem de grandeza das features
        val scaledFunding = (fundingRate * 1000.0).coerceIn(-3.0, 3.0)

        return FeatureVector(
            timestampMs = c.openTimeMs,
            values = doubleArrayOf(
                momShort,
                momMid,
                momLong,
                meanRevZ,
                volAnomaly,
                flowProxy,
                ewmaVol,
                riskAdjReturn,
                scaledFunding,
                liquidityScore,
                trendStrength,
                regimeShift
            )
        )
    }

    /**
     * Constrói pares (X_t, y_{t+1}) alinhados temporalmente sem vazamento de futuro.
     */
    fun buildLabeledDataset(
        series: PreprocessedSeries,
        ewmaVols: DoubleArray,
        fundingRate: Double = 0.0,
        dayNtlVolume: Double = 0.0,
        horizon: Int = 1
    ): Triple<Array<DoubleArray>, DoubleArray, LongArray> {
        val xs = mutableListOf<DoubleArray>()
        val ys = mutableListOf<Double>()
        val ts = mutableListOf<Long>()
        val lastTrainIdx = series.candles.size - 1 - horizon

        for (idx in MIN_LOOKBACK..lastTrainIdx) {
            val fv = extractAt(series.candles, series.winsorizedReturns, ewmaVols, idx, fundingRate, dayNtlVolume)
                ?: continue
            val futureReturn = MathUtils.safeLogReturn(
                series.candles[idx].close,
                series.candles[idx + horizon].close
            )
            xs += fv.values
            ys += futureReturn
            ts += fv.timestampMs
        }

        return Triple(xs.toTypedArray(), ys.toDoubleArray(), ts.toLongArray())
    }
}
