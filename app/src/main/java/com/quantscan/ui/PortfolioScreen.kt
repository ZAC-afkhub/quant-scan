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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantscan.core.MathUtils

@Composable
fun PortfolioScreen(state: MainUiState) {
    val p = state.portfolio

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        QuantCard {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Carteira", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = QuantColors.TextPrimary)
                StatusPill(
                    text = if (p.isSimulated) "SIMULADO" else "REAL (LEITURA)",
                    color = if (p.isSimulated) QuantColors.Warning else QuantColors.Positive
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            MetricRow("Patrimônio total", "$${MathUtils.formatDecimal(p.totalEquityUsd, 2)}")
            MetricRow("Saldo disponível", "$${MathUtils.formatDecimal(p.availableBalanceUsd, 2)}")
            MetricRow("Margem utilizada", "$${MathUtils.formatDecimal(p.marginUsedUsd, 2)}")
            MetricRow(
                "Lucro realizado",
                "$${MathUtils.formatDecimal(p.realizedPnlUsd, 2)}",
                if (p.realizedPnlUsd >= 0) QuantColors.Positive else QuantColors.Negative
            )
            MetricRow(
                "Lucro não realizado",
                "$${MathUtils.formatDecimal(p.unrealizedPnlUsd, 2)}",
                if (p.unrealizedPnlUsd >= 0) QuantColors.Positive else QuantColors.Negative
            )
            Spacer(modifier = Modifier.height(10.dp))
            MiniLineChart(values = state.equityCurve, lineColor = QuantColors.Accent, height = 100.dp)
        }

        QuantCard {
            Text("Reinvestimento de Lucros", fontWeight = FontWeight.SemiBold, color = QuantColors.TextPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            MetricRow("Percentual configurado", "${MathUtils.formatDecimal(state.config.reinvestmentPercent, 0)}%")
            MetricRow("Destinado a reinvestir", "$${MathUtils.formatDecimal(state.reinvestmentCalc.allocatedToReinvestUsd, 2)}")
            MetricRow("Reserva retida", "$${MathUtils.formatDecimal(state.reinvestmentCalc.retainedReserveUsd, 2)}")
            Text(
                text = "Calculado apenas após contabilização e reconciliação de lucro realizado. Lucro não realizado é ignorado.",
                fontSize = 11.sp,
                color = QuantColors.TextSecondary
            )
        }

        QuantCard {
            Text("Posições Abertas (${p.positions.size})", fontWeight = FontWeight.SemiBold, color = QuantColors.TextPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            if (p.positions.isEmpty()) {
                Text("Nenhuma posição aberta.", color = QuantColors.TextSecondary, fontSize = 13.sp)
            } else {
                p.positions.forEach { pos ->
                    MetricRow(
                        label = "${pos.coin} (${if (pos.isLong) "LONG" else "SHORT"} ${pos.leverage}x)",
                        value = "$${MathUtils.formatDecimal(pos.notionalUsd, 2)} | PnL $${MathUtils.formatDecimal(pos.unrealizedPnlUsd, 2)}",
                        valueColor = if (pos.unrealizedPnlUsd >= 0) QuantColors.Positive else QuantColors.Negative
                    )
                }
            }
        }
    }
}
