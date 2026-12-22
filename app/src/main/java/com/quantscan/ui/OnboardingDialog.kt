package com.quantscan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun OnboardingDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = QuantColors.Surface,
        title = {
            Text("Bem-vindo ao Quant Scan", color = QuantColors.TextPrimary, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "1. O que é: plataforma local de análise quantitativa integrada à Hyperliquid, sem servidores próprios nem IA em nuvem.",
                    fontSize = 12.sp,
                    color = QuantColors.TextPrimary
                )
                Text(
                    "2. Motor Quantitativo: utiliza retornos logarítmicos, EWMA (0,94), GARCH(1,1), Regressão Ridge, regimes de mercado e Monte Carlo.",
                    fontSize = 12.sp,
                    color = QuantColors.TextPrimary
                )
                Text(
                    "3. Carteira: informe apenas o endereço público (0x...) para leitura. Nunca insira sua seed phrase.",
                    fontSize = 12.sp,
                    color = QuantColors.TextPrimary
                )
                Text(
                    "4. Modos: comece em Observação ou Simulação. A Execução Real exige checklist completo de segurança e validação na Testnet.",
                    fontSize = 12.sp,
                    color = QuantColors.TextPrimary
                )
                Text(
                    "5. Risco & Reinvestimento: Kelly fracionado, CVaR 5%, limites de exposição e reinvestimento apenas sobre lucro realizado.",
                    fontSize = 12.sp,
                    color = QuantColors.TextPrimary
                )
                Text(
                    "6. Emergência: use o botão KILL SWITCH no topo para bloquear imediatamente novas ordens.",
                    fontSize = 12.sp,
                    color = QuantColors.Warning
                )
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Entendi, começar")
            }
        }
    )
}
