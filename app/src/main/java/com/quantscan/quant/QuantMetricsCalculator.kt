package com.quantscan.quant

import com.quantscan.core.MathUtils
import kotlin.math.abs
import kotlin.math.sqrt

data class PerformanceMetrics(
    val sampleSize: Int,
    val spearmanIc: Double,
    val tStatistic: Double,
    val winRate: Double,
    val averageReturn: Double,
    val sharpeRatio: Double,
    val sortinoRatio: Double,
    val maxDrawdown: Double,
    val profitFactor: Double,
    val expectancy: Double,
    val cvar95: Double
)

object QuantMetricsCalculator {

    fun calculate(
        tradeReturns: DoubleArray,
        predictions: DoubleArray? = null,
        actuals: DoubleArray? = null,
        periodsPerYear: Double = 8760.0 // 1h crypto (24*365)
    ): PerformanceMetrics {
        if (tradeReturns.isEmpty()) {
            return PerformanceMetrics(0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        }

        val n = tradeReturns.size
        val avg = MathUtils.mean(tradeReturns)
        val std = MathUtils.stdDev(tradeReturns)
        val sharpe = MathUtils.safeDiv(avg, std) * sqrt(periodsPerYear)

        val downsides = tradeReturns.filter { it < 0.0 }.toDoubleArray()
        val downsideStd = if (downsides.size >= 2) MathUtils.stdDev(downsides) else 0.0
        val sortino = MathUtils.safeDiv(avg, downsideStd) * sqrt(periodsPerYear)

        var wins = 0
        var grossProfit = 0.0
        var grossLoss = 0.0
        for (r in tradeReturns) {
            if (r > 0.0) {
                wins++
                grossProfit += r
            } else if (r < 0.0) {
                grossLoss += abs(r)
            }
        }
        val winRate = wins.toDouble() / n
        val avgWin = if (wins > 0) grossProfit / wins else 0.0
        val losses = n - wins
        val avgLoss = if (losses > 0) grossLoss / losses else 0.0
        val profitFactor = if (grossLoss > 1e-12) grossProfit / grossLoss else if (grossProfit > 0) 99.0 else 0.0
        val expectancy = (winRate * avgWin) - ((1.0 - winRate) * avgLoss)

        // Maximum drawdown sobre curva de capital composta
        var equity = 1.0
        var peak = 1.0
        var maxDd = 0.0
        for (r in tradeReturns) {
            equity *= (1.0 + r).coerceAtLeast(0.01)
            if (equity > peak) peak = equity
            val dd = if (peak > 0.0) (peak - equity) / peak else 0.0
            if (dd > maxDd) maxDd = dd
        }

        // CVaR 5% (média dos piores 5% dos retornos)
        val sorted = tradeReturns.copyOf().apply { sort() }
        val tailCount = maxOf(1, (n * 0.05).toInt())
        var tailSum = 0.0
        for (i in 0 until tailCount) tailSum += sorted[i]
        val cvar95 = tailSum / tailCount

        val ic = if (predictions != null && actuals != null) {
            MathUtils.spearmanCorrelation(predictions, actuals)
        } else 0.0
        val tStat = MathUtils.tStatisticFromCorrelation(ic, predictions?.size ?: n)

        return PerformanceMetrics(
            sampleSize = n,
            spearmanIc = ic,
            tStatistic = tStat,
            winRate = winRate,
            averageReturn = avg,
            sharpeRatio = sharpe,
            sortinoRatio = sortino,
            maxDrawdown = maxDd,
            profitFactor = profitFactor,
            expectancy = expectancy,
            cvar95 = cvar95
        )
    }
}
