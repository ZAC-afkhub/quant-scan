package com.quantscan.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

enum class AppTab(val label: String) {
    HOME("Início"),
    MARKET("Mercado"),
    ANALYSIS("Análise"),
    PORTFOLIO("Carteira"),
    OPERATIONS("Operações"),
    SETTINGS("Ajustes")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuantScanApp(viewModel: MainViewModel) {
    val state by viewModel.uiState.collectAsState()
    var currentTab by remember { mutableStateOf(AppTab.HOME) }
    var showKillDialog by remember { mutableStateOf(false) }
    var showManualGuide by remember { mutableStateOf(false) }

    if (state.showOnboarding || showManualGuide) {
        OnboardingDialog(
            onDismiss = {
                showManualGuide = false
                viewModel.completeOnboarding()
            }
        )
    }

    if (showKillDialog) {
        AlertDialog(
            onDismissRequest = { showKillDialog = false },
            containerColor = QuantColors.Surface,
            title = { Text("Acionar KILL SWITCH?", color = QuantColors.Negative, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Isso pausará o bot automático e bloqueará imediatamente novas ordens até redefinição manual nas configurações.",
                    color = QuantColors.TextPrimary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.triggerKillSwitch()
                        showKillDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = QuantColors.Negative)
                ) {
                    Text("Bloquear agora")
                }
            },
            dismissButton = {
                TextButton(onClick = { showKillDialog = false }) { Text("Cancelar") }
            }
        )
    }

    Scaffold(
        containerColor = QuantColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = QuantColors.Background),
                title = {
                    Text(
                        "Quant Scan",
                        color = QuantColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                },
                actions = {
                    TextButton(onClick = { showKillDialog = true }) {
                        Text(
                            text = if (state.killSwitchActive) "TRAVADO" else "KILL",
                            color = QuantColors.Negative,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                    IconButton(onClick = { currentTab = AppTab.SETTINGS }) {
                        Icon(Icons.Default.Settings, contentDescription = "Configurações", tint = QuantColors.TextPrimary)
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = QuantColors.Surface) {
                val tabs = listOf(
                    Triple(AppTab.HOME, Icons.Default.Home, "Início"),
                    Triple(AppTab.MARKET, Icons.Default.ShowChart, "Mercado"),
                    Triple(AppTab.ANALYSIS, Icons.Default.Analytics, "Análise"),
                    Triple(AppTab.PORTFOLIO, Icons.Default.AccountBalanceWallet, "Carteira"),
                    Triple(AppTab.OPERATIONS, Icons.Default.SwapHoriz, "Operações")
                )
                tabs.forEach { (tab, icon, label) ->
                    NavigationBarItem(
                        selected = currentTab == tab,
                        onClick = { currentTab = tab },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label, fontSize = 10.sp) }
                    )
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            when (currentTab) {
                AppTab.HOME -> HomeScreen(
                    state = state,
                    onToggleAutoTrading = { viewModel.toggleAutoTrading() },
                    onRefresh = { viewModel.refreshMarketAndAnalyze() },
                    onOpenSettings = { currentTab = AppTab.SETTINGS },
                    onOpenTutorial = { showManualGuide = true },
                    onSelectCoinForAnalysis = { coin ->
                        viewModel.selectCoin(coin)
                        currentTab = AppTab.ANALYSIS
                    }
                )
                AppTab.MARKET -> MarketScreen(
                    state = state,
                    onSelectCoin = { coin ->
                        viewModel.selectCoin(coin)
                        currentTab = AppTab.ANALYSIS
                    }
                )
                AppTab.ANALYSIS -> AnalysisScreen(
                    state = state,
                    onSelectCoin = { viewModel.selectCoin(it) },
                    onSimulateExecution = { viewModel.simulateSignalExecution(it) },
                    onRunBacktest = { viewModel.runBacktest(it) }
                )
                AppTab.PORTFOLIO -> PortfolioScreen(state = state)
                AppTab.OPERATIONS -> OperationsScreen(state = state)
                AppTab.SETTINGS -> SettingsScreen(
                    state = state,
                    onUpdateConfig = { viewModel.updateConfig(it) },
                    onSwitchNetwork = { viewModel.switchNetwork(it) },
                    onSaveAgentKey = { viewModel.saveAgentPrivateKey(it) },
                    onClearAgentKey = { viewModel.clearAgentPrivateKey() },
                    onClearOldData = { viewModel.clearOldData() },
                    onResetKillSwitch = { viewModel.resetKillSwitch() }
                )
            }
        }
    }
}
