package com.lexpira.core.learning.scheduler

import com.lexpira.core.learning.domain.ReviewEvent
import kotlin.math.E
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Outcome of an on-device FSRS-6 parameter optimization run over local review history.
 */
data class FsrsOptimizationReport(
    val baselineParameters: List<Double>,
    val optimizedParameters: List<Double>,
    val baselineLogLoss: Double,
    val optimizedLogLoss: Double,
    val baselineRmse: Double,
    val optimizedRmse: Double,
    val improved: Boolean,
    val totalActiveReviews: Int,
    val evaluatedLongTermReviews: Int,
    val uniqueCards: Int,
    val iterationsRun: Int,
    val insufficientData: Boolean = false,
    val minReviewsRequired: Int = Fsrs6ParameterOptimizer.DEFAULT_MIN_REVIEWS,
)

/**
 * Pure-Kotlin, offline, on-device FSRS-6.1.0 21-parameter optimizer (Phase 6.4).
 *
 * Fits personalized FSRS-6 weights directly from the user's chronological [ReviewEvent] history
 * by minimizing regularized binary cross-entropy (LogLoss) of predicted retrievability `R(t, S)`
 * against observed recall outcomes (`Again` = 0, `Hard/Good/Easy` = 1) using Adam over
 * bound-normalized parameter coordinates.
 *
 * Guarantees:
 * - Enforces a minimum review-count guard (`>= 400` active reviews by default) to avoid overfitting.
 * - Strict clamping inside official [Fsrs6Parameters.LOWER_BOUNDS]..[Fsrs6Parameters.UPPER_BOUNDS].
 * - Always validates output parameters via [Fsrs6Scheduler.validateConfiguration].
 * - Never returns worse parameters than baseline (falls back cleanly if LogLoss does not improve).
 */
class Fsrs6ParameterOptimizer(
    private val scheduler: SpacedRepetitionScheduler = Fsrs6Scheduler(),
) {
    private data class CompactReview(
        val reviewedAtMillis: Long,
        val grade: Int,
    )

    private data class EvalMetrics(
        val logLoss: Double,
        val rmse: Double,
        val count: Int,
    )

    fun optimize(
        reviews: List<ReviewEvent>,
        baselineParameters: List<Double> = Fsrs6Parameters.DEFAULT_6_1_0,
        minReviewsRequired: Int = DEFAULT_MIN_REVIEWS,
        maxIterations: Int = DEFAULT_MAX_ITERATIONS,
        learningRate: Double = DEFAULT_LEARNING_RATE,
        l2Regularization: Double = DEFAULT_L2_REGULARIZATION,
    ): FsrsOptimizationReport {
        val active = reviews.filterNot { it.undone }
        val byCard = active
            .groupBy { it.cardId }
            .mapValues { (_, list) ->
                list.sortedBy { it.reviewedAtMillis }
                    .map { CompactReview(it.reviewedAtMillis, it.grade.numericValue) }
            }
            .values
            .toList()

        val safeBaseline = clampToBounds(
            if (baselineParameters.size == PARAM_COUNT) baselineParameters else Fsrs6Parameters.DEFAULT_6_1_0,
        )
        val baseMetrics = evaluate(byCard, safeBaseline)

        if (active.size < minReviewsRequired || baseMetrics.count < MIN_LONG_TERM_EVAL_SAMPLES) {
            return FsrsOptimizationReport(
                baselineParameters = safeBaseline,
                optimizedParameters = safeBaseline,
                baselineLogLoss = baseMetrics.logLoss,
                optimizedLogLoss = baseMetrics.logLoss,
                baselineRmse = baseMetrics.rmse,
                optimizedRmse = baseMetrics.rmse,
                improved = false,
                totalActiveReviews = active.size,
                evaluatedLongTermReviews = baseMetrics.count,
                uniqueCards = byCard.size,
                iterationsRun = 0,
                insufficientData = true,
                minReviewsRequired = minReviewsRequired,
            )
        }

        val lo = Fsrs6Parameters.LOWER_BOUNDS
        val hi = Fsrs6Parameters.UPPER_BOUNDS
        val spans = DoubleArray(PARAM_COUNT) { i -> (hi[i] - lo[i]).coerceAtLeast(1e-6) }
        val defaultUnit = DoubleArray(PARAM_COUNT) { i ->
            ((Fsrs6Parameters.DEFAULT_6_1_0[i] - lo[i]) / spans[i]).coerceIn(0.0, 1.0)
        }
        val u = DoubleArray(PARAM_COUNT) { i ->
            ((safeBaseline[i] - lo[i]) / spans[i]).coerceIn(0.0, 1.0)
        }

        val m = DoubleArray(PARAM_COUNT)
        val v = DoubleArray(PARAM_COUNT)
        val beta1 = 0.9
        val beta2 = 0.999
        val adamEps = 1e-8
        val fdEps = 1e-4

        var bestParams = safeBaseline.toDoubleArray()
        var bestMetrics = baseMetrics
        var staleSteps = 0
        var iterationsRun = 0

        val candidate = DoubleArray(PARAM_COUNT)
        val grad = DoubleArray(PARAM_COUNT)

        for (iter in 1..maxIterations) {
            iterationsRun = iter
            // Central finite differences in normalized [0, 1] coordinate space.
            for (i in 0 until PARAM_COUNT) {
                candidate[i] = lo[i] + u[i] * spans[i]
            }

            for (i in 0 until PARAM_COUNT) {
                val origU = u[i]
                val uPlus = min(1.0, origU + fdEps)
                val uMinus = max(0.0, origU - fdEps)
                val delta = uPlus - uMinus
                if (delta <= 1e-9) {
                    grad[i] = 0.0
                    continue
                }
                candidate[i] = lo[i] + uPlus * spans[i]
                val lossPlus = regularizedLoss(byCard, candidate, uPlus, defaultUnit[i], l2Regularization)
                candidate[i] = lo[i] + uMinus * spans[i]
                val lossMinus = regularizedLoss(byCard, candidate, uMinus, defaultUnit[i], l2Regularization)
                candidate[i] = lo[i] + origU * spans[i]
                grad[i] = (lossPlus - lossMinus) / delta
            }

            val b1Corr = 1.0 - beta1.pow(iter)
            val b2Corr = 1.0 - beta2.pow(iter)
            val stepLr = learningRate * (0.5 * (1.0 + kotlin.math.cos(Math.PI * (iter - 1) / maxIterations.coerceAtLeast(1))))
            val effectiveLr = max(stepLr, learningRate * 0.15)

            for (i in 0 until PARAM_COUNT) {
                val g = grad[i].coerceIn(-5.0, 5.0)
                m[i] = beta1 * m[i] + (1.0 - beta1) * g
                v[i] = beta2 * v[i] + (1.0 - beta2) * g * g
                val mHat = m[i] / b1Corr
                val vHat = v[i] / b2Corr
                u[i] = (u[i] - effectiveLr * mHat / (sqrt(vHat) + adamEps)).coerceIn(0.0, 1.0)
                candidate[i] = lo[i] + u[i] * spans[i]
            }

            val metrics = evaluate(byCard, candidate)
            if (metrics.logLoss + 1e-6 < bestMetrics.logLoss) {
                bestMetrics = metrics
                bestParams = candidate.copyOf()
                staleSteps = 0
            } else {
                staleSteps++
                if (staleSteps >= EARLY_STOP_PATIENCE) break
            }
        }

        val finalList = clampToBounds(bestParams.toList())
        val validCheck = scheduler.validateConfiguration(
            SchedulerConfiguration(
                schedulerVersion = SchedulerVersion.FSRS_6_1_0,
                parameters = finalList,
                parametersVersion = "fsrs-6.1.0-optimized",
            ),
        )
        val improved = validCheck.isSuccess && bestMetrics.logLoss < baseMetrics.logLoss - 1e-4

        return FsrsOptimizationReport(
            baselineParameters = safeBaseline,
            optimizedParameters = if (improved) finalList else safeBaseline,
            baselineLogLoss = baseMetrics.logLoss,
            optimizedLogLoss = if (improved) bestMetrics.logLoss else baseMetrics.logLoss,
            baselineRmse = baseMetrics.rmse,
            optimizedRmse = if (improved) bestMetrics.rmse else baseMetrics.rmse,
            improved = improved,
            totalActiveReviews = active.size,
            evaluatedLongTermReviews = baseMetrics.count,
            uniqueCards = byCard.size,
            iterationsRun = iterationsRun,
            insufficientData = false,
            minReviewsRequired = minReviewsRequired,
        )
    }

    private fun regularizedLoss(
        sequences: List<List<CompactReview>>,
        w: DoubleArray,
        uCoord: Double,
        uDefault: Double,
        l2: Double,
    ): Double {
        val base = evaluate(sequences, w).logLoss
        val diff = uCoord - uDefault
        return base + l2 * diff * diff
    }

    private fun evaluate(sequences: List<List<CompactReview>>, w: List<Double>): EvalMetrics =
        evaluate(sequences, w.toDoubleArray())

    private fun evaluate(sequences: List<List<CompactReview>>, w: DoubleArray): EvalMetrics {
        val decay = -w[20]
        val factor = 0.9.pow(1.0 / decay) - 1.0
        var sumLogLoss = 0.0
        var sumSqErr = 0.0
        var evalCount = 0

        for (seq in sequences) {
            if (seq.isEmpty()) continue
            var stability = Double.NaN
            var difficulty = Double.NaN
            var lastMillis = -1L

            for (rev in seq) {
                val grade = rev.grade
                if (stability.isNaN()) {
                    stability = max(w[grade - 1], Fsrs6Parameters.STABILITY_MIN)
                    difficulty = initialDifficulty(w, grade, clamp = true)
                    lastMillis = rev.reviewedAtMillis
                    continue
                }

                val elapsedDays = max(0L, (rev.reviewedAtMillis - lastMillis) / DAY_MS).toDouble()
                if (elapsedDays < 1.0) {
                    stability = shortTermStability(w, stability, grade)
                    difficulty = nextDifficulty(w, difficulty, grade)
                } else {
                    val r = (1.0 + factor * elapsedDays / stability)
                        .pow(decay)
                        .coerceIn(PROB_EPS, 1.0 - PROB_EPS)
                    val y = if (grade == 1) 0.0 else 1.0
                    sumLogLoss += -(y * ln(r) + (1.0 - y) * ln(1.0 - r))
                    val err = y - r
                    sumSqErr += err * err
                    evalCount++

                    stability = nextStability(w, difficulty, stability, r, grade)
                    difficulty = nextDifficulty(w, difficulty, grade)
                }
                lastMillis = rev.reviewedAtMillis
            }
        }

        if (evalCount == 0) {
            return EvalMetrics(logLoss = 0.0, rmse = 0.0, count = 0)
        }
        return EvalMetrics(
            logLoss = sumLogLoss / evalCount,
            rmse = sqrt(sumSqErr / evalCount),
            count = evalCount,
        )
    }

    private fun initialDifficulty(w: DoubleArray, grade: Int, clamp: Boolean): Double {
        val raw = w[4] - E.pow(w[5] * (grade - 1)) + 1.0
        return if (clamp) raw.coerceIn(Fsrs6Parameters.MIN_DIFFICULTY, Fsrs6Parameters.MAX_DIFFICULTY) else raw
    }

    private fun shortTermStability(w: DoubleArray, stability: Double, grade: Int): Double {
        var factor = exp(w[17] * (grade - 3 + w[18])) * stability.pow(-w[19])
        if (grade >= 2) {
            factor = max(factor, 1.0)
        }
        return max(stability * factor, Fsrs6Parameters.STABILITY_MIN)
    }

    private fun nextDifficulty(w: DoubleArray, difficulty: Double, grade: Int): Double {
        val arg1 = initialDifficulty(w, 4, clamp = false)
        val deltaD = -w[6] * (grade - 3)
        val damped = (10.0 - difficulty) * deltaD / 9.0
        val arg2 = difficulty + damped
        val reverted = w[7] * arg1 + (1.0 - w[7]) * arg2
        return reverted.coerceIn(Fsrs6Parameters.MIN_DIFFICULTY, Fsrs6Parameters.MAX_DIFFICULTY)
    }

    private fun nextStability(
        w: DoubleArray,
        difficulty: Double,
        stability: Double,
        retrievability: Double,
        grade: Int,
    ): Double {
        val raw = if (grade == 1) {
            val longTerm = w[11] *
                difficulty.pow(-w[12]) *
                ((stability + 1.0).pow(w[13]) - 1.0) *
                exp((1.0 - retrievability) * w[14])
            val shortTerm = stability / exp(w[17] * w[18])
            min(longTerm, shortTerm)
        } else {
            val hardPenalty = if (grade == 2) w[15] else 1.0
            val easyBonus = if (grade == 4) w[16] else 1.0
            stability * (
                1.0 +
                    exp(w[8]) *
                    (11.0 - difficulty) *
                    stability.pow(-w[9]) *
                    (exp((1.0 - retrievability) * w[10]) - 1.0) *
                    hardPenalty *
                    easyBonus
                )
        }
        return max(raw, Fsrs6Parameters.STABILITY_MIN)
    }

    private fun clampToBounds(params: List<Double>): List<Double> =
        params.mapIndexed { idx, value ->
            val lo = Fsrs6Parameters.LOWER_BOUNDS[idx]
            val hi = Fsrs6Parameters.UPPER_BOUNDS[idx]
            val safe = if (value.isFinite()) value else Fsrs6Parameters.DEFAULT_6_1_0[idx]
            safe.coerceIn(lo, hi)
        }

    companion object {
        const val DEFAULT_MIN_REVIEWS = 400
        const val MIN_LONG_TERM_EVAL_SAMPLES = 20
        const val DEFAULT_MAX_ITERATIONS = 55
        const val DEFAULT_LEARNING_RATE = 0.045
        const val DEFAULT_L2_REGULARIZATION = 1e-3
        private const val EARLY_STOP_PATIENCE = 10
        private const val PARAM_COUNT = 21
        private const val PROB_EPS = 1e-6
        private const val DAY_MS = 86_400_000L
    }
}
