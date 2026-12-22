package com.quantscan.core

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

object MathUtils {

    fun mean(values: DoubleArray): Double {
        if (values.isEmpty()) return 0.0
        var sum = 0.0
        for (v in values) sum += v
        return sum / values.size
    }

    fun variance(values: DoubleArray, sample: Boolean = true): Double {
        if (values.size < 2) return 0.0
        val m = mean(values)
        var sumSq = 0.0
        for (v in values) {
            val d = v - m
            sumSq += d * d
        }
        val denom = if (sample) values.size - 1 else values.size
        return (sumSq / denom).coerceAtLeast(0.0)
    }

    fun stdDev(values: DoubleArray, sample: Boolean = true): Double =
        sqrt(variance(values, sample))

    fun median(values: DoubleArray): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.copyOf()
        sorted.sort()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        } else {
            sorted[mid]
        }
    }

    fun mad(values: DoubleArray): Double {
        if (values.isEmpty()) return 0.0
        val med = median(values)
        val deviations = DoubleArray(values.size) { abs(values[it] - med) }
        return median(deviations)
    }

    fun percentile(values: DoubleArray, q: Double): Double {
        if (values.isEmpty()) return 0.0
        val clamped = q.coerceIn(0.0, 1.0)
        val sorted = values.copyOf()
        sorted.sort()
        val pos = clamped * (sorted.size - 1)
        val lower = pos.toInt()
        val upper = (lower + 1).coerceAtMost(sorted.size - 1)
        val frac = pos - lower
        return sorted[lower] + frac * (sorted[upper] - sorted[lower])
    }

    fun safeDiv(numerator: Double, denominator: Double, fallback: Double = 0.0): Double {
        return if (!denominator.isFinite() || abs(denominator) < 1e-12) fallback else numerator / denominator
    }

    fun safeLogReturn(prev: Double, current: Double): Double {
        if (prev <= 0.0 || current <= 0.0 || !prev.isFinite() || !current.isFinite()) return 0.0
        return ln(current / prev)
    }

    fun rank(values: DoubleArray): DoubleArray {
        val n = values.size
        val indexed = Array(n) { it to values[it] }
        indexed.sortBy { it.second }
        val ranks = DoubleArray(n)
        var i = 0
        while (i < n) {
            var j = i
            while (j + 1 < n && indexed[j + 1].second == indexed[i].second) {
                j++
            }
            val avgRank = (i + j) / 2.0 + 1.0
            for (k in i..j) {
                ranks[indexed[k].first] = avgRank
            }
            i = j + 1
        }
        return ranks
    }

    fun pearsonCorrelation(x: DoubleArray, y: DoubleArray): Double {
        val n = minOf(x.size, y.size)
        if (n < 3) return 0.0
        var sumX = 0.0
        var sumY = 0.0
        for (i in 0 until n) {
            sumX += x[i]
            sumY += y[i]
        }
        val mx = sumX / n
        val my = sumY / n
        var cov = 0.0
        var vx = 0.0
        var vy = 0.0
        for (i in 0 until n) {
            val dx = x[i] - mx
            val dy = y[i] - my
            cov += dx * dy
            vx += dx * dx
            vy += dy * dy
        }
        val denom = sqrt(vx * vy)
        return if (denom < 1e-12) 0.0 else (cov / denom).coerceIn(-1.0, 1.0)
    }

    fun spearmanCorrelation(x: DoubleArray, y: DoubleArray): Double {
        val n = minOf(x.size, y.size)
        if (n < 3) return 0.0
        return pearsonCorrelation(rank(x.copyOf(n)), rank(y.copyOf(n)))
    }

    fun tStatisticFromCorrelation(r: Double, n: Int): Double {
        if (n <= 2) return 0.0
        val clamped = r.coerceIn(-0.999999, 0.999999)
        return clamped * sqrt((n - 2).toDouble() / (1.0 - clamped * clamped))
    }

    /**
     * Resolve sistema linear simétrico positivo definido A * x = b via decomposição de Cholesky.
     */
    fun solvePositiveDefinite(a: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
        val n = b.size
        if (a.size != n) return null
        val l = Array(n) { DoubleArray(n) }

        for (i in 0 until n) {
            for (j in 0..i) {
                var sum = a[i][j]
                for (k in 0 until j) {
                    sum -= l[i][k] * l[j][k]
                }
                if (i == j) {
                    if (sum <= 1e-12 || !sum.isFinite()) return null
                    l[i][j] = sqrt(sum)
                } else {
                    l[i][j] = sum / l[j][j]
                }
            }
        }

        // Substituição direta: L * y = b
        val y = DoubleArray(n)
        for (i in 0 until n) {
            var sum = b[i]
            for (k in 0 until i) sum -= l[i][k] * y[k]
            y[i] = sum / l[i][i]
        }

        // Substituição reversa: L^T * x = y
        val x = DoubleArray(n)
        for (i in n - 1 downTo 0) {
            var sum = y[i]
            for (k in i + 1 until n) sum -= l[k][i] * x[k]
            x[i] = sum / l[i][i]
        }
        return x
    }

    /**
     * Formata número preservando precisão legível sem notação científica.
     */
    fun formatDecimal(value: Double, decimals: Int = 2): String {
        if (!value.isFinite()) return "0"
        return String.format(java.util.Locale.US, "%.${decimals}f", value)
    }

    /**
     * Arredonda preço para até 5 algarismos significativos e no máximo 6 casas decimais
     * conforme convenção de tick de perpétuos na Hyperliquid.
     */
    fun roundToSignificantDigits(value: Double, sigFigs: Int = 5, maxDecimals: Int = 6): Double {
        if (value == 0.0 || !value.isFinite()) return 0.0
        val bd = java.math.BigDecimal.valueOf(value)
            .round(java.math.MathContext(sigFigs, java.math.RoundingMode.HALF_UP))
        val scaled = bd.setScale(maxDecimals.coerceAtLeast(0), java.math.RoundingMode.HALF_UP)
        return scaled.stripTrailingZeros().toDouble()
    }
}
