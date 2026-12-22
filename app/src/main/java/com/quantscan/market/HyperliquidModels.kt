package com.quantscan.market

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class CandleDto(
    @SerialName("t") val openTimeMs: Long,
    @SerialName("T") val closeTimeMs: Long,
    @SerialName("s") val symbol: String,
    @SerialName("i") val interval: String,
    @SerialName("o") val open: String,
    @SerialName("h") val high: String,
    @SerialName("l") val low: String,
    @SerialName("c") val close: String,
    @SerialName("v") val volume: String,
    @SerialName("n") val trades: Int = 0
) {
    fun toDomain(): Candle? {
        val o = open.toDoubleOrNull() ?: return null
        val h = high.toDoubleOrNull() ?: return null
        val l = low.toDoubleOrNull() ?: return null
        val c = close.toDoubleOrNull() ?: return null
        val v = volume.toDoubleOrNull() ?: 0.0
        if (o <= 0.0 || c <= 0.0 || h < l) return null
        return Candle(
            coin = symbol,
            interval = interval,
            openTimeMs = openTimeMs,
            closeTimeMs = closeTimeMs,
            open = o,
            high = h,
            low = l,
            close = c,
            volume = v.coerceAtLeast(0.0),
            tradesCount = trades
        )
    }
}

@Serializable
data class UniverseAssetDto(
    val name: String,
    val szDecimals: Int = 4,
    val maxLeverage: Int = 20
)

@Serializable
data class PerpMetaDto(
    val universe: List<UniverseAssetDto> = emptyList()
)

@Serializable
data class AssetCtxDto(
    val funding: String? = null,
    val openInterest: String? = null,
    val prevDayPx: String? = null,
    val dayNtlVlm: String? = null,
    val premium: String? = null,
    val oraclePx: String? = null,
    val markPx: String? = null,
    val midPx: String? = null
)

@Serializable
data class MarginSummaryDto(
    val accountValue: String = "0",
    val totalNtlPos: String = "0",
    val totalRawUsd: String = "0",
    val totalMarginUsed: String = "0"
)

@Serializable
data class LeverageDto(
    val type: String = "cross",
    val value: Int = 1
)

@Serializable
data class CumFundingDto(
    val allTime: String = "0",
    val sinceOpen: String = "0",
    val sinceChange: String = "0"
)

@Serializable
data class PerpPositionDto(
    val coin: String,
    val szi: String = "0",
    val entryPx: String? = null,
    val positionValue: String = "0",
    val unrealizedPnl: String = "0",
    val returnOnEquity: String = "0",
    val liquidationPx: String? = null,
    val marginUsed: String = "0",
    val leverage: LeverageDto = LeverageDto(),
    val cumFunding: CumFundingDto = CumFundingDto()
)

@Serializable
data class AssetPositionWrapperDto(
    val type: String = "oneWay",
    val position: PerpPositionDto
)

@Serializable
data class ClearinghouseStateDto(
    val marginSummary: MarginSummaryDto = MarginSummaryDto(),
    val crossMarginSummary: MarginSummaryDto = MarginSummaryDto(),
    val withdrawable: String = "0",
    val assetPositions: List<AssetPositionWrapperDto> = emptyList(),
    val time: Long = 0L
)

@Serializable
data class OpenOrderDto(
    val coin: String,
    val side: String,
    val limitPx: String,
    val sz: String,
    val oid: Long,
    val timestamp: Long,
    val origSz: String = "0",
    val cloid: String? = null
)

@Serializable
data class UserFillDto(
    val coin: String,
    val px: String,
    val sz: String,
    val side: String,
    val time: Long,
    val closedPnl: String = "0",
    val fee: String = "0",
    val oid: Long = 0L,
    val tid: Long = 0L
)

@Serializable
data class L2LevelDto(
    val px: String,
    val sz: String,
    val n: Int = 0
)

@Serializable
data class L2BookDto(
    val coin: String = "",
    val time: Long = 0L,
    val levels: List<List<L2LevelDto>> = emptyList()
)

@Serializable
data class WsEnvelopeDto(
    val channel: String = "",
    val data: JsonElement? = null
)

@Serializable
data class WsAllMidsDataDto(
    val mids: Map<String, String> = emptyMap()
)
