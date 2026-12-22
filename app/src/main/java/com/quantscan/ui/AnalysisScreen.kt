package com.quantscan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantscan.core.MathUtils
import com.quantscan.core.TradingMode
import com.quantscan.quant.TradeAction

@Composable
fun AnalysisScreen(
    state: MainUiState,
    onSelectCoin: (String) -> Unit,
    onSimulateExecution: (String) -> Unit,
    onRunBacktest: (String) -> Unit
) {
    val coin = state.selectedCoin
    val dec = state.decisionsByCoin[coin]
    val risk = state.riskByCoin[coin]
    val candles = state.candlesByCoin[coin].orEmpty()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.config.monitoredAssets) { asset ->
                FilterChip(
                    selected = asset == coin,
                    onClick = { onSelectCoin(asset) },
                    label = { Text(asset) }
                )
            }
        }

        if (dec == null) {
            QuantCard {
                Text(
                    "Sem análise calculada para $coin ainda. Atualize o mercado na tela inicial.",
                    color = QuantColors.TextSecondary
                )
            }
            return@Column
        }

        QuantCard {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("$coin • Score Quantitativo", color = QuantColors.TextSecondary, fontSize = 12.sp)
                    Text(
                        text = MathUtils.formatDecimal(dec.score, 1),
                        color = QuantColors.TextPrimary,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                StatusPill(
                    text = dec.action.label,
                    color = when (dec.action) {
                        TradeAction.BUY -> QuantColors.Positive
                        TradeAction.SELL, TradeAction.CLOSE -> QuantColors.Negative
                        TradeAction.REDUCE -> QuantColors.Warning
                        else -> QuantColors.TextSecondary
                    }
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            MiniLineChart(
                values = candles.takeLast(80).map { it.close },
                lineColor = if (dec.score >= 0) QuantColors.Positive else QuantColors.Negative
            )
            Spacer(modifier = Modifier.height(10.dp))
            MetricRow("Retorno esperado", "${MathUtils.formatDecimal(dec.expectedReturn * 100, 2)}%")
            MetricRow("Confiança estatística", "${MathUtils.formatDecimal(dec.confidence * 100, 1)}%")
            MetricRow("Regime de mercado", dec.regime.currentRegime.label)
            MetricRow("Volatilidade EWMA (0.94)", "${MathUtils.formatDecimal(dec.volatility.ewmaVolatility * 100, 2)}%")
            MetricRow("Volatilidade GARCH(1,1)", "${MathUtils.formatDecimal(dec.volatility.garchVolatility * 100, 2)}%")
            MetricRow("Spearman IC (OOS)", "${MathUtils.formatDecimal(dec.spearmanIc, 3)} (t=${MathUtils.formatDecimal(dec.tStatistic, 2)})")
            MetricRow("Qualidade dos dados", "${MathUtils.formatDecimal(dec.dataQualityScore * 100, 0)}%")
        }

        QuantCard {
            Text("Monte Carlo (Block Bootstrap) & Risco", fontWeight = FontWeight.SemiBold, color = QuantColors.TextPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            MetricRow("Simulações", "${dec.monteCarlo.simulations} (${dec.monteCarlo.horizonBars} barras)")
            MetricRow("Probabilidade de perda", "${MathUtils.formatDecimal(dec.monteCarlo.lossProbability * 100, 1)}%")
            MetricRow("CVaR 5% (cauda)", "${MathUtils.formatDecimal(dec.monteCarlo.cvar95 * 100, 2)}%", QuantColors.Negative)
            MetricRow("Drawdown extremo (95%)", "${MathUtils.formatDecimal(dec.monteCarlo.worstMaxDrawdown95 * 100, 2)}%")
            MetricRow("Stop sugerido", "$${MathUtils.formatDecimal(dec.suggestedStop, 4)}")
            MetricRow("Alvo sugerido", "$${MathUtils.formatDecimal(dec.suggestedTarget, 4)}")
            Spacer(modifier = Modifier.height(6.dp))
            Text(dec.rationale, fontSize = 12.sp, color = QuantColors.TextSecondary)
        }

        risk?.let { r ->
            QuantCard {
                Text("Avaliação do Risk Engine", fontWeight = FontWeight.SemiBold, color = QuantColors.TextPrimary)
                Spacer(modifier = Modifier.height(6.dp))
                MetricRow(
                    "Status",
                    if (r.approved) "APROVADO" else "BLOQUEADO",
                    if (r.approved) QuantColors.Positive else QuantColors.Negative
                )
                MetricRow("Kelly ajustado", "${MathUtils.formatDecimal(r.kellyAdjusted * 100, 1)}%")
                MetricRow("Notional sugerido", "$${MathUtils.formatDecimal(r.recommendedNotionalUsd, 2)}")
                MetricRow("Custo est. (taxa+slip+fund)", "$${MathUtils.formatDecimal(r.costEstimate.totalCostUsd, 2)}")
                r.blocks.forEach { b ->
                    Text("• $b", fontSize = 12.sp, color = QuantColors.Warning)
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { onRunBacktest(coin) },
                enabled = !state.isRunningBacktest,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = QuantColors.Accent)
            ) {
                Text(if (state.isRunningBacktest) "Testando..." else "Backtest")
            }
            Button(
                onClick = { onSimulateExecution(coin) },
                enabled = state.config.tradingMode == TradingMode.SIMULATION,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = QuantColors.Positive)
            ) {
                Text("Simular Ordem", color = QuantColors.Background)
            }
        }

        Text(
            text = "Aviso: previsões estatísticas e backtests não garantem desempenho futuro.",
            fontSize = 11.sp,
            color = QuantColors.TextSecondary
        )
    }
}
