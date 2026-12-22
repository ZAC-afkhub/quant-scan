package com.quantscan.quant

import com.quantscan.core.MathUtils
import com.quantscan.market.Candle
import kotlin.math.abs

data class PreprocessedSeries(
    val coin: String,
    val interval: String,
    val candles: List<Candle>,
    val logReturns: DoubleArray,
    val winsorizedReturns: DoubleArray,
    val dataQualityScore: Double,
    val outlierCount: Int,
    val hasGaps: Boolean
)

object Preprocessor {

    fun process(
        candles: List<Candle>,
        expectedIntervalMs: Long = 3_600_000L,
        madClipMultiplier: Double = 4.5
    ): PreprocessedSeries {
        if (candles.isEmpty()) {
            return PreprocessedSeries("", "", emptyList(), DoubleArray(0), DoubleArray(0), 0.0, 0, true)
        }

        // Ordena estritamente no tempo e remove duplicados por openTimeMs
        val ordered = candles
            .filter { it.open.isFinite() && it.close.isFinite() && it.close > 0.0 && it.high >= it.low }
            .distinctBy { it.openTimeMs }
            .sortedBy { it.openTimeMs }

        if (ordered.size < 2) {
            return PreprocessedSeries(
                coin = ordered.firstOrNull()?.coin.orEmpty(),
                interval = ordered.firstOrNull()?.interval.orEmpty(),
                candles = ordered,
                logReturns = DoubleArray(0),
                winsorizedReturns = DoubleArray(0),
                dataQualityScore = 0.2,
                outlierCount = 0,
                hasGaps = true
            )
        }

        var gapCount = 0
        val logReturns = DoubleArray(ordered.size - 1)
        for (i in 1 until ordered.size) {
            val prev = ordered[i - 1]
            val curr = ordered[i]
            logReturns[i - 1] = MathUtils.safeLogReturn(prev.close, curr.close)
            if (curr.openTimeMs - prev.openTimeMs > (expectedIntervalMs * 1.5).toLong()) {
                gapCount++
            }
        }

        // Detecção e winsorização de outliers via MAD (robusto a caudas pesadas)
        val med = MathUtils.median(logReturns)
        val scaledMad = MathUtils.mad(logReturns) * 1.4826
        var outliers = 0
        val winsorized = DoubleArray(logReturns.size)
        val threshold = if (scaledMad > 1e-8) madClipMultiplier * scaledMad else Double.MAX_VALUE

        for (i in logReturns.indices) {
            val r = logReturns[i]
            val dev = abs(r - med)
            if (dev > threshold) {
                outliers++
                winsorized[i] = med + if (r >= med) threshold else -threshold
            } else {
                winsorized[i] = r
            }
        }

        val sampleScore = (ordered.size / 120.0).coerceIn(0.0, 1.0)
        val gapPenalty = (gapCount.toDouble() / ordered.size).coerceAtMost(0.4)
        val outlierPenalty = (outliers.toDouble() / logReturns.size).coerceAtMost(0.3)
        val quality = (sampleScore * (1.0 - gapPenalty - outlierPenalty)).coerceIn(0.0, 1.0)

        return PreprocessedSeries(
            coin = ordered.first().coin,
            interval = ordered.first().interval,
            candles = ordered,
            logReturns = logReturns,
            winsorizedReturns = winsorized,
            dataQualityScore = quality,
            outlierCount = outliers,
            hasGaps = gapCount > 0
        )
    }

    fun zScoreNormalize(matrix: Array<DoubleArray>): Pair<Array<DoubleArray>, Pair<DoubleArray, DoubleArray>> {
        if (matrix.isEmpty()) return emptyArray<DoubleArray>() to (DoubleArray(0) to DoubleArray(0))
        val rows = matrix.size
        val cols = matrix[0].size
        val means = DoubleArray(cols)
        val stds = DoubleArray(cols)

        for (c in 0 until cols) {
            val col = DoubleArray(rows) { r -> matrix[r][c] }
            means[c] = MathUtils.mean(col)
            stds[c] = MathUtils.stdDev(col).let { if (it < 1e-10) 1.0 else it }
        }

        val normalized = Array(rows) { r ->
            DoubleArray(cols) { c ->
                ((matrix[r][c] - means[c]) / stds[c]).coerceIn(-5.0, 5.0)
            }
        }
        return normalized to (means to stds)
    }

    fun applyNormalization(
        features: DoubleArray,
        means: DoubleArray,
        stds: DoubleArray
    ): DoubleArray {
        return DoubleArray(features.size) { i ->
            val m = means.getOrElse(i) { 0.0 }
            val s = stds.getOrElse(i) { 1.0 }.let { if (it < 1e-10) 1.0 else it }
            ((features[i] - m) / s).coerceIn(-5.0, 5.0)
        }
    }
}
