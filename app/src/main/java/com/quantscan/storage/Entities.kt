package com.quantscan.storage

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.quantscan.market.Candle

@Entity(tableName = "candles", primaryKeys = ["coin", "interval", "openTimeMs"])
data class CandleEntity(
    val coin: String,
    val interval: String,
    val openTimeMs: Long,
    val closeTimeMs: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double,
    val tradesCount: Int
) {
    fun toDomain() = Candle(
        coin = coin,
        interval = interval,
        openTimeMs = openTimeMs,
        closeTimeMs = closeTimeMs,
        open = open,
        high = high,
        low = low,
        close = close,
        volume = volume,
        tradesCount = tradesCount
    )
}

fun Candle.toEntity() = CandleEntity(
    coin = coin,
    interval = interval,
    openTimeMs = openTimeMs,
    closeTimeMs = closeTimeMs,
    open = open,
    high = high,
    low = low,
    close = close,
    volume = volume,
    tradesCount = tradesCount
)

@Entity(tableName = "decisions")
data class DecisionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val coin: String,
    val action: String,
    val score: Double,
    val expectedReturn: Double,
    val confidence: Double,
    val volatility: Double,
    val cvar95: Double,
    val referencePrice: Double,
    val suggestedStop: Double,
    val suggestedTarget: Double,
    val regime: String,
    val rationale: String,
    val modelVersion: String,
    val timestampMs: Long
)

@Entity(tableName = "trades")
data class TradeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val coin: String,
    val isLong: Boolean,
    val entryPrice: Double,
    val exitPrice: Double?,
    val size: Double,
    val pnlUsd: Double,
    val feesUsd: Double,
    val mode: String,
    val status: String,
    val openTimeMs: Long,
    val closeTimeMs: Long?
)

@Entity(tableName = "equity_points")
data class EquityPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val equityUsd: Double,
    val isSimulated: Boolean
)

@Entity(tableName = "diagnostic_logs")
data class DiagnosticLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val level: String,
    val tag: String,
    val message: String
)
