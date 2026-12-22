package com.quantscan.execution

import com.quantscan.core.DiagnosticsLogger
import com.quantscan.core.HyperliquidNetwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

@Serializable
data class SignedOrderEnvelope(
    val action: OrderActionPayload,
    val nonce: Long,
    val signature: HyperliquidSignatureDto
)

@Serializable
data class SignedCancelEnvelope(
    val action: CancelActionPayload,
    val nonce: Long,
    val signature: HyperliquidSignatureDto
)

data class ExchangeExecutionResult(
    val accepted: Boolean,
    val statusText: String,
    val orderId: Long? = null,
    val filledSize: Double? = null,
    val avgPrice: Double? = null,
    val rawResponse: String = ""
)

/**
 * Cliente real para o endpoint autenticado POST /exchange da Hyperliquid.
 * NUNCA simula execução real: só retorna accepted=true quando a exchange confirma status "ok"
 * sem erro no item de status da ordem.
 */
class HyperliquidExchangeClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build(),
    private val logger: DiagnosticsLogger? = null
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val lastNonce = AtomicLong(0L)

    private fun nextNonce(): Long {
        val now = System.currentTimeMillis()
        while (true) {
            val prev = lastNonce.get()
            val candidate = if (now > prev) now else prev + 1L
            if (lastNonce.compareAndSet(prev, candidate)) return candidate
        }
    }

    suspend fun placeMarketOrder(
        network: HyperliquidNetwork,
        privateKeyHex: String,
        assetIndex: Int,
        isBuy: Boolean,
        midPrice: Double,
        size: Double,
        szDecimals: Int,
        maxSlippageBps: Double = 35.0,
        reduceOnly: Boolean = false
    ): Result<ExchangeExecutionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val action = HyperliquidOrderFormatter.buildMarketSlippageOrder(
                assetIndex = assetIndex,
                isBuy = isBuy,
                midPrice = midPrice,
                size = size,
                szDecimals = szDecimals,
                maxSlippageBps = maxSlippageBps,
                reduceOnly = reduceOnly
            )
            val nonce = nextNonce()
            val sig = HyperliquidSigner.signOrderAction(action, nonce, privateKeyHex, network)
            val bodyJson = json.encodeToString(
                SignedOrderEnvelope.serializer(),
                SignedOrderEnvelope(action = action, nonce = nonce, signature = sig)
            )
            val raw = postExchange(network, bodyJson)
            parseOrderResponse(raw)
        }.onFailure { err ->
            logger?.error("Exchange", "Falha ao enviar ordem: ${err.message}")
        }
    }

    suspend fun cancelOrder(
        network: HyperliquidNetwork,
        privateKeyHex: String,
        assetIndex: Int,
        oid: Long
    ): Result<ExchangeExecutionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val action = CancelActionPayload(cancels = listOf(CancelWire(assetIndex, oid)))
            val nonce = nextNonce()
            val sig = HyperliquidSigner.signCancelAction(action, nonce, privateKeyHex, network)
            val bodyJson = json.encodeToString(
                SignedCancelEnvelope.serializer(),
                SignedCancelEnvelope(action = action, nonce = nonce, signature = sig)
            )
            val raw = postExchange(network, bodyJson)
            val root = json.parseToJsonElement(raw).jsonObject
            val ok = root["status"]?.jsonPrimitive?.content == "ok"
            ExchangeExecutionResult(accepted = ok, statusText = if (ok) "Cancelada" else raw.take(180), rawResponse = raw)
        }.onFailure { err ->
            logger?.error("Exchange", "Falha ao cancelar ordem $oid: ${err.message}")
        }
    }

    private fun postExchange(network: HyperliquidNetwork, bodyJson: String): String {
        val request = Request.Builder()
            .url("${network.restBaseUrl}/exchange")
            .post(bodyJson.toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .build()

        httpClient.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}: ${raw.take(220)}")
            }
            return raw
        }
    }

    internal fun parseOrderResponse(raw: String): ExchangeExecutionResult {
        val root: JsonObject = json.parseToJsonElement(raw).jsonObject
        val status = root["status"]?.jsonPrimitive?.content ?: "error"
        if (status != "ok") {
            return ExchangeExecutionResult(false, "Rejeitada: ${raw.take(180)}", rawResponse = raw)
        }
        val firstStatus = root["response"]
            ?.jsonObject?.get("data")
            ?.jsonObject?.get("statuses")
            ?.jsonArray?.firstOrNull()
            ?.jsonObject

        if (firstStatus == null) {
            return ExchangeExecutionResult(false, "Resposta sem status de ordem", rawResponse = raw)
        }
        firstStatus["error"]?.jsonPrimitive?.content?.let { err ->
            return ExchangeExecutionResult(false, "Erro exchange: $err", rawResponse = raw)
        }
        firstStatus["filled"]?.jsonObject?.let { filled ->
            return ExchangeExecutionResult(
                accepted = true,
                statusText = "Executada (filled)",
                orderId = filled["oid"]?.jsonPrimitive?.content?.toLongOrNull(),
                filledSize = filled["totalSz"]?.jsonPrimitive?.content?.toDoubleOrNull(),
                avgPrice = filled["avgPx"]?.jsonPrimitive?.content?.toDoubleOrNull(),
                rawResponse = raw
            )
        }
        firstStatus["resting"]?.jsonObject?.let { resting ->
            return ExchangeExecutionResult(
                accepted = true,
                statusText = "Aberta no book (resting)",
                orderId = resting["oid"]?.jsonPrimitive?.content?.toLongOrNull(),
                rawResponse = raw
            )
        }
        return ExchangeExecutionResult(false, "Status desconhecido: $firstStatus", rawResponse = raw)
    }
}
