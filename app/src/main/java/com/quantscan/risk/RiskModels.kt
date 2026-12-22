package com.quantscan.risk

data class RiskLimits(
    val maxAssetExposurePct: Double = 0.25,
    val maxTotalExposurePct: Double = 0.80,
    val maxDailyLossPct: Double = 0.03,
    val maxDrawdownPct: Double = 0.12,
    val maxLeverage: Double = 2.0,
    val maxCvar95Pct: Double = 0.08,
    val kellyFraction: Double = 0.25,
    val minNotionalUsd: Double = 10.0,
    val takerFeeBps: Double = 4.5,
    val slippageBps: Double = 5.0
)

data class CostEstimate(
    val feeUsd: Double,
    val slippageUsd: Double,
    val fundingUsd: Double,
    val totalCostUsd: Double,
    val totalCostPct: Double
)

data class RiskDecision(
    val approved: Boolean,
    val recommendedNotionalUsd: Double,
    val recommendedSize: Double,
    val effectiveLeverage: Double,
    val kellyRaw: Double,
    val kellyAdjusted: Double,
    val cvar95: Double,
    val costEstimate: CostEstimate,
    val stopLossPrice: Double,
    val takeProfitPrice: Double,
    val blocks: List<String>
)
