package com.quantscan.quant

import com.quantscan.core.MathUtils
import kotlin.math.exp
import kotlin.random.Random

data class MonteCarloResult(
    val simulations: Int,
    val horizonBars: Int,
    val expectedCumulativeReturn: Double,
    val medianReturn: Double,
    val lossProbability: Double,
    val var95: Double,
    val cvar95: Double,
    val ciLow95: Double,
    val ciHigh95: Double,
    val expectedMaxDrawdown: Double,
    val worstMaxDrawdown95: Double
)

/**
 * Simulação de Monte Carlo via Block Bootstrap de resíduos para preservar dependência serial.
 */
object MonteCarloSimulator {

    fun simulate(
        residuals: DoubleArray,
        driftPerBar: Double = 0.0,
        simulations: Int = 400,
        horizonBars: Int = 24,
        blockSize: Int = 4,
        seed: Long? = null
    ): MonteCarloResult {
        val safeSims = simulations.coerceIn(50, 2000)
        val safeHorizon = horizonBars.coerceIn(4, 120)
        val safeBlock = blockSize.coerceIn(1, maxOf(1, residuals.size / 3))

        if (residuals.size < 8) {
            return MonteCarloResult(
                simulations = 0,
                horizonBars = safeHorizon,
                expectedCumulativeReturn = 0.0,
                medianReturn = 0.0,
                lossProbability = 0.5,
                var95 = 0.0,
                cvar95 = 0.0,
                ciLow95 = 0.0,
                ciHigh95 = 0.0,
                expectedMaxDrawdown = 0.0,
                worstMaxDrawdown95 = 0.0
            )
        }

        val rng = if (seed != null) Random(seed) else Random(System.nanoTime())
        val terminalReturns = DoubleArray(safeSims)
        val maxDrawdowns = DoubleArray(safeSims)
        var lossCount = 0

        for (s in 0 until safeSims) {
            var equity = 1.0
            var peak = 1.0
            var maxDd = 0.0
            var step = 0

            while (step < safeHorizon) {
                val maxStart = (residuals.size - safeBlock).coerceAtLeast(0)
                val startIdx = if (maxStart == 0) 0 else rng.nextInt(maxStart + 1)
                for (b in 0 until safeBlock) {
                    if (step >= safeHorizon) break
                    val r = (driftPerBar + residuals[(startIdx + b) % residuals.size]).coerceIn(-0.4, 0.4)
                    equity *= exp(r)
                    if (equity > peak) peak = equity
                    val dd = if (peak > 0.0) (peak - equity) / peak else 0.0
                    if (dd > maxDd) maxDd = dd
                    step++
                }
            }

            val cumRet = equity - 1.0
            terminalReturns[s] = cumRet
            maxDrawdowns[s] = maxDd
            if (cumRet < 0.0) lossCount++
        }

        val sorted = terminalReturns.copyOf().apply { sort() }
        val tailCount = maxOf(1, (safeSims * 0.05).toInt())
        var tailSum = 0.0
        for (i in 0 until tailCount) tailSum += sorted[i]
        val cvar95 = (tailSum / tailCount).coerceAtMost(0.0)
        val var95 = sorted[(tailCount - 1).coerceAtLeast(0)].coerceAtMost(0.0)

        return MonteCarloResult(
            simulations = safeSims,
            horizonBars = safeHorizon,
            expectedCumulativeReturn = MathUtils.mean(terminalReturns),
            medianReturn = MathUtils.percentile(terminalReturns, 0.5),
            lossProbability = lossCount.toDouble() / safeSims,
            var95 = var95,
            cvar95 = cvar95,
            ciLow95 = MathUtils.percentile(terminalReturns, 0.025),
            ciHigh95 = MathUtils.percentile(terminalReturns, 0.975),
            expectedMaxDrawdown = MathUtils.mean(maxDrawdowns),
            worstMaxDrawdown95 = MathUtils.percentile(maxDrawdowns, 0.95)
        )
    }
}
