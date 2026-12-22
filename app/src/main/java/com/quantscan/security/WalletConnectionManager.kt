package com.quantscan.security

/**
 * Validação de conexão de carteira somente leitura (endereço público Ethereum/Arbitrum/Hyperliquid)
 * e regras de segurança para uso de carteira agente separada.
 *
 * - Nunca solicita nem armazena seed phrase.
 * - Saques autônomos NÃO são suportados pelo Quant Scan.
 */
object WalletConnectionManager {

    private val EVM_ADDRESS_REGEX = Regex("^0x[a-fA-F0-9]{40}$")

    fun isValidPublicAddress(address: String): Boolean {
        return EVM_ADDRESS_REGEX.matches(address.trim())
    }

    fun shortAddress(address: String): String {
        val trimmed = address.trim()
        return if (trimmed.length >= 12) {
            "${trimmed.take(6)}...${trimmed.takeLast(4)}"
        } else {
            trimmed
        }
    }

    fun sanitizeInput(address: String): String = address.trim()

    fun securityNoticePtBr(): String =
        "Use apenas seu endereço público para leitura (observação) ou uma carteira agente " +
            "separada com fundos limitados. Nunca informe sua seed phrase. Saques autônomos " +
            "são permanentemente bloqueados neste aplicativo."
}
