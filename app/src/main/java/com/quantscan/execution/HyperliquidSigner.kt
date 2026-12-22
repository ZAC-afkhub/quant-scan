package com.quantscan.execution

import com.quantscan.core.HyperliquidNetwork
import kotlinx.serialization.Serializable
import org.bouncycastle.asn1.x9.X9ECParameters
import org.bouncycastle.crypto.digests.KeccakDigest
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.ec.CustomNamedCurves
import org.bouncycastle.crypto.params.ECDomainParameters
import org.bouncycastle.crypto.params.ECPrivateKeyParameters
import org.bouncycastle.crypto.signers.ECDSASigner
import org.bouncycastle.crypto.signers.HMacDSAKCalculator
import org.bouncycastle.math.ec.ECPoint
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder

@Serializable
data class HyperliquidSignatureDto(
    val r: String,
    val s: String,
    val v: Int
)

/**
 * Assinador oficial de ações L1 da Hyperliquid:
 *   msgpack(action) + nonce(uint64 BE) + vaultFlag(0x00) -> Keccak-256 (connectionId)
 *   -> EIP-712 Phantom Agent { source: "a"|"b", connectionId } no domínio "Exchange" (chainId 1337)
 *   -> ECDSA secp256k1 determinístico (RFC 6979) com low-s e v em {27, 28}.
 */
object HyperliquidSigner {

    private val CURVE_PARAMS: X9ECParameters = CustomNamedCurves.getByName("secp256k1")
    private val DOMAIN: ECDomainParameters = ECDomainParameters(
        CURVE_PARAMS.curve,
        CURVE_PARAMS.g,
        CURVE_PARAMS.n,
        CURVE_PARAMS.h
    )
    private val HALF_N: BigInteger = CURVE_PARAMS.n.shiftRight(1)

    private val EIP712_DOMAIN_TYPE_HASH = keccak256(
        "EIP712Domain(string name,string version,uint256 chainId,address verifyingContract)".toByteArray(Charsets.UTF_8)
    )
    private val AGENT_TYPE_HASH = keccak256(
        "Agent(string source,bytes32 connectionId)".toByteArray(Charsets.UTF_8)
    )
    private val L1_DOMAIN_SEPARATOR: ByteArray = run {
        val nameHash = keccak256("Exchange".toByteArray(Charsets.UTF_8))
        val versionHash = keccak256("1".toByteArray(Charsets.UTF_8))
        val chainIdBytes = toBytes32(BigInteger.valueOf(1337L))
        val zeroAddress = ByteArray(32)
        keccak256(concat(EIP712_DOMAIN_TYPE_HASH, nameHash, versionHash, chainIdBytes, zeroAddress))
    }

    fun isValidPrivateKeyHex(hex: String): Boolean {
        val clean = hex.trim().removePrefix("0x").removePrefix("0X")
        if (clean.length != 64) return false
        if (!clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return false
        val d = BigInteger(clean, 16)
        return d > BigInteger.ZERO && d < CURVE_PARAMS.n
    }

    fun deriveAddress(privateKeyHex: String): String {
        val d = parsePrivateKey(privateKeyHex)
        val q: ECPoint = CURVE_PARAMS.g.multiply(d).normalize()
        val pubUncompressed = q.getEncoded(false) // 65 bytes: 0x04 || X || Y
        val hash = keccak256(pubUncompressed.copyOfRange(1, pubUncompressed.size))
        return "0x" + bytesToHex(hash.copyOfRange(12, 32))
    }

    fun signOrderAction(
        action: OrderActionPayload,
        nonce: Long,
        privateKeyHex: String,
        network: HyperliquidNetwork
    ): HyperliquidSignatureDto {
        val msgpackBytes = encodeOrderActionMsgpack(action)
        return signL1ActionBytes(msgpackBytes, nonce, privateKeyHex, network)
    }

    fun signCancelAction(
        action: CancelActionPayload,
        nonce: Long,
        privateKeyHex: String,
        network: HyperliquidNetwork
    ): HyperliquidSignatureDto {
        val msgpackBytes = encodeCancelActionMsgpack(action)
        return signL1ActionBytes(msgpackBytes, nonce, privateKeyHex, network)
    }

    internal fun signL1ActionBytes(
        msgpackAction: ByteArray,
        nonce: Long,
        privateKeyHex: String,
        network: HyperliquidNetwork
    ): HyperliquidSignatureDto {
        val connectionId = computeActionHash(msgpackAction, nonce)
        val source = if (network == HyperliquidNetwork.MAINNET) "a" else "b"
        val sourceHash = keccak256(source.toByteArray(Charsets.UTF_8))
        val structHash = keccak256(concat(AGENT_TYPE_HASH, sourceHash, connectionId))
        val digest = keccak256(concat(byteArrayOf(0x19, 0x01), L1_DOMAIN_SEPARATOR, structHash))
        return signDigest(digest, privateKeyHex)
    }

    internal fun computeActionHash(msgpackAction: ByteArray, nonce: Long): ByteArray {
        val nonceBytes = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putLong(nonce).array()
        // vaultAddress = null -> marcador 0x00
        return keccak256(concat(msgpackAction, nonceBytes, byteArrayOf(0x00)))
    }

    internal fun signDigest(digest: ByteArray, privateKeyHex: String): HyperliquidSignatureDto {
        require(digest.size == 32) { "Digest deve ter 32 bytes" }
        val d = parsePrivateKey(privateKeyHex)
        val signer = ECDSASigner(HMacDSAKCalculator(SHA256Digest()))
        signer.init(true, ECPrivateKeyParameters(d, DOMAIN))
        val sig = signer.generateSignature(digest)
        var r = sig[0]
        var s = sig[1]

        // Normaliza para low-S (EIP-2 / Hyperliquid)
        if (s > HALF_N) {
            s = CURVE_PARAMS.n.subtract(s)
        }

        val expectedAddr = deriveAddress(privateKeyHex).lowercase()
        var recId = -1
        for (i in 0..3) {
            val recovered = recoverAddress(digest, r, s, i)
            if (recovered != null && recovered.lowercase() == expectedAddr) {
                recId = i
                break
            }
        }
        check(recId in 0..1) { "Falha ao calcular recovery id da assinatura ECDSA" }

        return HyperliquidSignatureDto(
            r = "0x" + bytesToHex(toBytes32(r)),
            s = "0x" + bytesToHex(toBytes32(s)),
            v = 27 + recId
        )
    }

    private fun recoverAddress(digest: ByteArray, r: BigInteger, s: BigInteger, recId: Int): String? {
        return runCatching {
            val n = CURVE_PARAMS.n
            val x = r.add(BigInteger.valueOf((recId / 2).toLong()).multiply(n))
            val prime = (CURVE_PARAMS.curve as org.bouncycastle.math.ec.ECCurve.Fp).q
            if (x >= prime) return null

            val compEnc = ByteArray(33)
            compEnc[0] = (0x02 + (recId and 1)).toByte()
            val xBytes = toBytes32(x)
            System.arraycopy(xBytes, 0, compEnc, 1, 32)
            val R = CURVE_PARAMS.curve.decodePoint(compEnc)
            if (!R.multiply(n).isInfinity) return null

            val e = BigInteger(1, digest)
            val eInv = BigInteger.ZERO.subtract(e).mod(n)
            val rInv = r.modInverse(n)
            val srInv = rInv.multiply(s).mod(n)
            val eInvrInv = rInv.multiply(eInv).mod(n)
            val q = org.bouncycastle.math.ec.ECAlgorithms.sumOfTwoMultiplies(CURVE_PARAMS.g, eInvrInv, R, srInv).normalize()
            val pub = q.getEncoded(false)
            val hash = keccak256(pub.copyOfRange(1, pub.size))
            "0x" + bytesToHex(hash.copyOfRange(12, 32))
        }.getOrNull()
    }

    // --- Codificador MessagePack exato preservando ordem de campos exigida pela Hyperliquid ---

    internal fun encodeOrderActionMsgpack(action: OrderActionPayload): ByteArray {
        val out = ByteArrayOutputStream()
        writeMapHeader(out, 3)
        writeString(out, "type"); writeString(out, action.type)
        writeString(out, "orders")
        writeArrayHeader(out, action.orders.size)
        for (o in action.orders) {
            val fieldCount = if (o.cloid != null) 7 else 6
            writeMapHeader(out, fieldCount)
            writeString(out, "a"); writeInt(out, o.assetIndex.toLong())
            writeString(out, "b"); writeBool(out, o.isBuy)
            writeString(out, "p"); writeString(out, o.limitPrice)
            writeString(out, "s"); writeString(out, o.size)
            writeString(out, "r"); writeBool(out, o.reduceOnly)
            writeString(out, "t")
            when {
                o.orderType.limit != null -> {
                    writeMapHeader(out, 1)
                    writeString(out, "limit")
                    writeMapHeader(out, 1)
                    writeString(out, "tif"); writeString(out, o.orderType.limit.tif)
                }
                o.orderType.trigger != null -> {
                    val tr = o.orderType.trigger
                    writeMapHeader(out, 1)
                    writeString(out, "trigger")
                    writeMapHeader(out, 3)
                    writeString(out, "isMarket"); writeBool(out, tr.isMarket)
                    writeString(out, "triggerPx"); writeString(out, tr.triggerPx)
                    writeString(out, "tpsl"); writeString(out, tr.tpsl)
                }
                else -> writeMapHeader(out, 0)
            }
            if (o.cloid != null) {
                writeString(out, "c"); writeString(out, o.cloid)
            }
        }
        writeString(out, "grouping"); writeString(out, action.grouping)
        return out.toByteArray()
    }

    internal fun encodeCancelActionMsgpack(action: CancelActionPayload): ByteArray {
        val out = ByteArrayOutputStream()
        writeMapHeader(out, 2)
        writeString(out, "type"); writeString(out, action.type)
        writeString(out, "cancels")
        writeArrayHeader(out, action.cancels.size)
        for (c in action.cancels) {
            writeMapHeader(out, 2)
            writeString(out, "a"); writeInt(out, c.assetIndex.toLong())
            writeString(out, "o"); writeInt(out, c.oid)
        }
        return out.toByteArray()
    }

    private fun writeMapHeader(out: ByteArrayOutputStream, size: Int) {
        when {
            size < 16 -> out.write(0x80 or size)
            size <= 0xFFFF -> {
                out.write(0xDE); out.write((size shr 8) and 0xFF); out.write(size and 0xFF)
            }
            else -> throw IllegalArgumentException("Map muito grande: $size")
        }
    }

    private fun writeArrayHeader(out: ByteArrayOutputStream, size: Int) {
        when {
            size < 16 -> out.write(0x90 or size)
            size <= 0xFFFF -> {
                out.write(0xDC); out.write((size shr 8) and 0xFF); out.write(size and 0xFF)
            }
            else -> throw IllegalArgumentException("Array muito grande: $size")
        }
    }

    private fun writeBool(out: ByteArrayOutputStream, value: Boolean) {
        out.write(if (value) 0xC3 else 0xC2)
    }

    private fun writeString(out: ByteArrayOutputStream, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        when {
            bytes.size < 32 -> out.write(0xA0 or bytes.size)
            bytes.size <= 0xFF -> {
                out.write(0xD9); out.write(bytes.size)
            }
            bytes.size <= 0xFFFF -> {
                out.write(0xDA); out.write((bytes.size shr 8) and 0xFF); out.write(bytes.size and 0xFF)
            }
            else -> throw IllegalArgumentException("String muito longa: ${bytes.size}")
        }
        out.write(bytes)
    }

    private fun writeInt(out: ByteArrayOutputStream, value: Long) {
        require(value >= 0) { "Apenas inteiros não negativos são suportados no payload L1" }
        when {
            value <= 0x7F -> out.write(value.toInt())
            value <= 0xFF -> { out.write(0xCC); out.write(value.toInt()) }
            value <= 0xFFFF -> {
                out.write(0xCD)
                out.write(((value shr 8) and 0xFF).toInt())
                out.write((value and 0xFF).toInt())
            }
            value <= 0xFFFFFFFFL -> {
                out.write(0xCE)
                val buf = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(value.toInt()).array()
                out.write(buf)
            }
            else -> {
                out.write(0xCF)
                val buf = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putLong(value).array()
                out.write(buf)
            }
        }
    }

    internal fun keccak256(input: ByteArray): ByteArray {
        val digest = KeccakDigest(256)
        digest.update(input, 0, input.size)
        val out = ByteArray(32)
        digest.doFinal(out, 0)
        return out
    }

    private fun parsePrivateKey(hex: String): BigInteger {
        val clean = hex.trim().removePrefix("0x").removePrefix("0X")
        require(clean.length == 64) { "Chave privada deve ter 64 caracteres hexadecimais" }
        val d = BigInteger(clean, 16)
        require(d > BigInteger.ZERO && d < CURVE_PARAMS.n) { "Chave privada fora do intervalo secp256k1" }
        return d
    }

    private fun toBytes32(value: BigInteger): ByteArray {
        val raw = value.toByteArray()
        val out = ByteArray(32)
        if (raw.size <= 32) {
            System.arraycopy(raw, 0, out, 32 - raw.size, raw.size)
        } else {
            System.arraycopy(raw, raw.size - 32, out, 0, 32)
        }
        return out
    }

    private fun concat(vararg arrays: ByteArray): ByteArray {
        val total = arrays.sumOf { it.size }
        val out = ByteArray(total)
        var pos = 0
        for (a in arrays) {
            System.arraycopy(a, 0, out, pos, a.size)
            pos += a.size
        }
        return out
    }

    private fun bytesToHex(bytes: ByteArray): String {
        val hexChars = CharArray(bytes.size * 2)
        val digits = "0123456789abcdef"
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            hexChars[i * 2] = digits[v ushr 4]
            hexChars[i * 2 + 1] = digits[v and 0x0F]
        }
        return String(hexChars)
    }
}
