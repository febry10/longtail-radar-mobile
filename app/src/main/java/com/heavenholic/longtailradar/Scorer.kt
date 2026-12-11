package com.heavenholic.longtailradar

import kotlin.math.abs
import kotlin.math.roundToInt

/** One token as seen by the scorer. Null = signal not observed. */
data class Token(
    val id: String,
    val symbol: String,
    val name: String,
    val priceUsd: Double? = null,
    val marketCapUsd: Double? = null,
    val fdvUsd: Double? = null,
    val volume24hUsd: Double? = null,
    val priceChange24hPct: Double? = null,
    val priceChange7dPct: Double? = null,
    val trendingRank: Int? = null,
    val poolReserveUsd: Double? = null,
    val poolBuys24h: Int? = null,
    val poolSells24h: Int? = null,
    val source: String = "coingecko",
)

data class Scored(
    val token: Token,
    val score: Double,          // 0..100 evidence score
    val confidence: Double,     // 0..1 fraction of signals actually observed
    val flags: List<String>,
    val signals: Map<String, Double>,
)

/**
 * Evidence-first scoring, rewritten for mobile from the LongTail Radar
 * research model. Principles: every point traces to an observable signal;
 * missing data lowers confidence instead of inflating the score; risk flags
 * print next to the score. Screening aid only — not financial advice.
 */
object Scorer {
    val WEIGHTS = linkedMapOf(
        "liquidity" to 0.26, "turnover" to 0.20, "momentum" to 0.14,
        "dilution" to 0.14, "attention" to 0.12, "flowBalance" to 0.14,
    )

    private fun clamp01(x: Double) = x.coerceIn(0.0, 1.0)
    private fun saturate(x: Double, half: Double) = if (x > 0) x / (x + half) else 0.0

    private fun momentum(change24h: Double?, change7d: Double?): Double {
        val c = change24h ?: 0.0
        // Healthy drift beats vertical pumps: peak near +8%/24h, decay beyond.
        val drift = if (c <= 8) clamp01((c + 15) / 23) else clamp01(1 - (c - 8) / 120)
        val weekly = if (change7d == null) drift else clamp01((change7d + 30) / 70)
        return 0.65 * drift + 0.35 * weekly
    }

    fun score(t: Token): Scored {
        val signals = mutableMapOf<String, Double>()
        val flags = mutableListOf<String>()
        var observed = 0

        val reserve = t.poolReserveUsd
        if (reserve != null) {
            signals["liquidity"] = saturate(reserve, 250_000.0); observed++
            if (reserve < 25_000) flags += "thin pool reserve (<\$25k) — exit slippage risk"
        } else if (t.marketCapUsd != null) {
            signals["liquidity"] = 0.6 * saturate(t.marketCapUsd, 5_000_000.0)
            flags += "no pool data — liquidity estimated from market cap"
        } else { signals["liquidity"] = 0.0; flags += "no liquidity data" }

        if (t.volume24hUsd != null && t.marketCapUsd != null && t.marketCapUsd > 0) {
            val turnover = t.volume24hUsd / t.marketCapUsd
            signals["turnover"] = saturate(turnover, 0.08); observed++
            if (turnover > 1.5) flags += "turnover >150% of mcap — possible wash/churn"
            if (turnover < 0.002) flags += "near-zero turnover — stale market"
        } else { signals["turnover"] = 0.0; flags += "no volume/mcap data" }

        if (t.priceChange24hPct != null || t.priceChange7dPct != null) {
            signals["momentum"] = momentum(t.priceChange24hPct, t.priceChange7dPct); observed++
            if ((t.priceChange24hPct ?: 0.0) > 80) flags += "+80%/24h — pump territory, size down"
            if ((t.priceChange24hPct ?: 0.0) < -35) flags += "-35%/24h — falling knife"
        } else signals["momentum"] = 0.3

        if (t.fdvUsd != null && t.marketCapUsd != null && t.fdvUsd > 0) {
            val ratio = t.marketCapUsd / t.fdvUsd
            signals["dilution"] = clamp01(ratio); observed++
            if (ratio < 0.25) flags += "mcap <25% of FDV — heavy unlock overhang"
        } else { signals["dilution"] = 0.4; flags += "no FDV data" }

        if (t.trendingRank != null) {
            signals["attention"] = clamp01(1 - (t.trendingRank - 1) / 15.0); observed++
        } else signals["attention"] = 0.15

        val buys = t.poolBuys24h; val sells = t.poolSells24h
        if (buys != null && sells != null && buys + sells > 0) {
            val balance = buys.toDouble() / (buys + sells)
            signals["flowBalance"] = clamp01(1 - abs(balance - 0.55) / 0.45); observed++
            if (balance > 0.85) flags += "buys >85% of pool txs — one-sided flow"
            if (balance < 0.3) flags += "sells dominate pool txs"
        } else signals["flowBalance"] = 0.35

        var raw = 0.0
        for ((k, w) in WEIGHTS) raw += w * (signals[k] ?: 0.0)
        val confidence = observed.toDouble() / WEIGHTS.size
        val score = (raw * 1000).roundToInt() / 10.0
        return Scored(t, score, (confidence * 100).roundToInt() / 100.0, flags, signals)
    }

    /** Rank by confidence-weighted score so thin data cannot top the board. */
    fun rank(tokens: List<Token>): List<Scored> =
        tokens.map { score(it) }
            .sortedByDescending { it.score * (0.5 + 0.5 * it.confidence) }
}
