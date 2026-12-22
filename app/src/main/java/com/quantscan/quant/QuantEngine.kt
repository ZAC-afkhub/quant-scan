package com.quantscan.quant

import com.quantscan.core.MathUtils
import com.quantscan.core.QuantScanConfig
import com.quantscan.market.AssetMarketSnapshot
import com.quantscan.market.Candle
import kotlin.math.abs

enum class TradeAction(val label: String) {
    BUY("COMPRA"),
    SELL("VENDA"),
    HOLD("MANTER"),
    REDUCE("REDUZIR"),
    CLOSE("FECHAR"),
    NO_TRADE("NÃO OPERAR")
}

data class QuantDecision(
    val coin: String,
    val action: TradeAction,
    val score: Double, // -100 a +100
    val expectedReturn: Double,
    val confidence: Double,
    val estimatedVolatility: Double,
    val calculatedRiskCvar95: Double,
    val referencePrice: Double,
    val suggestedStop: Double,
    val suggestedTarget: Double,
    val regime: RegimeAssessment,
    val volatility: VolatilityEstimate,
    val monteCarlo: MonteCarloResult,
    val spearmanIc: Double,
    val tStatistic: Double,
    val rationale: String,
    val featureContributions: Map<String, Double>,
    val timestampMs: Long,
    val modelVersion: String,
    val dataQualityScore: Double
)

class QuantEngine(
    private val ridgeModel: RidgeRegressionModel = RidgeRegressionModel()
) {

    fun analyze(
        coin: String,
        candles: List<Candle>,
        snapshot: AssetMarketSnapshot?,
        config: QuantScanConfig,
        currentPositionSize: Double = 0.0
    ): QuantDecision {
        val now = System.currentTimeMillis()
        val refPrice = snapshot?.markPrice?.takeIf { it > 0.0 } ?: candles.lastOrNull()?.close ?: 0.0

        val series = Preprocessor.process(candles)
        if (series.candles.size < 60 || refPrice <= 0.0 || series.dataQualityScore < 0.35) {
            return noTradeDecision(
                coin = coin,
                refPrice = refPrice,
                reason = "Dados históricos insuficientes ou baixa qualidade (${series.candles.size} candles, qualidade ${MathUtils.formatDecimal(series.dataQualityScore * 100, 0)}%).",
                timestampMs = now,
                quality = series.dataQualityScore
            )
        }

        val ewmaVols = VolatilityModels.ewmaSeries(series.winsorizedReturns, lambda = 0.94)
        val volEstimate = VolatilityModels.estimate(series.winsorizedReturns, lambda = 0.94)
        val regime = RegimeClassifier.classify(series.winsorizedReturns, volEstimate)

        val (xAll, yAll, _) = FeatureExtractor.buildLabeledDataset(
            series = series,
            ewmaVols = ewmaVols,
            fundingRate = snapshot?.fundingRate ?: 0.0,
            dayNtlVolume = snapshot?.dayNtlVolume ?: 0.0
        )

        val ridgeState = ridgeModel.fitAndValidate(xAll, yAll)
        val latestFv = FeatureExtractor.extractAt(
            candles = series.candles,
            returns = series.winsorizedReturns,
            ewmaVols = ewmaVols,
            endIndex = series.candles.size - 1,
            fundingRate = snapshot?.fundingRate ?: 0.0,
            dayNtlVolume = snapshot?.dayNtlVolume ?: 0.0
        )

        if (ridgeState == null || latestFv == null) {
            return noTradeDecision(
                coin = coin,
                refPrice = refPrice,
                reason = "Amostra insuficiente para validação fora da amostra da Regressão Ridge.",
                timestampMs = now,
                quality = series.dataQualityScore
            )
        }

        val ridgePred = ridgeModel.predict(ridgeState, latestFv.values)

        // Ensemble ponderado pelo desempenho fora da amostra (IC positivo aumenta peso da Ridge)
        val ridgeWeight = when {
            ridgeState.oosSpearmanIc >= 0.12 -> 0.70
            ridgeState.oosSpearmanIc >= 0.03 -> 0.55
            else -> 0.35
        }
        val regimeWeight = 1.0 - ridgeWeight
        val expectedReturn = (ridgeWeight * ridgePred) + (regimeWeight * regime.regimeSignalBias)

        // Contribuições individuais aproximadas das features
        val normNow = Preprocessor.applyNormalization(
            latestFv.values,
            ridgeState.featureMeans,
            ridgeState.featureStds
        )
        val contribMap = FeatureExtractor.FEATURE_NAMES.mapIndexed { idx, name ->
            name to (ridgeState.weights.getOrElse(idx) { 0.0 } * normNow.getOrElse(idx) { 0.0 })
        }.toMap()

        // Simulação de Monte Carlo por block bootstrap de resíduos
        val mc = MonteCarloSimulator.simulate(
            residuals = if (ridgeState.residuals.isNotEmpty()) ridgeState.residuals else series.winsorizedReturns,
            driftPerBar = expectedReturn,
            simulations = config.monteCarloSimulations,
            horizonBars = 12,
            blockSize = 4
        )

        // Estimativa de custos ida-e-volta (taxas + slippage + funding estimado)
        val roundTripCost = ((config.takerFeeBps * 2.0 + config.estimatedSlippageBps * 2.0) / 10_000.0) +
            abs(snapshot?.fundingRate ?: 0.0)

        // Confiança estatística combinando qualidade, IC OOS e concordância do regime
        val icFactor = ((ridgeState.oosSpearmanIc + 0.15) / 0.45).coerceIn(0.1, 1.0)
        val regimeAgreement = if (
            (expectedReturn > 0 && regime.currentRegime == MarketRegime.BULL_TREND) ||
            (expectedReturn < 0 && regime.currentRegime == MarketRegime.BEAR_TREND)
        ) 1.0 else 0.70
        val rawConfidence = (series.dataQualityScore * 0.35 + icFactor * 0.40 + regime.confidence * regimeAgreement * 0.25)
            .coerceIn(0.05, 0.95)

        val score = ((expectedReturn / volEstimate.ewmaVolatility.coerceAtLeast(0.005)) * 35.0)
            .coerceIn(-100.0, 100.0)

        val edgeOverCost = abs(expectedReturn) > roundTripCost * 1.15
        val action = when {
            volEstimate.isVolSpike && currentPositionSize != 0.0 -> TradeAction.REDUCE
            rawConfidence < config.minConfidenceThreshold -> TradeAction.HOLD
            !edgeOverCost -> TradeAction.HOLD
            expectedReturn > 0.0 -> TradeAction.BUY
            expectedReturn < 0.0 -> TradeAction.SELL
            else -> TradeAction.HOLD
        }

        val slDistance = maxOf(config.defaultStopLossPct, volEstimate.ewmaVolatility * 1.8)
        val tpDistance = maxOf(config.defaultTakeProfitPct, volEstimate.ewmaVolatility * 3.2)
        val stopPrice = if (action == TradeAction.SELL) refPrice * (1.0 + slDistance) else refPrice * (1.0 - slDistance)
        val targetPrice = if (action == TradeAction.SELL) refPrice * (1.0 - tpDistance) else refPrice * (1.0 + tpDistance)

        val rationale = buildString {
            append("Regime: ${regime.currentRegime.label} (${MathUtils.formatDecimal(regime.confidence * 100, 0)}%). ")
            append("Ret. esp.: ${MathUtils.formatDecimal(expectedReturn * 100, 2)}% vs custo est. ${MathUtils.formatDecimal(roundTripCost * 100, 2)}%. ")
            append("IC OOS: ${MathUtils.formatDecimal(ridgeState.oosSpearmanIc, 3)} (t=${MathUtils.formatDecimal(ridgeState.oosTStat, 2)}). ")
            if (volEstimate.isVolSpike) append("Pico de volatilidade detectado — exposição reduzida. ")
            if (action == TradeAction.HOLD) append("Edge insuficiente sobre custos/confiança mínima.")
        }

        return QuantDecision(
            coin = coin,
            action = action,
            score = score,
            expectedReturn = expectedReturn,
            confidence = rawConfidence,
            estimatedVolatility = volEstimate.ewmaVolatility,
            calculatedRiskCvar95 = mc.cvar95,
            referencePrice = refPrice,
            suggestedStop = stopPrice,
            suggestedTarget = targetPrice,
            regime = regime,
            volatility = volEstimate,
            monteCarlo = mc,
            spearmanIc = ridgeState.oosSpearmanIc,
            tStatistic = ridgeState.oosTStat,
            rationale = rationale,
            featureContributions = contribMap,
            timestampMs = now,
            modelVersion = ridgeState.version,
            dataQualityScore = series.dataQualityScore
        )
    }

    private fun noTradeDecision(
        coin: String,
        refPrice: Double,
        reason: String,
        timestampMs: Long,
        quality: Double
    ): QuantDecision {
        val neutralVol = VolatilityEstimate(0.0, 0.0, 0.0, 0.0, 1.0, false, 0.0)
        val neutralRegime = RegimeAssessment(MarketRegime.SIDEWAYS, 0.0, 0.0, 1.0, 0.0, emptyMap())
        val emptyMc = MonteCarloResult(0, 12, 0.0, 0.0, 0.5, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        return QuantDecision(
            coin = coin,
            action = TradeAction.NO_TRADE,
            score = 0.0,
            expectedReturn = 0.0,
            confidence = 0.0,
            estimatedVolatility = 0.0,
            calculatedRiskCvar95 = 0.0,
            referencePrice = refPrice,
            suggestedStop = refPrice,
            suggestedTarget = refPrice,
            regime = neutralRegime,
            volatility = neutralVol,
            monteCarlo = emptyMc,
            spearmanIc = 0.0,
            tStatistic = 0.0,
            rationale = reason,
            featureContributions = emptyMap(),
            timestampMs = timestampMs,
            modelVersion = "ridge-v1.0",
            dataQualityScore = quality
        )
    }
}
