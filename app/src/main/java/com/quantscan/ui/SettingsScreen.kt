package com.quantscan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantscan.core.HyperliquidNetwork
import com.quantscan.core.MathUtils
import com.quantscan.core.QuantScanConfig
import com.quantscan.core.TradingMode
import com.quantscan.security.WalletConnectionManager

@Composable
fun SettingsScreen(
    state: MainUiState,
    onUpdateConfig: ((QuantScanConfig) -> QuantScanConfig) -> Unit,
    onSwitchNetwork: (HyperliquidNetwork) -> Unit,
    onSaveAgentKey: (String) -> Unit,
    onClearAgentKey: () -> Unit,
    onClearOldData: () -> Unit,
    onResetKillSwitch: () -> Unit
) {
    val cfg = state.config
    var walletInput by remember(cfg.walletAddress) { mutableStateOf(cfg.walletAddress) }
    var agentKeyInput by remember { mutableStateOf("") }
    var assetsInput by remember(cfg.monitoredAssets) { mutableStateOf(cfg.monitoredAssets.joinToString(", ")) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        QuantCard {
            Text("Modo de Operação", fontWeight = FontWeight.SemiBold, color = QuantColors.TextPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TradingMode.entries.forEach { mode ->
                    FilterChip(
                        selected = cfg.tradingMode == mode,
                        onClick = {
                            if (mode != TradingMode.LIVE || state.liveReadiness.isReadyForLive) {
                                onUpdateConfig { it.copy(tradingMode = mode) }
                            }
                        },
                        label = { Text(mode.displayName) }
                    )
                }
            }
            if (!state.liveReadiness.isReadyForLive) {
                Text(
                    "Para liberar Execução Real, conclua o checklist abaixo (endereço público + API Wallet + confirmações).",
                    fontSize = 11.sp,
                    color = QuantColors.Warning
                )
            }
        }

        QuantCard {
            Text("Rede Hyperliquid & Carteira Principal", fontWeight = FontWeight.SemiBold, color = QuantColors.TextPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HyperliquidNetwork.entries.forEach { net ->
                    FilterChip(
                        selected = cfg.network == net,
                        onClick = { onSwitchNetwork(net) },
                        label = { Text(net.label) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = walletInput,
                onValueChange = { walletInput = it },
                label = { Text("Endereço público da conta (0x...)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = {
                    val sanitized = WalletConnectionManager.sanitizeInput(walletInput)
                    if (sanitized.isEmpty() || WalletConnectionManager.isValidPublicAddress(sanitized)) {
                        onUpdateConfig { it.copy(walletAddress = sanitized) }
                    }
                }
            ) {
                Text("Salvar Endereço")
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text("API Wallet (Agent Key cifrada)", fontWeight = FontWeight.SemiBold, color = QuantColors.TextPrimary)
            Text(
                text = if (state.hasAgentKey) "Ativa: ${WalletConnectionManager.shortAddress(state.agentAddress)}"
                else "Não configurada — crie uma API Wallet em app.hyperliquid.xyz → Settings → API.",
                fontSize = 11.sp,
                color = if (state.hasAgentKey) QuantColors.Positive else QuantColors.TextSecondary
            )
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = agentKeyInput,
                onValueChange = { agentKeyInput = it },
                label = { Text("Chave privada da API Wallet (64 hex)") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        onSaveAgentKey(agentKeyInput)
                        agentKeyInput = ""
                    }
                ) {
                    Text("Salvar API Key")
                }
                if (state.hasAgentKey) {
                    OutlinedButton(onClick = onClearAgentKey) {
                        Text("Remover")
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(WalletConnectionManager.securityNoticePtBr(), fontSize = 11.sp, color = QuantColors.TextSecondary)
        }

        QuantCard {
            Text("Ativos Monitorados & Reinvestimento", fontWeight = FontWeight.SemiBold, color = QuantColors.TextPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = assetsInput,
                onValueChange = { assetsInput = it },
                label = { Text("Ativos separados por vírgula") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = {
                    val list = assetsInput.split(",")
                        .map { it.trim().uppercase() }
                        .filter { it.isNotEmpty() }
                        .distinct()
                    if (list.isNotEmpty()) {
                        onUpdateConfig { it.copy(monitoredAssets = list) }
                    }
                }
            ) {
                Text("Aplicar Ativos")
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                "Reinvestimento do lucro realizado: ${MathUtils.formatDecimal(cfg.reinvestmentPercent, 0)}%",
                fontSize = 13.sp,
                color = QuantColors.TextPrimary
            )
            Slider(
                value = cfg.reinvestmentPercent.toFloat(),
                onValueChange = { v -> onUpdateConfig { it.copy(reinvestmentPercent = v.toDouble()) } },
                valueRange = 0f..100f
            )
            Text(
                "Alavancagem máxima: ${MathUtils.formatDecimal(cfg.maxLeverage, 1)}x",
                fontSize = 13.sp,
                color = QuantColors.TextPrimary
            )
            Slider(
                value = cfg.maxLeverage.toFloat(),
                onValueChange = { v -> onUpdateConfig { it.copy(maxLeverage = v.toDouble()) } },
                valueRange = 1f..5f
            )
            Text(
                "Fração Kelly: ${MathUtils.formatDecimal(cfg.kellyFraction * 100, 0)}%",
                fontSize = 13.sp,
                color = QuantColors.TextPrimary
            )
            Slider(
                value = cfg.kellyFraction.toFloat(),
                onValueChange = { v -> onUpdateConfig { it.copy(kellyFraction = v.toDouble()) } },
                valueRange = 0.05f..0.5f
            )
        }

        QuantCard {
            Text("Confirmações de Segurança", fontWeight = FontWeight.SemiBold, color = QuantColors.TextPrimary)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = cfg.liveRiskConfirmed,
                    onCheckedChange = { checked -> onUpdateConfig { it.copy(liveRiskConfirmed = checked) } }
                )
                Text("Confirmo meus limites de risco e alavancagem", fontSize = 12.sp, color = QuantColors.TextPrimary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = cfg.liveTestnetValidated,
                    onCheckedChange = { checked -> onUpdateConfig { it.copy(liveTestnetValidated = checked) } }
                )
                Text("Validei estratégias previamente na Testnet", fontSize = 12.sp, color = QuantColors.TextPrimary)
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onClearOldData, modifier = Modifier.weight(1f)) {
                    Text("Limpar Histórico")
                }
                if (state.killSwitchActive) {
                    Button(onClick = onResetKillSwitch, modifier = Modifier.weight(1f)) {
                        Text("Reset Kill Switch")
                    }
                }
            }
        }

        QuantCard {
            Text("Logs de Diagnóstico (${state.logs.size})", fontWeight = FontWeight.SemiBold, color = QuantColors.TextPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            state.logs.take(15).forEach { entry ->
                Text(
                    "[${entry.level}] ${entry.tag}: ${entry.message}",
                    fontSize = 11.sp,
                    color = when (entry.level) {
                        com.quantscan.core.LogLevel.ERROR -> QuantColors.Negative
                        com.quantscan.core.LogLevel.WARN -> QuantColors.Warning
                        else -> QuantColors.TextSecondary
                    }
                )
            }
        }
    }
}
