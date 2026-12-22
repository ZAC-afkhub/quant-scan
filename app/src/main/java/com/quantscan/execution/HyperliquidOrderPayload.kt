package com.quantscan.execution

import com.quantscan.core.MathUtils
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Locale
import kotlin.math.pow

@Serializable
data class LimitTifDto(
    val tif: String = "Gtc" // "Alo", "Ioc", "Gtc"
)

@Serializable
data class TriggerOrderTypeDto(
    val isMarket: Boolean = true,
    val triggerPx: String,
    val tpsl: String // "tp" ou "sl"
)

@Serializable
data class OrderTypeDto(
    val limit: LimitTifDto? = null,
    val trigger: TriggerOrderTypeDto? = null
)

@Serializable
data class HyperliquidOrderWire(
    @SerialName("a") val assetIndex: Int,
    @SerialName("b") val isBuy: Boolean,
    @SerialName("p") val limitPrice: String,
    @SerialName("s") val size: String,
    @SerialName("r") val reduceOnly: Boolean,
    @SerialName("t") val orderType: OrderTypeDto,
    @SerialName("c") val cloid: String? = null
)

@Serializable
data class OrderActionPayload(
    val type: String = "order",
    val orders: List<HyperliquidOrderWire>,
    val grouping: String = "na" // "na", "normalTpsl", "positionTpsl"
)

@Serializable
data class CancelWire(
    @SerialName("a") val assetIndex: Int,
    @SerialName("o") val oid: Long
)

@Serializable
data class CancelActionPayload(
    val type: String = "cancel",
    val cancels: List<CancelWire>
)

object HyperliquidOrderFormatter {

    fun formatSize(rawSize: Double, szDecimals: Int): String {
        val factor = 10.0.pow(szDecimals.coerceIn(0, 6))
        val rounded = kotlin.math.floor(rawSize * factor) / factor
        return String.format(Locale.US, "%.${szDecimals.coerceIn(0, 6)}f", rounded)
            .trimEnd('0')
            .trimEnd('.')
            .ifEmpty { "0" }
    }

    fun formatPrice(rawPrice: Double, maxDecimals: Int = 6): String {
        val rounded = MathUtils.roundToSignificantDigits(rawPrice, sigFigs = 5, maxDecimals = maxDecimals)
        return String.format(Locale.US, "%.${maxDecimals}f", rounded)
            .trimEnd('0')
            .trimEnd('.')
            .ifEmpty { "0" }
    }

    fun buildLimitOrder(
        assetIndex: Int,
        isBuy: Boolean,
        price: Double,
        size: Double,
        szDecimals: Int,
        reduceOnly: Boolean = false,
        tif: String = "Gtc",
        cloid: String? = null
    ): OrderActionPayload {
        return OrderActionPayload(
            orders = listOf(
                HyperliquidOrderWire(
                    assetIndex = assetIndex,
                    isBuy = isBuy,
                    limitPrice = formatPrice(price),
                    size = formatSize(size, szDecimals),
                    reduceOnly = reduceOnly,
                    orderType = OrderTypeDto(limit = LimitTifDto(tif = tif)),
                    cloid = cloid
                )
            ),
            grouping = "na"
        )
    }

    fun buildMarketSlippageOrder(
        assetIndex: Int,
        isBuy: Boolean,
        midPrice: Double,
        size: Double,
        szDecimals: Int,
        maxSlippageBps: Double = 30.0,
        reduceOnly: Boolean = false
    ): OrderActionPayload {
        val slip = maxSlippageBps / 10_000.0
        val aggressivePrice = if (isBuy) midPrice * (1.0 + slip) else midPrice * (1.0 - slip)
        return buildLimitOrder(
            assetIndex = assetIndex,
            isBuy = isBuy,
            price = aggressivePrice,
            size = size,
            szDecimals = szDecimals,
            reduceOnly = reduceOnly,
            tif = "Ioc"
        )
    }
}
