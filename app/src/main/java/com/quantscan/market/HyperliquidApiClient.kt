package com.quantscan.market

import com.quantscan.core.DiagnosticsLogger
import com.quantscan.core.HyperliquidNetwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class HyperliquidApiClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build(),
    private val logger: DiagnosticsLogger? = null
) {
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private suspend fun postInfo(network: HyperliquidNetwork, body: JsonObject): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url("${network.restBaseUrl}/info")
                    .post(body.toString().toRequestBody(jsonMediaType))
                    .header("Content-Type", "application/json")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code}: ${raw.take(200)}")
                    }
                    raw
                }
            }.onFailure { err ->
                logger?.warn("HyperliquidAPI", "Falha em /info: ${err.message}")
            }
        }

    suspend fun fetchAllMids(network: HyperliquidNetwork): Result<Map<String, Double>> {
        val payload = buildJsonObject { put("type", "allMids") }
        return postInfo(network, payload).mapCatching { raw ->
            parseAllMids(raw)
        }
    }

    suspend fun fetchMetaAndMarketSnapshots(
        network: HyperliquidNetwork
    ): Result<Pair<List<AssetMetaInfo>, Map<String, AssetMarketSnapshot>>> {
        val payload = buildJsonObject { put("type", "metaAndAssetCtxs") }
        return postInfo(network, payload).mapCatching { raw ->
            parseMetaAndAssetCtxs(raw)
        }
    }

    suspend fun fetchCandleSnapshot(
        network: HyperliquidNetwork,
        coin: String,
        interval: String,
        startTimeMs: Long,
        endTimeMs: Long = System.currentTimeMillis()
    ): Result<List<Candle>> {
        val payload = buildJsonObject {
            put("type", "candleSnapshot")
            put(
                "req",
                buildJsonObject {
                    put("coin", coin)
                    put("interval", interval)
                    put("startTime", startTimeMs)
                    put("endTime", endTimeMs)
                }
            )
        }
        return postInfo(network, payload).mapCatching { raw ->
            parseCandles(raw)
        }
    }

    suspend fun fetchL2SpreadBps(network: HyperliquidNetwork, coin: String): Result<Double?> {
        val payload = buildJsonObject {
            put("type", "l2Book")
            put("coin", coin)
        }
        return postInfo(network, payload).mapCatching { raw ->
            val book = json.decodeFromString<L2BookDto>(raw)
            val bestBid = book.levels.getOrNull(0)?.firstOrNull()?.px?.toDoubleOrNull()
            val bestAsk = book.levels.getOrNull(1)?.firstOrNull()?.px?.toDoubleOrNull()
            if (bestBid != null && bestAsk != null && bestBid > 0.0 && bestAsk >= bestBid) {
                val mid = (bestBid + bestAsk) / 2.0
                ((bestAsk - bestBid) / mid) * 10_000.0
            } else {
                null
            }
        }
    }

    suspend fun fetchClearinghouseState(
        network: HyperliquidNetwork,
        userAddress: String
    ): Result<ClearinghouseStateDto> {
        val payload = buildJsonObject {
            put("type", "clearinghouseState")
            put("user", userAddress.trim())
        }
        return postInfo(network, payload).mapCatching { raw ->
            json.decodeFromString<ClearinghouseStateDto>(raw)
        }
    }

    suspend fun fetchOpenOrders(
        network: HyperliquidNetwork,
        userAddress: String
    ): Result<List<OpenOrderDto>> {
        val payload = buildJsonObject {
            put("type", "openOrders")
            put("user", userAddress.trim())
        }
        return postInfo(network, payload).mapCatching { raw ->
            json.decodeFromString<List<OpenOrderDto>>(raw)
        }
    }

    suspend fun fetchUserFills(
        network: HyperliquidNetwork,
        userAddress: String
    ): Result<List<UserFillDto>> {
        val payload = buildJsonObject {
            put("type", "userFills")
            put("user", userAddress.trim())
        }
        return postInfo(network, payload).mapCatching { raw ->
            json.decodeFromString<List<UserFillDto>>(raw)
        }
    }

    fun parseAllMids(raw: String): Map<String, Double> {
        val map = json.decodeFromString<Map<String, String>>(raw)
        return map.mapNotNull { (k, v) ->
            v.toDoubleOrNull()?.let { k to it }
        }.toMap()
    }

    fun parseCandles(raw: String): List<Candle> {
        val dtos = json.decodeFromString<List<CandleDto>>(raw)
        return dtos.mapNotNull { it.toDomain() }.sortedBy { it.openTimeMs }
    }

    fun parseMetaAndAssetCtxs(
        raw: String
    ): Pair<List<AssetMetaInfo>, Map<String, AssetMarketSnapshot>> {
        val rootArray: JsonArray = json.parseToJsonElement(raw).jsonArray
        val meta = json.decodeFromJsonElement<PerpMetaDto>(rootArray[0])
        val ctxs = json.decodeFromJsonElement<List<AssetCtxDto>>(rootArray[1])
        val now = System.currentTimeMillis()
        val metas = mutableListOf<AssetMetaInfo>()
        val snapshots = mutableMapOf<String, AssetMarketSnapshot>()

        meta.universe.forEachIndexed { idx, u ->
            metas += AssetMetaInfo(
                index = idx,
                name = u.name,
                szDecimals = u.szDecimals,
                maxLeverage = u.maxLeverage
            )
            val ctx = ctxs.getOrNull(idx) ?: return@forEachIndexed
            val mark = ctx.markPx?.toDoubleOrNull() ?: 0.0
            val mid = ctx.midPx?.toDoubleOrNull() ?: mark
            val prev = ctx.prevDayPx?.toDoubleOrNull() ?: 0.0
            val change = if (prev > 0.0 && mark > 0.0) ((mark - prev) / prev) * 100.0 else 0.0
            snapshots[u.name] = AssetMarketSnapshot(
                coin = u.name,
                assetIndex = idx,
                markPrice = mark,
                midPrice = mid,
                oraclePrice = ctx.oraclePx?.toDoubleOrNull() ?: 0.0,
                prevDayPx = prev,
                change24hPct = change,
                dayNtlVolume = ctx.dayNtlVlm?.toDoubleOrNull() ?: 0.0,
                fundingRate = ctx.funding?.toDoubleOrNull() ?: 0.0,
                openInterest = ctx.openInterest?.toDoubleOrNull() ?: 0.0,
                lastUpdatedMs = now
            )
        }
        return metas to snapshots
    }

    fun intervalToMillis(interval: String): Long = when (interval) {
        "1m" -> 60_000L
        "3m" -> 3 * 60_000L
        "5m" -> 5 * 60_000L
        "15m" -> 15 * 60_000L
        "30m" -> 30 * 60_000L
        "1h" -> 60 * 60_000L
        "2h" -> 2 * 60 * 60_000L
        "4h" -> 4 * 60 * 60_000L
        "8h" -> 8 * 60 * 60_000L
        "12h" -> 12 * 60 * 60_000L
        "1d" -> 24 * 60 * 60_000L
        else -> 60 * 60_000L
    }
}
