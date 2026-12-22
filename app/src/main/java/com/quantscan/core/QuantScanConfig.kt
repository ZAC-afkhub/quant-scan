package com.quantscan.core

import kotlinx.serialization.Serializable

@Serializable
data class QuantScanConfig(
    val monitoredAssets: List<String> = listOf("BTC", "ETH", "SOL", "ARB", "AVAX", "DOGE"),
    val candleInterval: String = "1h",
    val analysisIntervalSeconds: Int = 60,
    val referenceCapitalUsd: Double = 1000.0,
    val reinvestmentPercent: Double = 30.0,
    val tradingMode: TradingMode = TradingMode.OBSERVATION,
    val network: HyperliquidNetwork = HyperliquidNetwork.TESTNET,
    val walletAddress: String = "",
    val maxAssetExposurePct: Double = 0.25,
    val maxTotalExposurePct: Double = 0.80,
    val maxDailyLossPct: Double = 0.03,
    val maxDrawdownPct: Double = 0.12,
    val maxLeverage: Double = 2.0,
    val defaultStopLossPct: Double = 0.025,
    val defaultTakeProfitPct: Double = 0.05,
    val kellyFraction: Double = 0.25,
    val minConfidenceThreshold: Double = 0.55,
    val takerFeeBps: Double = 4.5,
    val makerFeeBps: Double = 1.5,
    val estimatedSlippageBps: Double = 5.0,
    val monteCarloSimulations: Int = 400,
    val maxCandlesStoredPerAsset: Int = 1000,
    val dataRetentionDays: Int = 30,
    val backgroundMonitoringEnabled: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val liveRiskConfirmed: Boolean = false,
    val liveTestnetValidated: Boolean = false
)
