package com.quantscan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantscan.core.MathUtils

@Composable
fun OperationsScreen(state: MainUiState) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        QuantCard {
            Text("Checklist para Execução Real", fontWeight = FontWeight.SemiBold, color = QuantColors.TextPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            state.liveReadiness.checklist.forEach { (label, ok) ->
                MetricRow(
                    label = label,
                    value = if (ok) "OK" else "PENDENTE",
                    valueColor = if (ok) QuantColors.Positive else QuantColors.Warning
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Nenhuma ordem real é simulada como executada. Sem confirmação da Hyperliquid, nenhuma operação aparece como concluída.",
                fontSize = 11.sp,
                color = QuantColors.TextSecondary
            )
        }

        state.lastBacktest?.let { bt ->
            QuantCard {
                Text("Último Backtest Walk-Forward (${bt.coin})", fontWeight = FontWeight.SemiBold, color = QuantColors.TextPrimary)
                Spacer(modifier = Modifier.height(6.dp))
                MetricRow("Retorno acumulado", "${MathUtils.formatDecimal(bt.cumulativeReturnPct, 2)}%")
                MetricRow("Trades", "${bt.totalTrades}")
                MetricRow("Taxa de acerto", "${MathUtils.formatDecimal(bt.metrics.winRate * 100, 1)}%")
                MetricRow("Sharpe Ratio", MathUtils.formatDecimal(bt.metrics.sharpeRatio, 2))
                MetricRow("Sortino Ratio", MathUtils.formatDecimal(bt.metrics.sortinoRatio, 2))
                MetricRow("Max Drawdown", "${MathUtils.formatDecimal(bt.metrics.maxDrawdown * 100, 2)}%")
                MetricRow("Profit Factor", MathUtils.formatDecimal(bt.metrics.profitFactor, 2))
                MetricRow("CVaR 5%", "${MathUtils.formatDecimal(bt.metrics.cvar95 * 100, 2)}%")
                Text(bt.disclaimer, fontSize = 11.sp, color = QuantColors.TextSecondary)
            }
        }

        QuantCard {
            Text("Ordens Abertas (${state.openOrders.size})", fontWeight = FontWeight.SemiBold, color = QuantColors.TextPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            if (state.openOrders.isEmpty()) {
                Text("Nenhuma ordem aberta na exchange.", color = QuantColors.TextSecondary, fontSize = 13.sp)
            } else {
                state.openOrders.forEach { o ->
                    MetricRow("${o.coin} ${o.side}", "${o.sz} @ $${o.limitPx}")
                }
            }
        }

        QuantCard {
            Text("Histórico Local (${state.recentTrades.size})", fontWeight = FontWeight.SemiBold, color = QuantColors.TextPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            if (state.recentTrades.isEmpty()) {
                Text("Nenhuma operação registrada ainda.", color = QuantColors.TextSecondary, fontSize = 13.sp)
            } else {
                state.recentTrades.take(20).forEach { t ->
                    MetricRow(
                        label = "${t.coin} ${if (t.isLong) "LONG" else "SHORT"} [${t.mode}]",
                        value = "${MathUtils.formatDecimal(t.size, 4)} @ $${MathUtils.formatDecimal(t.entryPrice, 2)}"
                    )
                }
            }
        }
    }
}
