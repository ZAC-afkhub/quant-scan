package com.quantscan.portfolio

data class Position(
    val coin: String,
    val size: Double, // positivo = long, negativo = short
    val entryPrice: Double,
    val markPrice: Double,
    val unrealizedPnlUsd: Double,
    val marginUsedUsd: Double,
    val leverage: Double,
    val liquidationPrice: Double? = null,
    val stopLossPrice: Double? = null,
    val takeProfitPrice: Double? = null,
    val isSimulated: Boolean = true
) {
    val notionalUsd: Double get() = kotlin.math.abs(size) * markPrice
    val isLong: Boolean get() = size > 0.0
}

data class EquityPoint(
    val timestampMs: Long,
    val equityUsd: Double,
    val isSimulated: Boolean
)

data class PortfolioSnapshot(
    val totalEquityUsd: Double,
    val availableBalanceUsd: Double,
    val marginUsedUsd: Double,
    val realizedPnlUsd: Double,
    val unrealizedPnlUsd: Double,
    val dailyPnlUsd: Double,
    val currentDrawdownPct: Double,
    val positions: List<Position>,
    val isSimulated: Boolean,
    val lastSyncedMs: Long
)

data class ReinvestmentConfig(
    val enabled: Boolean = true,
    val percentOfRealizedProfit: Double = 30.0
)

data class ReinvestmentCalculation(
    val realizedProfitUsd: Double,
    val unrealizedProfitIgnoredUsd: Double,
    val reinvestmentPercent: Double,
    val allocatedToReinvestUsd: Double,
    val retainedReserveUsd: Double,
    val isReconciled: Boolean
)
