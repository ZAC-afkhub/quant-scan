package com.quantscan

import com.quantscan.core.HyperliquidNetwork
import com.quantscan.execution.HyperliquidOrderFormatter
import com.quantscan.execution.HyperliquidSigner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HyperliquidSignerTest {

    // Chave de teste pública (NUNCA usar em produção / nunca depositar fundos)
    private val testKey = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

    @Test
    fun validatesPrivateKeyHexCorrectly() {
        assertTrue(HyperliquidSigner.isValidPrivateKeyHex(testKey))
        assertTrue(HyperliquidSigner.isValidPrivateKeyHex("0x$testKey"))
        assertFalse(HyperliquidSigner.isValidPrivateKeyHex("not-a-key"))
        assertFalse(HyperliquidSigner.isValidPrivateKeyHex("0".repeat(64)))
    }

    @Test
    fun keccak256MatchesEmptyStringVector() {
        val hash = HyperliquidSigner.keccak256(ByteArray(0))
        val hex = hash.joinToString("") { "%02x".format(it) }
        assertEquals("c5d2460186f7233c927e7db2dcc703c0e500b653ca82273b7bfad8045d85a470", hex)
    }

    @Test
    fun signsOrderDeterministicallyAndDiffersByNetwork() {
        val action = HyperliquidOrderFormatter.buildMarketSlippageOrder(
            assetIndex = 0,
            isBuy = true,
            midPrice = 95000.0,
            size = 0.001,
            szDecimals = 5
        )
        val nonce = 1_735_689_600_000L
        val sigTestnet1 = HyperliquidSigner.signOrderAction(action, nonce, testKey, HyperliquidNetwork.TESTNET)
        val sigTestnet2 = HyperliquidSigner.signOrderAction(action, nonce, testKey, HyperliquidNetwork.TESTNET)
        val sigMainnet = HyperliquidSigner.signOrderAction(action, nonce, testKey, HyperliquidNetwork.MAINNET)

        assertEquals(sigTestnet1, sigTestnet2)
        assertTrue(sigTestnet1.v == 27 || sigTestnet1.v == 28)
        assertTrue(sigTestnet1.r.startsWith("0x") && sigTestnet1.r.length == 66)
        assertTrue(sigTestnet1.s.startsWith("0x") && sigTestnet1.s.length == 66)
        assertTrue(sigTestnet1.r != sigMainnet.r || sigTestnet1.s != sigMainnet.s)
    }

    @Test
    fun derivesValidEvmAddress() {
        val addr = HyperliquidSigner.deriveAddress(testKey)
        assertTrue(addr.startsWith("0x") && addr.length == 42)
    }
}
