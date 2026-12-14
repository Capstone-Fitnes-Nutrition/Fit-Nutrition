package sheridan.dheripu.fitnutrition.model.recommendation.research

import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Bayesian linear regression with Thompson sampling, the learner used by Personalized
 * HeartSteps (Liao et al. 2020, doi 10.1145/3381007).
 *
 * The weights start at a prior taken from offline training (the population model) and move
 * slowly toward each user's own likes and skips as feedback arrives. [sample] can draw a
 * weight vector from the posterior (Thompson sampling), but both engines call it with an
 * explore scale of 0, so they use the posterior mean: replaying real lifters' logs showed
 * exploration made picks worse (ml/results/workout_engine_eval.json).
 *
 * State is the posterior precision matrix P (d×d) and the vector b; the posterior mean is P⁻¹b.
 */
class BayesianLinearLearner private constructor(
    val dimension: Int,
    private val precision: Array<DoubleArray>,
    private val b: DoubleArray,
    private val noiseVariance: Double
) {
    /** Posterior mean of the weights. */
    fun mean(): DoubleArray = solve(precision, b)

    /** Adds one observation: features [x] were shown and earned [reward] (0..1). */
    fun update(x: DoubleArray, reward: Double) {
        require(x.size == dimension) { "Expected $dimension features, got ${x.size}" }
        for (i in 0 until dimension) {
            for (j in 0 until dimension) precision[i][j] += x[i] * x[j] / noiseVariance
            b[i] += x[i] * reward / noiseVariance
        }
    }

    /**
     * One draw from N(mean, exploreScale · P⁻¹). [exploreScale] below 1 tempers exploration;
     * 0.1 was best in the simulated-user test (ml/workouts/simulate_users.py).
     */
    fun sample(random: Random, exploreScale: Double = DEFAULT_EXPLORE_SCALE): DoubleArray {
        val mu = mean()
        if (exploreScale <= 0.0) return mu
        // Covariance = exploreScale · P⁻¹. With P = LLᵀ, a draw is mu + sqrt(scale) · L⁻ᵀ z.
        val lower = cholesky(precision)
        val z = DoubleArray(dimension) { gaussian(random) }
        val y = backSubstituteTransposed(lower, z)
        val scale = sqrt(exploreScale)
        return DoubleArray(dimension) { mu[it] + scale * y[it] }
    }

    /** Flattened state (P row-major, then b) so it can be stored per user. */
    fun toArray(): DoubleArray =
        DoubleArray(dimension * dimension + dimension).also { out ->
            for (i in 0 until dimension) for (j in 0 until dimension) {
                out[i * dimension + j] = precision[i][j]
            }
            for (i in 0 until dimension) out[dimension * dimension + i] = b[i]
        }

    fun copy(): BayesianLinearLearner = BayesianLinearLearner(
        dimension, Array(dimension) { precision[it].copyOf() }, b.copyOf(), noiseVariance
    )

    companion object {
        const val DEFAULT_NOISE_VARIANCE = 0.25
        /** Default when a caller asks for a draw; both engines pass 0 (no exploration). */
        const val DEFAULT_EXPLORE_SCALE = 0.1

        /**
         * A learner whose prior mean is [priorMean] with per-weight prior precision
         * [priorPrecision] (higher = more confident in the offline weight).
         */
        fun fromPrior(
            priorMean: DoubleArray,
            priorPrecision: DoubleArray,
            noiseVariance: Double = DEFAULT_NOISE_VARIANCE
        ): BayesianLinearLearner {
            require(priorMean.size == priorPrecision.size)
            val d = priorMean.size
            val p = Array(d) { i -> DoubleArray(d) { j -> if (i == j) priorPrecision[i] else 0.0 } }
            val b = DoubleArray(d) { priorPrecision[it] * priorMean[it] }
            return BayesianLinearLearner(d, p, b, noiseVariance)
        }

        fun fromArray(
            state: DoubleArray,
            dimension: Int,
            noiseVariance: Double = DEFAULT_NOISE_VARIANCE
        ): BayesianLinearLearner {
            require(state.size == dimension * dimension + dimension) { "Bad learner state size" }
            val p = Array(dimension) { i -> DoubleArray(dimension) { j -> state[i * dimension + j] } }
            val b = DoubleArray(dimension) { state[dimension * dimension + it] }
            return BayesianLinearLearner(dimension, p, b, noiseVariance)
        }

        internal fun cholesky(a: Array<DoubleArray>): Array<DoubleArray> {
            val n = a.size
            val l = Array(n) { DoubleArray(n) }
            for (i in 0 until n) {
                for (j in 0..i) {
                    var sum = a[i][j]
                    for (k in 0 until j) sum -= l[i][k] * l[j][k]
                    if (i == j) {
                        l[i][i] = sqrt(sum.coerceAtLeast(1e-12))
                    } else {
                        l[i][j] = sum / l[j][j]
                    }
                }
            }
            return l
        }

        /** Solves Lᵀ y = z for y. */
        private fun backSubstituteTransposed(l: Array<DoubleArray>, z: DoubleArray): DoubleArray {
            val n = z.size
            val y = DoubleArray(n)
            for (i in n - 1 downTo 0) {
                var sum = z[i]
                for (k in i + 1 until n) sum -= l[k][i] * y[k]
                y[i] = sum / l[i][i]
            }
            return y
        }

        /** Solves A x = rhs for symmetric positive-definite A, via Cholesky. */
        internal fun solve(a: Array<DoubleArray>, rhs: DoubleArray): DoubleArray {
            val l = cholesky(a)
            val n = rhs.size
            val y = DoubleArray(n)
            for (i in 0 until n) {
                var sum = rhs[i]
                for (k in 0 until i) sum -= l[i][k] * y[k]
                y[i] = sum / l[i][i]
            }
            return backSubstituteTransposed(l, y)
        }

        private fun gaussian(random: Random): Double {
            // Box-Muller
            val u1 = random.nextDouble().coerceAtLeast(1e-12)
            val u2 = random.nextDouble()
            return sqrt(-2.0 * kotlin.math.ln(u1)) * kotlin.math.cos(2.0 * Math.PI * u2)
        }
    }
}
