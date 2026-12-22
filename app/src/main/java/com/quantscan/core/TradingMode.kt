package com.quantscan.core

import kotlinx.serialization.Serializable

@Serializable
enum class TradingMode(val displayName: String, val shortLabel: String) {
    OBSERVATION("Observação", "OBS"),
    SIMULATION("Simulação", "SIM"),
    LIVE("Execução Real", "REAL");

    fun allowsOrderSubmission(): Boolean = this == LIVE
    fun allowsSimulatedOrders(): Boolean = this == SIMULATION
}

@Serializable
enum class HyperliquidNetwork(val restBaseUrl: String, val wsUrl: String, val label: String) {
    MAINNET(
        restBaseUrl = "https://api.hyperliquid.xyz",
        wsUrl = "wss://api.hyperliquid.xyz/ws",
        label = "Mainnet"
    ),
    TESTNET(
        restBaseUrl = "https://api.hyperliquid-testnet.xyz",
        wsUrl = "wss://api.hyperliquid-testnet.xyz/ws",
        label = "Testnet"
    )
}
