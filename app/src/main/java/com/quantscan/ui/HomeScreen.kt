package com.quantscan.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantscan.core.MathUtils
import com.quantscan.market.ConnectionState
import com.quantscan.quant.TradeAction

@Composable
fun HomeScreen(
    state: MainUiState,
    onToggleAutoTrading: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenTutorial: () -> Unit,
    onSelectCoinForAnalysis: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        QuantCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = if (state.portfolio.isSimulated) "Patrimônio (Simulado)" else "Patrimônio (Real)",
                        color = QuantColors.TextSecondary,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "$${MathUtils.formatDecimal(state.portfolio.totalEquityUsd, 2)}",
                        color = QuantColors.TextPrimary,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                StatusPill(
                    text = state.config.tradingMode.shortLabel,
                    color = when (state.config.tradingMode) {
                        com.quantscan.core.TradingMode.OBSERVATION -> QuantColors.Accent
                        com.quantscan.core.TradingMode.SIMULATION -> QuantColors.Warning
                        com.quantscan.core.TradingMode.LIVE -> QuantColors.Negative
                    }
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            MetricRow(
                label = "Resultado do dia",
                value = "$${MathUtils.formatDecimal(state.portfolio.dailyPnlUsd, 2)}",
                valueColor = if (state.portfolio.dailyPnlUsd >= 0) QuantColors.Positive else QuantColors.Negative
            )
            MetricRow(
                label = "Conexão Hyperliquid (${state.config.network.label})",
                value = state.connectionState.label,
                valueColor = if (state.connectionState == ConnectionState.CONNECTED) QuantColors.Positive else QuantColors.Warning
            )
            MetricRow(label = "Motor quantitativo", value = state.engineStatus)
            MetricRow(
                label = "API Wallet",
                value = if (state.hasAgentKey) "Conectada (cifrada)" else "Não configurada",
                valueColor = if (state.hasAgentKey) QuantColors.Positive else QuantColors.TextSecondary
            )
            MetricRow(
                label = "Gerenciamento de risco",
                value = if (state.killSwitchActive) "KILL SWITCH ATIVO" else "Ativo (Kelly ${MathUtils.formatDecimal(state.config.kellyFraction * 100, 0)}%)",
                valueColor = if (state.killSwitchActive) QuantColors.Negative else QuantColors.Positive
            )
        }

        // Botão principal de operação automática (Iniciar / Pausar Bot)
        Button(
            onClick = onToggleAutoTrading,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (state.isAutoTrading) QuantColors.Negative else QuantColors.Positive
            )
        ) {
            Text(
                text = if (state.isAutoTrading) "PAUSAR BOT AUTOMÁTICO" else "INICIAR BOT AUTOMÁTICO",
                color = if (state.isAutoTrading) QuantColors.TextPrimary else QuantColors.Background,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onRefresh,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = QuantColors.Accent),
                enabled = !state.isRefreshing
            ) {
                Text(if (state.isRefreshing) "Atualizando..." else "Atualizar")
            }
            OutlinedButton(onClick = onOpenSettings, modifier = Modifier.weight(1f)) {
                Text("Configurar")
            }
            OutlinedButton(onClick = onOpenTutorial) {
                Text("Guia")
            }
        }

        state.statusMessage?.let { msg ->
            Text(text = msg, color = QuantColors.TextSecondary, fontSize = 12.sp)
        }

        QuantCard {
            Text(
                text = "Últimos Sinais (${state.config.candleInterval})",
                color = QuantColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            if (state.decisionsByCoin.isEmpty()) {
                Text(
                    text = "Aguardando coleta de candles da Hyperliquid para gerar sinais quantitativos.",
                    color = QuantColors.TextSecondary,
                    fontSize = 13.sp
                )
            } else {
                state.config.monitoredAssets.forEach { coin ->
                    val dec = state.decisionsByCoin[coin] ?: return@forEach
                    val color = when (dec.action) {
                        TradeAction.BUY -> QuantColors.Positive
                        TradeAction.SELL, TradeAction.CLOSE -> QuantColors.Negative
                        TradeAction.REDUCE -> QuantColors.Warning
                        else -> QuantColors.TextSecondary
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectCoinForAnalysis(coin) }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(coin, color = QuantColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${dec.regime.currentRegime.label} • Conf. ${MathUtils.formatDecimal(dec.confidence * 100, 0)}%",
                                color = QuantColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            StatusPill(dec.action.label, color)
                            Text(
                                "Ret. esp. ${MathUtils.formatDecimal(dec.expectedReturn * 100, 2)}%",
                                color = QuantColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }
    }
}
