package com.quantscan

import com.quantscan.core.QuantScanConfig
import com.quantscan.core.TradingMode
import com.quantscan.execution.HyperliquidOrderFormatter
import com.quantscan.execution.LiveExecutionGate
import com.quantscan.market.HyperliquidApiClient
import com.quantscan.market.HyperliquidWebSocketClient
import com.quantscan.portfolio.Position
import com.quantscan.security.WalletConnectionManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HyperliquidAndExecutionTest {

    @Test
    fun parsesCandleSnapshotJsonCorrectly() {
        val client = HyperliquidApiClient()
        val raw = """
            [
              {"t":1735689600000,"T":1735693199999,"s":"BTC","i":"1h","o":"62739.0","c":"62960.0","h":"63118.0","l":"62711.0","v":"921.9829","n":16396}
            ]
        """.trimIndent()
        val candles = client.parseCandles(raw)
        assertEquals(1, candles.size)
        assertEquals("BTC", candles[0].coin)
        assertEquals(62960.0, candles[0].close, 1e-6)
        assertEquals(921.9829, candles[0].volume, 1e-6)
    }

    @Test
    fun parsesAllMidsJsonCorrectly() {
        val client = HyperliquidApiClient()
        val mids = client.parseAllMids("""{"BTC":"95123.5","ETH":"3420.1"}""")
        assertEquals(95123.5, mids["BTC"] ?: 0.0, 1e-6)
        assertEquals(3420.1, mids["ETH"] ?: 0.0, 1e-6)
    }

    @Test
    fun webSocketBackoffGrowsExponentiallyAndCaps() {
        assertEquals(1_000L, HyperliquidWebSocketClient.computeBackoffMs(0))
        assertEquals(2_000L, HyperliquidWebSocketClient.computeBackoffMs(1))
        assertEquals(4_000L, HyperliquidWebSocketClient.computeBackoffMs(2))
        assertEquals(30_000L, HyperliquidWebSocketClient.computeBackoffMs(10))
    }

    @Test
    fun orderFormatterBuildsLimitPayload() {
        val payload = HyperliquidOrderFormatter.buildLimitOrder(
            assetIndex = 0,
            isBuy = true,
            price = 95123.456,
            size = 0.012349,
            szDecimals = 4
        )
        assertEquals("order", payload.type)
        assertEquals("0.0123", payload.orders[0].size)
        assertEquals("na", payload.grouping)
    }

    @Test
    fun reconciliationDetectsPositionMismatch() {
        val local = listOf(Position("BTC", 0.5, 50000.0, 50500.0, 250.0, 1000.0, 2.0))
        val exchange = listOf(Position("BTC", 0.4, 50000.0, 50500.0, 200.0, 800.0, 2.0))
        val res = LiveExecutionGate.reconcilePositions(local, exchange)
        assertFalse(res.isInSync)
        assertTrue(res.discrepancies.first().contains("BTC"))
    }

    @Test
    fun liveExecutionGateBlocksRealOrdersWithoutFullReadiness() {
        val cfg = QuantScanConfig(tradingMode = TradingMode.LIVE)
        val report = LiveExecutionGate.evaluateReadiness(cfg, unitTestsVerified = true, signingModuleReady = false)
        assertFalse(report.isReadyForLive)
        assertFalse(LiveExecutionGate.canSubmitOrder(TradingMode.LIVE, report))
    }

    @Test
    fun walletAddressValidationRejectsInvalidFormats() {
        assertTrue(WalletConnectionManager.isValidPublicAddress("0x035605fc2f24d65300227189025e90a0d947f16c"))
        assertFalse(WalletConnectionManager.isValidPublicAddress("seed phrase twelve words"))
        assertFalse(WalletConnectionManager.isValidPublicAddress("0x1234"))
    }
}
