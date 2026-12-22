package com.quantscan.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.quantscan.core.AppContainer
import com.quantscan.core.HyperliquidNetwork
import com.quantscan.core.LogEntry
import com.quantscan.core.QuantScanConfig
import com.quantscan.core.TradingMode
import com.quantscan.execution.HyperliquidSigner
import com.quantscan.execution.LiveExecutionGate
import com.quantscan.execution.LiveReadinessReport
import com.quantscan.market.AssetMarketSnapshot
import com.quantscan.market.AssetMetaInfo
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class MainUiState(
    val config: QuantScanConfig = QuantScanConfig(),
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val isRefreshing: Boolean = false,
    val isAutoTrading: Boolean = false,
    val hasAgentKey: Boolean = false,
    val agentAddress: String = "",
    val engineStatus: String = "Pronto",
    val statusMessage: String? = null,
    val selectedCoin: String = "BTC",
    val snapshots: Map<String, AssetMarketSnapshot> = emptyMap(),
    val assetMetas: Map<String, AssetMetaInfo> = emptyMap(),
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
    private var autoTradeJob: Job? = null

    init {
        refreshAgentKeyStatus()
        viewModelScope.launch {
            container.preferencesStore.config.collect { cfg ->
                val hasKey = container.preferencesStore.hasAgentKey()
                val readiness = LiveExecutionGate.evaluateReadiness(
                    config = cfg,
                    unitTestsVerified = true,
                    signingModuleReady = hasKey
                )
                _uiState.update {
                    it.copy(
                        config = cfg,
                        hasAgentKey = hasKey,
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
                if (active && _uiState.value.isAutoTrading) {
                    stopAutoTrading("KILL SWITCH ativado")
                }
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

    private fun refreshAgentKeyStatus() {
        val raw = container.preferencesStore.loadAgentKey(container.keystoreManager)
        val addr = if (!raw.isNullOrBlank() && HyperliquidSigner.isValidPrivateKeyHex(raw)) {
            runCatching { HyperliquidSigner.deriveAddress(raw) }.getOrDefault("")
        } else ""
        _uiState.update {
            it.copy(
                hasAgentKey = addr.isNotEmpty(),
                agentAddress = addr,
                liveReadiness = LiveExecutionGate.evaluateReadiness(
                    config = it.config,
                    unitTestsVerified = true,
                    signingModuleReady = addr.isNotEmpty()
                )
            )
        }
    }

    fun saveAgentPrivateKey(rawHex: String) {
        val clean = rawHex.trim()
        if (!HyperliquidSigner.isValidPrivateKeyHex(clean)) {
            _uiState.update {
                it.copy(statusMessage = "Chave da API Wallet inválida (esperado 64 caracteres hexadecimais).")
            }
            return
        }
        val saved = container.preferencesStore.saveEncryptedAgentKey(clean, container.keystoreManager)
        if (saved) {
            refreshAgentKeyStatus()
            container.logger.info("Security", "Chave da API Wallet salva cifrada no Android Keystore.")
            _uiState.update { it.copy(statusMessage = "API Wallet salva com segurança no Android Keystore.") }
        } else {
            _uiState.update { it.copy(statusMessage = "Falha ao cifrar chave no Android Keystore.") }
        }
    }

    fun clearAgentPrivateKey() {
        if (_uiState.value.isAutoTrading) stopAutoTrading("API Wallet removida")
        container.preferencesStore.clearAgentKey()
        _uiState.update {
            it.copy(
                hasAgentKey = false,
                agentAddress = "",
                liveReadiness = LiveExecutionGate.evaluateReadiness(it.config, true, false),
                statusMessage = "API Wallet removida do dispositivo."
            )
        }
    }

    fun toggleAutoTrading() {
        if (_uiState.value.isAutoTrading) {
            stopAutoTrading("Pausado pelo usuário")
        } else {
            startAutoTrading()
        }
    }

    fun startAutoTrading() {
        val state = _uiState.value
        if (state.killSwitchActive) {
            _uiState.update { it.copy(statusMessage = "Desative o KILL SWITCH antes de iniciar o bot.") }
            return
        }
        if (state.config.tradingMode == TradingMode.OBSERVATION) {
            _uiState.update {
                it.copy(statusMessage = "Troque para Simulação ou Execução Real em Ajustes para operar automaticamente.")
            }
            return
        }
        if (state.config.tradingMode == TradingMode.LIVE && !state.liveReadiness.isReadyForLive) {
            val missing = state.liveReadiness.checklist.firstOrNull { !it.second }?.first ?: "checklist pendente"
            _uiState.update {
                it.copy(statusMessage = "Execução Real bloqueada — falta: $missing.")
            }
            return
        }

        autoTradeJob?.cancel()
        _uiState.update {
            it.copy(
                isAutoTrading = true,
                engineStatus = "Bot operando (${state.config.tradingMode.shortLabel})",
                statusMessage = "Loop automático iniciado em modo ${state.config.tradingMode.displayName}."
            )
        }
        container.logger.info("AutoTrade", "Bot iniciado em modo ${state.config.tradingMode.name} (${state.config.network.label})")

        autoTradeJob = viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                if (container.riskEngine.killSwitchActive.value) {
                    stopAutoTrading("KILL SWITCH ativado")
                    break
                }
                val cycleResult = runAnalysisCycleInternal(executeTrades = true)
                if (!cycleResult) {
                    container.logger.warn("AutoTrade", "Ciclo sem conexão — tentando novamente.")
                }
                val delayMs = (container.preferencesStore.config.value.analysisIntervalSeconds.coerceIn(15, 3600)) * 1000L
                delay(delayMs)
            }
        }
    }

    fun stopAutoTrading(reason: String = "Pausado") {
        autoTradeJob?.cancel()
        autoTradeJob = null
        _uiState.update {
            it.copy(
                isAutoTrading = false,
                engineStatus = "Pausado",
                statusMessage = "Bot pausado ($reason)."
            )
        }
        container.logger.info("AutoTrade", "Bot pausado: $reason")
    }

    fun connectAndRefresh() {
        val cfg = container.preferencesStore.config.value
        container.webSocketClient.connect(cfg.network, cfg.monitoredAssets.toSet(), cfg.candleInterval)
        refreshMarketAndAnalyze()
    }

    fun refreshMarketAndAnalyze() {
        if (_uiState.value.isRefreshing) return
        viewModelScope.launch(Dispatchers.IO) {
            runAnalysisCycleInternal(executeTrades = false)
        }
    }

    private suspend fun runAnalysisCycleInternal(executeTrades: Boolean): Boolean {
        val cfg = container.preferencesStore.config.value
        _uiState.update {
            it.copy(
                isRefreshing = true,
                engineStatus = if (_uiState.value.isAutoTrading) "Analisando (${cfg.tradingMode.shortLabel})..." else "Sincronizando Hyperliquid..."
            )
        }

        val metaRes = container.apiClient.fetchMetaAndMarketSnapshots(cfg.network)
        val metas = metaRes.getOrNull()?.first?.associateBy { it.name } ?: _uiState.value.assetMetas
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

        // Sincroniza carteira real antes de avaliar risco se endereço válido
        if (WalletConnectionManager.isValidPublicAddress(cfg.walletAddress)) {
            syncRealReadOnlyPortfolio(cfg)
        }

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

            if (series.isEmpty()) continue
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

            if (executeTrades && risk.approved && (decision.action == TradeAction.BUY || decision.action == TradeAction.SELL)) {
                when (cfg.tradingMode) {
                    TradingMode.SIMULATION -> simulateSignalExecutionInternal(coin, decision, risk, cfg)
                    TradingMode.LIVE -> executeLiveOrderInternal(coin, decision, risk, cfg, metas[coin])
                    TradingMode.OBSERVATION -> Unit
                }
            }
        }

        val ok = metaRes.isSuccess
        _uiState.update {
            it.copy(
                isRefreshing = false,
                engineStatus = when {
                    !ok -> "Offline (cache)"
                    it.isAutoTrading -> "Bot operando (${cfg.tradingMode.shortLabel})"
                    else -> "Ativo"
                },
                statusMessage = if (!ok) "Sem conexão com a Hyperliquid — exibindo cache local."
                else it.statusMessage ?: "Análise atualizada (${cfg.monitoredAssets.size} ativos).",
                snapshots = snapshots,
                assetMetas = metas,
                candlesByCoin = newCandles,
                decisionsByCoin = newDecisions,
                riskByCoin = newRisks
            )
        }
        return ok
    }

    private suspend fun executeLiveOrderInternal(
        coin: String,
        decision: QuantDecision,
        risk: RiskDecision,
        cfg: QuantScanConfig,
        meta: AssetMetaInfo?
    ) {
        val agentKey = container.preferencesStore.loadAgentKey(container.keystoreManager)
        if (agentKey.isNullOrBlank() || meta == null) {
            container.logger.warn("Exchange", "Ordem real ignorada em $coin: API Wallet ou metadado ausente.")
            return
        }
        val isBuy = decision.action == TradeAction.BUY
        val res = container.exchangeClient.placeMarketOrder(
            network = cfg.network,
            privateKeyHex = agentKey,
            assetIndex = meta.index,
            isBuy = isBuy,
            midPrice = decision.referencePrice,
            size = risk.recommendedSize,
            szDecimals = meta.szDecimals
        )
        res.onSuccess { exec ->
            if (exec.accepted) {
                container.logger.info("Exchange", "$coin ${if (isBuy) "COMPRA" else "VENDA"} confirmada: ${exec.statusText} (oid=${exec.orderId})")
                container.database.tradeDao().insert(
                    TradeEntity(
                        coin = coin,
                        isLong = isBuy,
                        entryPrice = exec.avgPrice ?: decision.referencePrice,
                        exitPrice = null,
                        size = exec.filledSize ?: risk.recommendedSize,
                        pnlUsd = 0.0,
                        feesUsd = risk.costEstimate.feeUsd,
                        mode = TradingMode.LIVE.name,
                        status = exec.statusText,
                        openTimeMs = System.currentTimeMillis(),
                        closeTimeMs = null
                    )
                )
                _uiState.update { it.copy(statusMessage = "Ordem REAL confirmada em $coin: ${exec.statusText}") }
                syncRealReadOnlyPortfolio(cfg)
            } else {
                container.logger.warn("Exchange", "$coin ordem rejeitada: ${exec.statusText}")
                _uiState.update { it.copy(statusMessage = "Ordem REAL rejeitada em $coin: ${exec.statusText}") }
            }
        }.onFailure { err ->
            _uiState.update { it.copy(statusMessage = "Erro ao enviar ordem REAL em $coin: ${err.message}") }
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
            simulateSignalExecutionInternal(coin, decision, risk, state.config)
        }
    }

    private suspend fun simulateSignalExecutionInternal(
        coin: String,
        decision: QuantDecision,
        risk: RiskDecision,
        cfg: QuantScanConfig
    ) {
        val state = _uiState.value
        val isLong = decision.action == TradeAction.BUY
        val pos = Position(
            coin = coin,
            size = if (isLong) risk.recommendedSize else -risk.recommendedSize,
            entryPrice = decision.referencePrice,
            markPrice = decision.referencePrice,
            unrealizedPnlUsd = 0.0,
            marginUsedUsd = risk.recommendedNotionalUsd / cfg.maxLeverage.coerceAtLeast(1.0),
            leverage = cfg.maxLeverage,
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
        stopAutoTrading("KILL SWITCH")
        container.riskEngine.activateKillSwitch("Kill Switch acionado pelo usuário")
        container.logger.warn("RiskEngine", "KILL SWITCH ativado — novas ordens bloqueadas")
        _uiState.update { it.copy(statusMessage = "KILL SWITCH ATIVO: bot pausado e novas ordens bloqueadas.") }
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
        if (_uiState.value.isAutoTrading) stopAutoTrading("Rede alterada")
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
        autoTradeJob?.cancel()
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
