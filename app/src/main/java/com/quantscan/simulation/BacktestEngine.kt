package com.quantscan.simulation

import com.quantscan.market.Candle
import com.quantscan.quant.FeatureExtractor
import com.quantscan.quant.Preprocessor
import com.quantscan.quant.QuantMetricsCalculator
import com.quantscan.quant.RidgeRegressionModel
import com.quantscan.quant.VolatilityModels
import kotlin.math.abs

/**
 * Motor de backtesting histórico walk-forward sem vazamento de informação futura (look-ahead bias).
 */
class BacktestEngine(
    private val ridgeModel: RidgeRegressionModel = RidgeRegressionModel(alpha = 12.0)
) {

    fun runWalkForward(candles: List<Candle>, config: BacktestConfig): BacktestResult {
        val series = Preprocessor.process(candles)
        val n = series.candles.size
        if (n < config.trainWindowBars + 15) {
            return BacktestResult(
                coin = config.coin,
                config = config,
                initialCapitalUsd = config.initialCapitalUsd,
                finalEquityUsd = config.initialCapitalUsd,
                cumulativeReturnPct = 0.0,
                totalTrades = 0,
                metrics = QuantMetricsCalculator.calculate(DoubleArray(0)),
                equityCurve = listOf(System.currentTimeMillis() to config.initialCapitalUsd),
                trades = emptyList(),
                outOfSampleWalkForwardBars = 0
            )
        }

        val ewmaVols = VolatilityModels.ewmaSeries(series.winsorizedReturns, lambda = 0.94)
        val costPerSide = (config.takerFeeBps + config.slippageBps) / 10_000.0
        val fundingPerBar = config.fundingBpsPerBar / 10_000.0

        var equity = config.initialCapitalUsd
        val equityCurve = mutableListOf<Pair<Long, Double>>()
        val trades = mutableListOf<SimulatedTrade>()
        val barReturns = mutableListOf<Double>()
        val preds = mutableListOf<Double>()
        val actuals = mutableListOf<Double>()

        var positionDir = 0 // 1 long, -1 short, 0 flat
        var entryPrice = 0.0
        var entryTime = 0L
        var posSize = 0.0

        var modelState = fitWindow(series.candles, series.winsorizedReturns, ewmaVols, 36, config.trainWindowBars)
        var lastRefit = config.trainWindowBars
        var oosBars = 0

        for (i in config.trainWindowBars until n - 1) {
            if (i - lastRefit >= config.stepBars) {
                modelState = fitWindow(
                    series.candles,
                    series.winsorizedReturns,
                    ewmaVols,
                    (i - config.trainWindowBars).coerceAtLeast(36),
                    i
                )
                lastRefit = i
            }

            val bar = series.candles[i]
            val nextBar = series.candles[i + 1]
            val fv = FeatureExtractor.extractAt(series.candles, series.winsorizedReturns, ewmaVols, i)
            val predictedRet = if (modelState != null && fv != null) {
                ridgeModel.predict(modelState, fv.values)
            } else 0.0

            val actualNextRet = kotlin.math.ln(nextBar.close / bar.close)
            preds += predictedRet
            actuals += actualNextRet
            oosBars++

            // Avalia saída por SL/TP ou reversão de sinal
            if (positionDir != 0) {
                val rawMove = if (positionDir == 1) {
                    (nextBar.close - entryPrice) / entryPrice
                } else {
                    (entryPrice - nextBar.close) / entryPrice
                }
                val hitSl = rawMove <= -config.stopLossPct
                val hitTp = rawMove >= config.takeProfitPct
                val flip = (positionDir == 1 && predictedRet < -costPerSide * 2.5) ||
                    (positionDir == -1 && predictedRet > costPerSide * 2.5)

                if (hitSl || hitTp || flip) {
                    val exitPrice = nextBar.close
                    val notional = posSize * entryPrice
                    val fees = notional * costPerSide * 2.0
                    val pnl = (positionDir * posSize * (exitPrice - entryPrice)) - fees
                    val retPct = if (equity > 0.0) pnl / equity else 0.0
                    equity = (equity + pnl).coerceAtLeast(0.0)
                    barReturns += retPct
                    trades += SimulatedTrade(
                        coin = config.coin,
                        isLong = positionDir == 1,
                        entryTimeMs = entryTime,
                        exitTimeMs = nextBar.openTimeMs,
                        entryPrice = entryPrice,
                        exitPrice = exitPrice,
                        size = posSize,
                        pnlUsd = pnl,
                        returnPct = retPct,
                        feesUsd = fees,
                        exitReason = when {
                            hitSl -> "Stop-Loss"
                            hitTp -> "Take-Profit"
                            else -> "Sinal"
                        }
                    )
                    positionDir = 0
                } else {
                    // Custo de funding enquanto posicionado
                    val fundCost = posSize * bar.close * fundingPerBar
                    equity = (equity - fundCost).coerceAtLeast(0.0)
                }
            }

            // Avalia nova entrada quando flat e edge > custos estimados
            if (positionDir == 0 && equity > 10.0 && abs(predictedRet) > costPerSide * 2.4) {
                positionDir = if (predictedRet > 0.0) 1 else -1
                entryPrice = nextBar.open
                entryTime = nextBar.openTimeMs
                val notional = equity * 0.25 * config.leverage.coerceIn(1.0, 5.0)
                posSize = if (entryPrice > 0.0) notional / entryPrice else 0.0
            }

            equityCurve += nextBar.openTimeMs to equity
        }

        val metrics = QuantMetricsCalculator.calculate(
            tradeReturns = barReturns.toDoubleArray(),
            predictions = preds.toDoubleArray(),
            actuals = actuals.toDoubleArray()
        )
        val cumPct = if (config.initialCapitalUsd > 0.0) {
            ((equity - config.initialCapitalUsd) / config.initialCapitalUsd) * 100.0
        } else 0.0

        return BacktestResult(
            coin = config.coin,
            config = config,
            initialCapitalUsd = config.initialCapitalUsd,
            finalEquityUsd = equity,
            cumulativeReturnPct = cumPct,
            totalTrades = trades.size,
            metrics = metrics,
            equityCurve = equityCurve,
            trades = trades,
            outOfSampleWalkForwardBars = oosBars
        )
    }

    private fun fitWindow(
        candles: List<Candle>,
        returns: DoubleArray,
        ewmaVols: DoubleArray,
        startIdx: Int,
        endIdx: Int
    ) = run {
        val xs = mutableListOf<DoubleArray>()
        val ys = mutableListOf<Double>()
        for (i in startIdx until endIdx - 1) {
            val fv = FeatureExtractor.extractAt(candles, returns, ewmaVols, i) ?: continue
            val y = kotlin.math.ln(candles[i + 1].close / candles[i].close)
            xs += fv.values
            ys += y
        }
        if (xs.size >= 30) ridgeModel.fitAndValidate(xs.toTypedArray(), ys.toDoubleArray()) else null
    }
}
