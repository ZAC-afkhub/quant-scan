package com.quantscan.quant

import com.quantscan.core.MathUtils

data class RidgeModelState(
    val version: String,
    val alpha: Double,
    val weights: DoubleArray,
    val intercept: Double,
    val featureMeans: DoubleArray,
    val featureStds: DoubleArray,
    val oosSpearmanIc: Double,
    val oosTStat: Double,
    val oosR2: Double,
    val trainSampleSize: Int,
    val validationSampleSize: Int,
    val residuals: DoubleArray
)

class RidgeRegressionModel(
    private val alpha: Double = 10.0,
    private val version: String = "ridge-v1.0"
) {

    fun fitAndValidate(
        rawX: Array<DoubleArray>,
        y: DoubleArray,
        trainRatio: Double = 0.75
    ): RidgeModelState? {
        val n = minOf(rawX.size, y.size)
        if (n < 30) return null
        val p = rawX[0].size
        val split = (n * trainRatio).toInt().coerceIn(20, n - 8)

        val xTrainRaw = rawX.copyOfRange(0, split)
        val yTrain = y.copyOfRange(0, split)
        val xValRaw = rawX.copyOfRange(split, n)
        val yVal = y.copyOfRange(split, n)

        val (xTrain, stats) = Preprocessor.zScoreNormalize(xTrainRaw)
        val (means, stds) = stats
        val yMean = MathUtils.mean(yTrain)

        // X^T X + alpha * I
        val xtx = Array(p) { DoubleArray(p) }
        val xty = DoubleArray(p)
        for (i in 0 until split) {
            val row = xTrain[i]
            val yi = yTrain[i] - yMean
            for (j in 0 until p) {
                xty[j] += row[j] * yi
                for (k in j until p) {
                    xtx[j][k] += row[j] * row[k]
                }
            }
        }
        for (j in 0 until p) {
            xtx[j][j] += alpha
            for (k in 0 until j) {
                xtx[j][k] = xtx[k][j]
            }
        }

        val weights = MathUtils.solvePositiveDefinite(xtx, xty) ?: return null

        // Validação fora da amostra (OOS) estritamente temporal
        val valPreds = DoubleArray(xValRaw.size)
        val residuals = DoubleArray(xValRaw.size)
        var ssRes = 0.0
        var ssTot = 0.0
        val yValMean = MathUtils.mean(yVal)

        for (i in xValRaw.indices) {
            val norm = Preprocessor.applyNormalization(xValRaw[i], means, stds)
            var pred = yMean
            for (j in 0 until p) pred += weights[j] * norm[j]
            valPreds[i] = pred
            val res = yVal[i] - pred
            residuals[i] = res
            ssRes += res * res
            val dy = yVal[i] - yValMean
            ssTot += dy * dy
        }

        val ic = MathUtils.spearmanCorrelation(valPreds, yVal)
        val tStat = MathUtils.tStatisticFromCorrelation(ic, valPreds.size)
        val r2 = if (ssTot > 1e-12) 1.0 - (ssRes / ssTot) else 0.0

        return RidgeModelState(
            version = version,
            alpha = alpha,
            weights = weights,
            intercept = yMean,
            featureMeans = means,
            featureStds = stds,
            oosSpearmanIc = ic,
            oosTStat = tStat,
            oosR2 = r2,
            trainSampleSize = split,
            validationSampleSize = xValRaw.size,
            residuals = residuals
        )
    }

    fun predict(state: RidgeModelState, rawFeatures: DoubleArray): Double {
        val norm = Preprocessor.applyNormalization(rawFeatures, state.featureMeans, state.featureStds)
        var sum = state.intercept
        for (i in state.weights.indices) {
            sum += state.weights[i] * norm.getOrElse(i) { 0.0 }
        }
        return sum.coerceIn(-0.20, 0.20)
    }
}
