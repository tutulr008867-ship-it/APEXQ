package com.example.domain.quant

import com.example.data.local.PositionEntity
import com.example.data.local.RiskConfigEntity
import com.example.domain.model.OrderSide
import com.example.domain.model.RiskValidationResult
import kotlin.math.abs
import kotlin.math.sqrt

object RiskEngine {

    fun calculatePositionSize(
        accountEquity: Double,
        riskPerTradePct: Double,
        entryPrice: Double,
        stopLossPrice: Double
    ): Double {
        if (accountEquity <= 0.0 || entryPrice <= 0.0 || stopLossPrice <= 0.0) return 0.0
        val stopDistance = abs(entryPrice - stopLossPrice)
        if (stopDistance <= 1e-9) return 0.0
        val riskDollars = accountEquity * (riskPerTradePct / 100.0)
        return (riskDollars / stopDistance).coerceAtLeast(0.0)
    }

    fun validateOrder(
        symbol: String,
        side: OrderSide,
        quantity: Double,
        entryPrice: Double,
        stopLossPrice: Double,
        accountEquity: Double,
        availableCash: Double,
        todayRealizedPnl: Double,
        todayTradeCount: Int,
        existingPositions: List<PositionEntity>,
        riskConfig: RiskConfigEntity
    ): RiskValidationResult {
        if (riskConfig.emergencyTradingLock) {
            return RiskValidationResult(
                allowed = false,
                reason = "Blocked: Emergency Trading Lock is active.",
                maxAllowedPositionValue = 0.0,
                calculatedPositionQty = 0.0,
                estimatedRiskDollars = 0.0
            )
        }
        if (quantity <= 0.0 || entryPrice <= 0.0) {
            return RiskValidationResult(
                allowed = false,
                reason = "Invalid quantity or price.",
                maxAllowedPositionValue = 0.0,
                calculatedPositionQty = 0.0,
                estimatedRiskDollars = 0.0
            )
        }
        if (stopLossPrice <= 0.0) {
            return RiskValidationResult(
                allowed = false,
                reason = "Blocked: Stop-loss is mandatory per Risk Policy.",
                maxAllowedPositionValue = 0.0,
                calculatedPositionQty = 0.0,
                estimatedRiskDollars = 0.0
            )
        }
        if (side == OrderSide.BUY && stopLossPrice >= entryPrice) {
            return RiskValidationResult(
                allowed = false,
                reason = "Blocked: Stop-loss for BUY must be below entry price.",
                maxAllowedPositionValue = 0.0,
                calculatedPositionQty = 0.0,
                estimatedRiskDollars = 0.0
            )
        }
        if (side == OrderSide.SELL && stopLossPrice <= entryPrice) {
            return RiskValidationResult(
                allowed = false,
                reason = "Blocked: Stop-loss for SELL must be above entry price.",
                maxAllowedPositionValue = 0.0,
                calculatedPositionQty = 0.0,
                estimatedRiskDollars = 0.0
            )
        }
        if (todayTradeCount >= riskConfig.maxDailyTrades) {
            return RiskValidationResult(
                allowed = false,
                reason = "Blocked: Daily trade limit (${riskConfig.maxDailyTrades}) reached.",
                maxAllowedPositionValue = 0.0,
                calculatedPositionQty = 0.0,
                estimatedRiskDollars = 0.0
            )
        }
        val dailyLossLimitDollars = accountEquity * (riskConfig.maxDailyLossPct / 100.0)
        if (todayRealizedPnl <= -dailyLossLimitDollars) {
            return RiskValidationResult(
                allowed = false,
                reason = "Blocked: Max daily loss (${riskConfig.maxDailyLossPct}%) breached.",
                maxAllowedPositionValue = 0.0,
                calculatedPositionQty = 0.0,
                estimatedRiskDollars = 0.0
            )
        }

        val orderNotional = quantity * entryPrice
        if (orderNotional > availableCash) {
            return RiskValidationResult(
                allowed = false,
                reason = "Insufficient available capital ($${"%.2f".format(availableCash)}).",
                maxAllowedPositionValue = availableCash,
                calculatedPositionQty = availableCash / entryPrice,
                estimatedRiskDollars = 0.0
            )
        }

        val currentExposure = existingPositions.sumOf { it.quantity * it.averageEntryPrice }
        val maxPortfolioExposureDollars = accountEquity * (riskConfig.maxPortfolioExposurePct / 100.0)
        if (currentExposure + orderNotional > maxPortfolioExposureDollars) {
            val remaining = (maxPortfolioExposureDollars - currentExposure).coerceAtLeast(0.0)
            return RiskValidationResult(
                allowed = false,
                reason = "Blocked: Exceeds max portfolio exposure (${riskConfig.maxPortfolioExposurePct}%).",
                maxAllowedPositionValue = remaining,
                calculatedPositionQty = remaining / entryPrice,
                estimatedRiskDollars = 0.0
            )
        }

        val riskDollars = quantity * abs(entryPrice - stopLossPrice)
        val maxRiskDollars = accountEquity * (riskConfig.riskPerTradePct / 100.0) * 1.05
        if (riskDollars > maxRiskDollars) {
            val recommendedQty = calculatePositionSize(
                accountEquity = accountEquity,
                riskPerTradePct = riskConfig.riskPerTradePct,
                entryPrice = entryPrice,
                stopLossPrice = stopLossPrice
            )
            return RiskValidationResult(
                allowed = false,
                reason = "Blocked: Trade risk ($${"%.2f".format(riskDollars)}) exceeds ${riskConfig.riskPerTradePct}% cap ($${"%.2f".format(maxRiskDollars)}). Max qty: ${"%.4f".format(recommendedQty)}.",
                maxAllowedPositionValue = recommendedQty * entryPrice,
                calculatedPositionQty = recommendedQty,
                estimatedRiskDollars = riskDollars
            )
        }

        return RiskValidationResult(
            allowed = true,
            reason = "Approved by Risk Manager (${symbol})",
            maxAllowedPositionValue = maxPortfolioExposureDollars - currentExposure,
            calculatedPositionQty = quantity,
            estimatedRiskDollars = riskDollars
        )
    }

    fun pearsonReturnCorrelation(seriesA: List<Double>, seriesB: List<Double>): Double {
        val n = minOf(seriesA.size, seriesB.size)
        if (n < 5) return 0.0
        val retA = (1 until n).map { i -> if (seriesA[i - 1] > 0) (seriesA[i] - seriesA[i - 1]) / seriesA[i - 1] else 0.0 }
        val retB = (1 until n).map { i -> if (seriesB[i - 1] > 0) (seriesB[i] - seriesB[i - 1]) / seriesB[i - 1] else 0.0 }
        val meanA = retA.average()
        val meanB = retB.average()
        var num = 0.0
        var denA = 0.0
        var denB = 0.0
        for (i in retA.indices) {
            val da = retA[i] - meanA
            val db = retB[i] - meanB
            num += da * db
            denA += da * da
            denB += db * db
        }
        val denom = sqrt(denA * denB)
        return if (denom <= 1e-12) 0.0 else (num / denom).coerceIn(-1.0, 1.0)
    }
}
