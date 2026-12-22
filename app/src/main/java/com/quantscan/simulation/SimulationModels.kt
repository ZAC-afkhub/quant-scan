package com.quantscan.simulation

import com.quantscan.quant.PerformanceMetrics

data class BacktestConfig(
    val coin: String,
    val initialCapitalUsd: Double = 1000.0,
    val takerFeeBps: Double = 4.5,
    val slippageBps: Double = 5.0,
    val fundingBpsPerBar: Double = 0.1,
    val leverage: Double = 1.5,
    val stopLossPct: Double = 0.025,
    val takeProfitPct: Double = 0.05,
    val trainWindowBars: Int = 80,
    val stepBars: Int = 20
)

data class SimulatedTrade(
    val coin: String,
    val isLong: Boolean,
    val entryTimeMs: Long,
    val exitTimeMs: Long,
    val entryPrice: Double,
    val exitPrice: Double,
    val size: Double,
    val pnlUsd: Double,
    val returnPct: Double,
    val feesUsd: Double,
    val exitReason: String
)

data class BacktestResult(
    val coin: String,
    val config: BacktestConfig,
    val initialCapitalUsd: Double,
    val finalEquityUsd: Double,
    val cumulativeReturnPct: Double,
    val totalTrades: Int,
    val metrics: PerformanceMetrics,
    val equityCurve: List<Pair<Long, Double>>,
    val trades: List<SimulatedTrade>,
    val outOfSampleWalkForwardBars: Int,
    val disclaimer: String = "Resultados históricos de backtest/simulação NÃO garantem desempenho futuro."
)
