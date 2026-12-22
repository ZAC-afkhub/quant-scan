package com.quantscan

import com.quantscan.portfolio.ReinvestmentCalculator
import com.quantscan.portfolio.ReinvestmentConfig
import com.quantscan.quant.MarketRegime
import com.quantscan.quant.MonteCarloResult
import com.quantscan.quant.QuantDecision
import com.quantscan.quant.RegimeAssessment
import com.quantscan.quant.TradeAction
import com.quantscan.quant.VolatilityEstimate
import com.quantscan.risk.RiskEngine
import com.quantscan.risk.RiskLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RiskAndReinvestmentTest {

    private fun sampleBuyDecision(cvar95: Double = -0.03, expectedRet: Double = 0.018): QuantDecision {
        return QuantDecision(
            coin = "BTC",
            action = TradeAction.BUY,
            score = 60.0,
            expectedReturn = expectedRet,
            confidence = 0.75,
            estimatedVolatility = 0.02,
            calculatedRiskCvar95 = cvar95,
            referencePrice = 50_000.0,
            suggestedStop = 48_500.0,
            suggestedTarget = 53_000.0,
            regime = RegimeAssessment(MarketRegime.BULL_TREND, 0.7, 2.0, 1.0, 0.002, emptyMap()),
            volatility = VolatilityEstimate(0.02, 0.02, 0.02, 0.02, 1.0, false, 0.9),
            monteCarlo = MonteCarloResult(200, 12, 0.01, 0.01, 0.3, -0.02, cvar95, -0.04, 0.06, 0.03, 0.05),
            spearmanIc = 0.15,
            tStatistic = 2.1,
            rationale = "Teste",
            featureContributions = emptyMap(),
            timestampMs = 0L,
            modelVersion = "test",
            dataQualityScore = 1.0
        )
    }

    @Test
    fun reinvestmentAppliesOnlyToRealizedProfit() {
        val calc = ReinvestmentCalculator.calculate(
            realizedProfitUsd = 100.0,
            unrealizedProfitUsd = 500.0,
            config = ReinvestmentConfig(enabled = true, percentOfRealizedProfit = 30.0),
            isReconciled = true
        )
        assertEquals(30.0, calc.allocatedToReinvestUsd, 1e-6)
        assertEquals(70.0, calc.retainedReserveUsd, 1e-6)
        assertEquals(500.0, calc.unrealizedProfitIgnoredUsd, 1e-6)
    }

    @Test
    fun reinvestmentIsZeroWhenNotReconciled() {
        val calc = ReinvestmentCalculator.calculate(
            realizedProfitUsd = 100.0,
            unrealizedProfitUsd = 0.0,
            config = ReinvestmentConfig(enabled = true, percentOfRealizedProfit = 30.0),
            isReconciled = false
        )
        assertEquals(0.0, calc.allocatedToReinvestUsd, 1e-6)
    }

    @Test
    fun riskEngineApprovesValidTradeAndSizesWithFractionalKelly() {
        val engine = RiskEngine()
        val dec = sampleBuyDecision()
        val risk = engine.evaluate(
            decision = dec,
            equityUsd = 1000.0,
            currentAssetExposureUsd = 0.0,
            currentTotalExposureUsd = 0.0,
            dailyPnlUsd = 0.0,
            currentDrawdownPct = 0.0,
            fundingRate = 0.0001,
            dayNtlVolumeUsd = 50_000_000.0,
            limits = RiskLimits()
        )
        assertTrue(risk.approved)
        assertTrue(risk.recommendedNotionalUsd > 10.0)
        assertTrue(risk.kellyAdjusted > 0.0)
    }

    @Test
    fun killSwitchBlocksAllNewOrders() {
        val engine = RiskEngine()
        engine.activateKillSwitch("Emergência")
        val risk = engine.evaluate(
            decision = sampleBuyDecision(),
            equityUsd = 1000.0,
            currentAssetExposureUsd = 0.0,
            currentTotalExposureUsd = 0.0,
            dailyPnlUsd = 0.0,
            currentDrawdownPct = 0.0,
            fundingRate = 0.0001,
            dayNtlVolumeUsd = 50_000_000.0,
            limits = RiskLimits()
        )
        assertFalse(risk.approved)
        assertTrue(risk.blocks.any { it.contains("KILL SWITCH") })
    }

    @Test
    fun cvarAndDrawdownLimitsBlockExcessiveRisk() {
        val engine = RiskEngine()
        val risk = engine.evaluate(
            decision = sampleBuyDecision(cvar95 = -0.15),
            equityUsd = 1000.0,
            currentAssetExposureUsd = 0.0,
            currentTotalExposureUsd = 0.0,
            dailyPnlUsd = -50.0,
            currentDrawdownPct = 0.20,
            fundingRate = 0.0001,
            dayNtlVolumeUsd = 50_000_000.0,
            limits = RiskLimits(maxCvar95Pct = 0.08, maxDailyLossPct = 0.03, maxDrawdownPct = 0.12)
        )
        assertFalse(risk.approved)
        assertTrue(risk.blocks.size >= 3)
    }
}
