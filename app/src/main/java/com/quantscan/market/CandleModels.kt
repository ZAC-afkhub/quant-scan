package com.quantscan.market

enum class ConnectionState(val label: String) {
    DISCONNECTED("Desconectado"),
    CONNECTING("Conectando"),
    CONNECTED("Conectado"),
    RECONNECTING("Reconectando"),
    ERROR("Erro de conexão")
}

data class Candle(
    val coin: String,
    val interval: String,
    val openTimeMs: Long,
    val closeTimeMs: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double,
    val tradesCount: Int = 0
)

data class AssetMetaInfo(
    val index: Int,
    val name: String,
    val szDecimals: Int,
    val maxLeverage: Int
)

data class AssetMarketSnapshot(
    val coin: String,
    val assetIndex: Int,
    val markPrice: Double,
    val midPrice: Double,
    val oraclePrice: Double = 0.0,
    val prevDayPx: Double = 0.0,
    val change24hPct: Double = 0.0,
    val dayNtlVolume: Double = 0.0,
    val fundingRate: Double = 0.0,
    val openInterest: Double = 0.0,
    val spreadBps: Double? = null,
    val lastUpdatedMs: Long = System.currentTimeMillis()
)
