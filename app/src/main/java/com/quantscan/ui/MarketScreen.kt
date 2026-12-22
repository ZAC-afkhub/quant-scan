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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantscan.core.MathUtils
import com.quantscan.quant.TradeAction

@Composable
fun MarketScreen(
    state: MainUiState,
    onSelectCoin: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = "Mercado Hyperliquid (${state.config.network.label})",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = QuantColors.TextPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Toque em um ativo para abrir a análise quantitativa detalhada.",
                fontSize = 12.sp,
                color = QuantColors.TextSecondary
            )
        }

        items(state.config.monitoredAssets) { coin ->
            val snap = state.snapshots[coin]
            val dec = state.decisionsByCoin[coin]
            QuantCard(
                modifier = Modifier.clickable { onSelectCoin(coin) }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(coin, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = QuantColors.TextPrimary)
                        Text(
                            text = "Funding: ${MathUtils.formatDecimal((snap?.fundingRate ?: 0.0) * 100, 4)}%",
                            fontSize = 11.sp,
                            color = QuantColors.TextSecondary
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = if (snap != null && snap.markPrice > 0) "$${MathUtils.formatDecimal(snap.markPrice, 4)}" else "—",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = QuantColors.TextPrimary
                        )
                        val chg = snap?.change24hPct ?: 0.0
                        Text(
                            text = "${if (chg >= 0) "+" else ""}${MathUtils.formatDecimal(chg, 2)}%",
                            fontSize = 12.sp,
                            color = if (chg >= 0) QuantColors.Positive else QuantColors.Negative
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Vol 24h: $${MathUtils.formatDecimal((snap?.dayNtlVolume ?: 0.0) / 1_000_000.0, 1)}M • EWMA: ${MathUtils.formatDecimal((dec?.estimatedVolatility ?: 0.0) * 100, 2)}%",
                        fontSize = 11.sp,
                        color = QuantColors.TextSecondary
                    )
                    val action = dec?.action ?: TradeAction.NO_TRADE
                    val color = when (action) {
                        TradeAction.BUY -> QuantColors.Positive
                        TradeAction.SELL, TradeAction.CLOSE -> QuantColors.Negative
                        TradeAction.REDUCE -> QuantColors.Warning
                        else -> QuantColors.TextSecondary
                    }
                    StatusPill(action.label, color)
                }
            }
        }
    }
}
