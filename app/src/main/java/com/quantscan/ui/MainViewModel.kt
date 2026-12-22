package com.quantscan.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.quantscan.core.AppContainer
import com.quantscan.core.HyperliquidNetwork
import com.quantscan.core.LogEntry
import com.quantscan.core.QuantScanConfig
import com.quantscan.core.TradingMode
import com.quantscan.execution.LiveExecutionGate
import com.quantscan.execution.LiveReadinessReport
import com.quantscan.market.AssetMarketSnapshot
import com.quantscan.market.Candle
import com.quantscan.market.ConnectionState
import com.quantscan.market.OpenOrderDto
import com.quantscan.portfolio.PortfolioSnapshot
import com.quantscan.portfolio.Position
import com.quantscan.portfolio.ReinvestmentCalculation
import com.quantscan.portfolio.ReinvestmentCalculator
import com.quantscan.portfolio.ReinvestmentConfig
import com.quantscan.quant.QuantDecision
import com.quantscan.quant.TradeAction
import com.quantscan.risk.RiskDecision
import com.quantscan.risk.RiskLimits
import com.quantscan.security.WalletConnectionManager
import com.quantscan.simulation.BacktestConfig
import com.quantscan.simulation.BacktestResult
import com.quantscan.storage.DecisionEntity
import com.quantscan.storage.EquityPointEntity
import com.quantscan.storage.TradeEntity
import com.quantscan.storage.toEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MainUiState(
    val config: QuantScanConfig = QuantScanConfig(),
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val isRefreshing: Boolean = false,
    val engineStatus: String = "Pronto",
    val statusMessage: String? = null,
    val selectedCoin: String = "BTC",
    val snapshots: Map<String, AssetMarketSnapshot> = emptyMap(),
    val candlesByCoin: Map<String, List<Candle>> = emptyMap(),
    val decisionsByCoin: Map<String, QuantDecision> = emptyMap(),
    val riskByCoin: Map<String, RiskDecision> = emptyMap(),
    val portfolio: PortfolioSnapshot = PortfolioSnapshot(
        totalEquityUsd = 1000.0,
        availableBalanceUsd = 1000.0,
        marginUsedUsd = 0.0,
        realizedPnlUsd = 0.0,
        unrealizedPnlUsd = 0.0,
        dailyPnlUsd = 0.0,
        currentDrawdownPct = 0.0,
        positions = emptyList(),
        isSimulated = true,
        lastSyncedMs = 0L
    ),
    val openOrders: List<OpenOrderDto> = emptyList(),
    val recentTrades: List<TradeEntity> = emptyList(),
    val equityCurve: List<Double> = listOf(1000.0),
    val reinvestmentCalc: ReinvestmentCalculation = ReinvestmentCalculator.calculate(
        0.0,
        0.0,
        ReinvestmentConfig(),
        true
    ),
    val lastBacktest: BacktestResult? = null,
    val isRunningBacktest: Boolean = false,
    val killSwitchActive: Boolean = false,
    val liveReadiness: LiveReadinessReport = LiveExecutionGate.evaluateReadiness(QuantScanConfig()),
    val logs: List<LogEntry> = emptyList(),
    val showOnboarding: Boolean = false
)

class MainViewModel(private val container: AppContainer) : ViewModel() {

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            container.preferencesStore.config.collect { cfg ->
                val readiness = LiveExecutionGate.evaluateReadiness(cfg)
                _uiState.update {
                    it.copy(
                        config = cfg,
                        liveReadiness = readiness,
                        showOnboarding = !cfg.onboardingCompleted,
                        portfolio = if (it.portfolio.isSimulated && it.portfolio.lastSyncedMs == 0L) {
                            it.portfolio.copy(
                                totalEquityUsd = cfg.referenceCapitalUsd,
                                availableBalanceUsd = cfg.referenceCapitalUsd
                            )
                        } else it.portfolio
                    )
                }
            }
        }
        viewModelScope.launch {
            container.webSocketClient.connectionState.collect { state ->
                _uiState.update { it.copy(connectionState = state) }
            }
        }
        viewModelScope.launch {
            container.riskEngine.killSwitchActive.collect { active ->
                _uiState.update { it.copy(killSwitchActive = active) }
            }
        }
        viewModelScope.launch {
            container.logger.logs.collect { logs ->
                _uiState.update { it.copy(logs = logs) }
            }
        }
        viewModelScope.launch {
            container.webSocketClient.midsUpdates.collect { mids ->
                _uiState.update { current ->
                    val updated = current.snapshots.toMutableMap()
                    mids.forEach { (coin, px) ->
                        val existing = updated[coin] ?: return@forEach
                        updated[coin] = existing.copy(
                            midPrice = px,
                            markPrice = px,
                            lastUpdatedMs = System.currentTimeMillis()
                        )
                    }
                    current.copy(snapshots = updated)
                }
            }
        }
        viewModelScope.launch {
            container.webSocketClient.candleUpdates.collect { candle ->
                _uiState.update { current ->
                    val list = (current.candlesByCoin[candle.coin].orEmpty()
                        .filterNot { it.openTimeMs == candle.openTimeMs } + candle)
                        .sortedBy { it.openTimeMs }
                        .takeLast(current.config.maxCandlesStoredPerAsset)
                    current.copy(candlesByCoin = current.candlesByCoin + (candle.coin to list))
                }
            }
        }
        viewModelScope.launch {
            container.database.tradeDao().observeRecent().collect { trades ->
                _uiState.update { it.copy(recentTrades = trades) }
            }
        }
        viewModelScope.launch {
            container.database.equityDao().observeCurve(true).collect { points ->
                if (points.isNotEmpty()) {
                    _uiState.update { it.copy(equityCurve = points.map { p -> p.equityUsd }) }
                }
            }
        }

        connectAndRefresh()
    }

    fun connectAndRefresh() {
        val cfg = container.preferencesStore.config.value
        container.webSocketClient.connect(cfg.network, cfg.monitoredAssets.toSet(), cfg.candleInterval)
        refreshMarketAndAnalyze()
    }

    fun refreshMarketAndAnalyze() {
        if (_uiState.value.isRefreshing) return
        viewModelScope.launch(Dispatchers.IO) {
            val cfg = container.preferencesStore.config.value
            _uiState.update { it.copy(isRefreshing = true, engineStatus = "Sincronizando Hyperliquid...", statusMessage = null) }

            val metaRes = container.apiClient.fetchMetaAndMarketSnapshots(cfg.network)
            val snapshots = metaRes.getOrNull()?.second ?: _uiState.value.snapshots

            val endMs = System.currentTimeMillis()
            val intervalMs = container.apiClient.intervalToMillis(cfg.candleInterval)
            val startMs = endMs - (intervalMs * 220L)

            val newCandles = _uiState.value.candlesByCoin.toMutableMap()
            val newDecisions = _uiState.value.decisionsByCoin.toMutableMap()
            val newRisks = _uiState.value.riskByCoin.toMutableMap()

            val limits = RiskLimits(
                maxAssetExposurePct = cfg.maxAssetExposurePct,
                maxTotalExposurePct = cfg.maxTotalExposurePct,
                maxDailyLossPct = cfg.maxDailyLossPct,
                maxDrawdownPct = cfg.maxDrawdownPct,
                maxLeverage = cfg.maxLeverage,
                kellyFraction = cfg.kellyFraction,
                takerFeeBps = cfg.takerFeeBps,
                slippageBps = cfg.estimatedSlippageBps
            )

            for (coin in cfg.monitoredAssets) {
                val remoteCandles = container.apiClient.fetchCandleSnapshot(
                    network = cfg.network,
                    coin = coin,
                    interval = cfg.candleInterval,
                    startTimeMs = startMs,
                    endTimeMs = endMs
                ).getOrNull()

                val series = if (!remoteCandles.isNullOrEmpty()) {
                    container.database.candleDao().upsertAll(remoteCandles.map { it.toEntity() })
                    remoteCandles
                } else {
                    container.database.candleDao().getCandles(coin, cfg.candleInterval).map { it.toDomain() }
                }

                if (series.isNotEmpty()) {
                    newCandles[coin] = series
                    val snap = snapshots[coin]
                    val currentPos = _uiState.value.portfolio.positions.find { it.coin == coin }?.size ?: 0.0
                    val decision = container.quantEngine.analyze(coin, series, snap, cfg, currentPos)
                    newDecisions[coin] = decision

                    val risk = container.riskEngine.evaluate(
                        decision = decision,
                        equityUsd = _uiState.value.portfolio.totalEquityUsd,
                        currentAssetExposureUsd = currentPos * decision.referencePrice,
                        currentTotalExposureUsd = _uiState.value.portfolio.positions.sumOf { it.notionalUsd },
                        dailyPnlUsd = _uiState.value.portfolio.dailyPnlUsd,
                        currentDrawdownPct = _uiState.value.portfolio.currentDrawdownPct,
                        fundingRate = snap?.fundingRate ?: 0.0,
                        dayNtlVolumeUsd = snap?.dayNtlVolume ?: 0.0,
                        limits = limits
                    )
                    newRisks[coin] = risk

                    container.database.decisionDao().insert(
                        DecisionEntity(
                            coin = decision.coin,
                            action = decision.action.name,
                            score = decision.score,
                            expectedReturn = decision.expectedReturn,
                            confidence = decision.confidence,
                            volatility = decision.estimatedVolatility,
                            cvar95 = decision.calculatedRiskCvar95,
                            referencePrice = decision.referencePrice,
                            suggestedStop = decision.suggestedStop,
                            suggestedTarget = decision.suggestedTarget,
                            regime = decision.regime.currentRegime.label,
                            rationale = decision.rationale,
                            modelVersion = decision.modelVersion,
                            timestampMs = decision.timestampMs
                        )
                    )
                }
            }

            // Sincroniza carteira real (somente leitura) se houver endereço público válido
            if (WalletConnectionManager.isValidPublicAddress(cfg.walletAddress)) {
                syncRealReadOnlyPortfolio(cfg)
            }

            val msg = if (metaRes.isFailure) {
                "Sem conexão com a Hyperliquid — exibindo cache local."
            } else {
                "Análise atualizada (${cfg.monitoredAssets.size} ativos)."
            }

            _uiState.update {
                it.copy(
                    isRefreshing = false,
                    engineStatus = if (metaRes.isFailure) "Offline (cache)" else "Ativo",
                    statusMessage = msg,
                    snapshots = snapshots,
                    candlesByCoin = newCandles,
                    decisionsByCoin = newDecisions,
                    riskByCoin = newRisks
                )
            }
        }
    }

    private suspend fun syncRealReadOnlyPortfolio(cfg: QuantScanConfig) {
        val stateRes = container.apiClient.fetchClearinghouseState(cfg.network, cfg.walletAddress)
        val ordersRes = container.apiClient.fetchOpenOrders(cfg.network, cfg.walletAddress)
        stateRes.getOrNull()?.let { ch ->
            val equity = ch.marginSummary.accountValue.toDoubleOrNull() ?: 0.0
            val marginUsed = ch.marginSummary.totalMarginUsed.toDoubleOrNull() ?: 0.0
            val withdrawable = ch.withdrawable.toDoubleOrNull() ?: (equity - marginUsed).coerceAtLeast(0.0)
            val positions = ch.assetPositions.mapNotNull { w ->
                val p = w.position
                val sz = p.szi.toDoubleOrNull() ?: 0.0
                if (sz == 0.0) return@mapNotNull null
                val entry = p.entryPx?.toDoubleOrNull() ?: 0.0
                val upnl = p.unrealizedPnl.toDoubleOrNull() ?: 0.0
                val mark = _uiState.value.snapshots[p.coin]?.markPrice ?: entry
                Position(
                    coin = p.coin,
                    size = sz,
                    entryPrice = entry,
                    markPrice = mark,
                    unrealizedPnlUsd = upnl,
                    marginUsedUsd = p.marginUsed.toDoubleOrNull() ?: 0.0,
                    leverage = p.leverage.value.toDouble(),
                    liquidationPrice = p.liquidationPx?.toDoubleOrNull(),
                    isSimulated = false
                )
            }
            val unrealized = positions.sumOf { it.unrealizedPnlUsd }
            val calc = ReinvestmentCalculator.calculate(
                realizedProfitUsd = 0.0,
                unrealizedProfitUsd = unrealized,
                config = ReinvestmentConfig(true, cfg.reinvestmentPercent),
                isReconciled = true
            )
            _uiState.update {
                it.copy(
                    portfolio = PortfolioSnapshot(
                        totalEquityUsd = equity,
                        availableBalanceUsd = withdrawable,
                        marginUsedUsd = marginUsed,
                        realizedPnlUsd = it.portfolio.realizedPnlUsd,
                        unrealizedPnlUsd = unrealized,
                        dailyPnlUsd = unrealized,
                        currentDrawdownPct = 0.0,
                        positions = positions,
                        isSimulated = false,
                        lastSyncedMs = System.currentTimeMillis()
                    ),
                    openOrders = ordersRes.getOrDefault(emptyList()),
                    reinvestmentCalc = calc
                )
            }
        }
    }

    fun selectCoin(coin: String) {
        _uiState.update { it.copy(selectedCoin = coin) }
    }

    fun simulateSignalExecution(coin: String) {
        val state = _uiState.value
        if (state.config.tradingMode != TradingMode.SIMULATION) {
            _uiState.update { it.copy(statusMessage = "Ative o modo Simulação nas Configurações para simular ordens.") }
            return
        }
        val decision = state.decisionsByCoin[coin] ?: return
        val risk = state.riskByCoin[coin] ?: return
        if (!risk.approved || (decision.action != TradeAction.BUY && decision.action != TradeAction.SELL)) {
            _uiState.update {
                it.copy(statusMessage = "Ordem bloqueada pelo Risk Engine: ${risk.blocks.firstOrNull() ?: "sinal não operável"}")
            }
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            val isLong = decision.action == TradeAction.BUY
            val pos = Position(
                coin = coin,
                size = if (isLong) risk.recommendedSize else -risk.recommendedSize,
                entryPrice = decision.referencePrice,
                markPrice = decision.referencePrice,
                unrealizedPnlUsd = 0.0,
                marginUsedUsd = risk.recommendedNotionalUsd / state.config.maxLeverage.coerceAtLeast(1.0),
                leverage = state.config.maxLeverage,
                stopLossPrice = risk.stopLossPrice,
                takeProfitPrice = risk.takeProfitPrice,
                isSimulated = true
            )
            container.database.tradeDao().insert(
                TradeEntity(
                    coin = coin,
                    isLong = isLong,
                    entryPrice = decision.referencePrice,
                    exitPrice = null,
                    size = risk.recommendedSize,
                    pnlUsd = 0.0,
                    feesUsd = risk.costEstimate.feeUsd,
                    mode = TradingMode.SIMULATION.name,
                    status = "SIMULATED_OPEN",
                    openTimeMs = System.currentTimeMillis(),
                    closeTimeMs = null
                )
            )
            val newPositions = state.portfolio.positions.filterNot { it.coin == coin } + pos
            val marginUsed = newPositions.sumOf { it.marginUsedUsd }
            val equity = (state.portfolio.totalEquityUsd - risk.costEstimate.feeUsd).coerceAtLeast(0.0)
            container.database.equityDao().insert(
                EquityPointEntity(
                    timestampMs = System.currentTimeMillis(),
                    equityUsd = equity,
                    isSimulated = true
                )
            )
            _uiState.update {
                it.copy(
                    portfolio = it.portfolio.copy(
                        totalEquityUsd = equity,
                        availableBalanceUsd = (equity - marginUsed).coerceAtLeast(0.0),
                        marginUsedUsd = marginUsed,
                        positions = newPositions,
                        isSimulated = true,
                        lastSyncedMs = System.currentTimeMillis()
                    ),
                    statusMessage = "Ordem SIMULADA aberta em $coin (${if (isLong) "COMPRA" else "VENDA"})."
                )
            }
        }
    }

    fun runBacktest(coin: String) {
        val candles = _uiState.value.candlesByCoin[coin].orEmpty()
        val cfg = _uiState.value.config
        if (candles.size < 95) {
            _uiState.update { it.copy(statusMessage = "Candles insuficientes para backtest de $coin (mínimo 95).") }
            return
        }
        viewModelScope.launch(Dispatchers.Default) {
            _uiState.update { it.copy(isRunningBacktest = true) }
            val result = container.backtestEngine.runWalkForward(
                candles = candles,
                config = BacktestConfig(
                    coin = coin,
                    initialCapitalUsd = cfg.referenceCapitalUsd,
                    takerFeeBps = cfg.takerFeeBps,
                    slippageBps = cfg.estimatedSlippageBps,
                    leverage = cfg.maxLeverage,
                    stopLossPct = cfg.defaultStopLossPct,
                    takeProfitPct = cfg.defaultTakeProfitPct
                )
            )
            _uiState.update {
                it.copy(
                    isRunningBacktest = false,
                    lastBacktest = result,
                    statusMessage = "Backtest walk-forward concluído para $coin."
                )
            }
        }
    }

    fun triggerKillSwitch() {
        container.riskEngine.activateKillSwitch("Kill Switch acionado pelo usuário")
        container.logger.warn("RiskEngine", "KILL SWITCH ativado — novas ordens bloqueadas")
        _uiState.update { it.copy(statusMessage = "KILL SWITCH ATIVO: novas ordens bloqueadas.") }
    }

    fun resetKillSwitch() {
        container.riskEngine.resetKillSwitch()
        container.logger.info("RiskEngine", "Kill Switch redefinido manualmente")
        _uiState.update { it.copy(statusMessage = "Kill Switch desativado. Limites de risco permanecem ativos.") }
    }

    fun updateConfig(transform: (QuantScanConfig) -> QuantScanConfig) {
        container.preferencesStore.update(transform)
    }

    fun completeOnboarding() {
        container.preferencesStore.update { it.copy(onboardingCompleted = true) }
    }

    fun switchNetwork(network: HyperliquidNetwork) {
        container.preferencesStore.update { it.copy(network = network) }
        connectAndRefresh()
    }

    fun clearOldData() {
        viewModelScope.launch(Dispatchers.IO) {
            container.database.enforceRetention(_uiState.value.config.dataRetentionDays)
            _uiState.update { it.copy(statusMessage = "Política de retenção aplicada ao banco local.") }
        }
    }

    override fun onCleared() {
        container.webSocketClient.disconnect()
        super.onCleared()
    }
}

class MainViewModelFactory(private val container: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return MainViewModel(container) as T
    }
}
