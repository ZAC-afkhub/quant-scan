package com.quantscan

import com.quantscan.core.MathUtils
import com.quantscan.core.QuantScanConfig
import com.quantscan.market.Candle
import com.quantscan.quant.FeatureExtractor
import com.quantscan.quant.MonteCarloSimulator
import com.quantscan.quant.Preprocessor
import com.quantscan.quant.QuantEngine
import com.quantscan.quant.QuantMetricsCalculator
import com.quantscan.quant.RegimeClassifier
import com.quantscan.quant.RidgeRegressionModel
import com.quantscan.quant.VolatilityModels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.ln

class QuantEngineTest {

    private fun buildSyntheticCandles(count: Int = 180): List<Candle> {
        var price = 100.0
        val out = mutableListOf<Candle>()
        val start = 1_700_000_000_000L
        for (i in 0 until count) {
            val drift = 0.0012
            val wave = kotlin.math.sin(i * 0.25) * 0.008
            val open = price
            val close = (open * (1.0 + drift + wave)).coerceAtLeast(1.0)
            val high = maxOf(open, close) * 1.003
            val low = minOf(open, close) * 0.997
            out += Candle(
                coin = "BTC",
                interval = "1h",
                openTimeMs = start + i * 3_600_000L,
                closeTimeMs = start + (i + 1) * 3_600_000L - 1,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = 1000.0 + (i % 7) * 120.0
            )
            price = close
        }
        return out
    }

    @Test
    fun logReturnsAreComputedCorrectly() {
        val r = MathUtils.safeLogReturn(100.0, 110.0)
        assertEquals(ln(1.1), r, 1e-9)
        assertEquals(0.0, MathUtils.safeLogReturn(0.0, 100.0), 1e-9)
    }

    @Test
    fun ewmaAndGarchProducePositiveFiniteVolatility() {
        val returns = DoubleArray(80) { if (it % 2 == 0) 0.01 else -0.009 }
        val ewma = VolatilityModels.ewmaSeries(returns, lambda = 0.94)
        assertEquals(returns.size, ewma.size)
        assertTrue(ewma.last() > 0.0 && ewma.last().isFinite())
        val garch = VolatilityModels.garch11Volatility(returns)
        assertTrue(garch > 0.0 && garch.isFinite())
    }

    @Test
    fun spearmanCorrelationMatchesMonotonicSeries() {
        val x = doubleArrayOf(1.0, 2.0, 3.0, 4.0, 5.0)
        val y = doubleArrayOf(10.0, 30.0, 50.0, 90.0, 120.0)
        assertEquals(1.0, MathUtils.spearmanCorrelation(x, y), 1e-6)
    }

    @Test
    fun ridgeRegressionFitsAndValidatesOutOfSample() {
        val candles = buildSyntheticCandles(160)
        val series = Preprocessor.process(candles)
        val ewma = VolatilityModels.ewmaSeries(series.winsorizedReturns)
        val (x, y, _) = FeatureExtractor.buildLabeledDataset(series, ewma)
        val state = RidgeRegressionModel(alpha = 5.0).fitAndValidate(x, y)
        assertTrue(state != null)
        assertEquals(FeatureExtractor.FEATURE_NAMES.size, state!!.weights.size)
        assertTrue(state.oosSpearmanIc.isFinite())
    }

    @Test
    fun monteCarloComputesCvarAndLossProbability() {
        val residuals = DoubleArray(60) { i -> (i - 30) * 0.001 }
        val mc = MonteCarloSimulator.simulate(residuals, driftPerBar = 0.0, simulations = 200, horizonBars = 12, seed = 42L)
        assertEquals(200, mc.simulations)
        assertTrue(mc.cvar95 <= mc.var95 + 1e-9)
        assertTrue(mc.lossProbability in 0.0..1.0)
    }

    @Test
    fun quantEngineReturnsCompleteDecisionAndRegime() {
        val candles = buildSyntheticCandles(180)
        val engine = QuantEngine()
        val dec = engine.analyze("BTC", candles, null, QuantScanConfig())
        assertEquals("BTC", dec.coin)
        assertTrue(dec.estimatedVolatility > 0.0)
        assertTrue(dec.modelVersion.isNotEmpty())
        assertTrue(dec.rationale.isNotBlank())
        assertTrue(abs(dec.score) <= 100.0)
    }

    @Test
    fun metricsCalculatorHandlesWinsAndLosses() {
        val returns = doubleArrayOf(0.02, -0.01, 0.03, -0.005, 0.015, -0.02)
        val m = QuantMetricsCalculator.calculate(returns)
        assertEquals(6, m.sampleSize)
        assertEquals(0.5, m.winRate, 1e-6)
        assertTrue(m.profitFactor > 1.0)
        assertTrue(m.cvar95 < 0.0)
    }

    @Test
    fun regimeClassifierReturnsNormalizedProbabilities() {
        val returns = DoubleArray(40) { 0.01 }
        val vol = VolatilityModels.estimate(returns)
        val regime = RegimeClassifier.classify(returns, vol)
        assertEquals(1.0, regime.probabilities.values.sum(), 1e-6)
    }
}
