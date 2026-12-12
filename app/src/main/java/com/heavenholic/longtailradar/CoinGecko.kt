package com.heavenholic.longtailradar

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * CoinGecko data layer. The API key NEVER ships in the APK:
 *  - If a proxy URL is configured (local.properties -> BuildConfig), calls go
 *    to that backend, which injects the key server-side (see proxy/).
 *  - Otherwise the app calls CoinGecko's keyless public endpoints, and on
 *    any failure (rate limit / offline) falls back to a clearly labeled
 *    sample fixture so the UI is never empty or misleading.
 */
object CoinGecko {
    private val base: String
        get() = BuildConfig.COINGECKO_PROXY_URL.ifBlank { "https://api.coingecko.com/api/v3" }

    val usingProxy: Boolean get() = BuildConfig.COINGECKO_PROXY_URL.isNotBlank()

    private fun get(path: String): String {
        // Keyless public API rate-limits bursts (HTTP 429): retry with backoff.
        var lastCode = 0
        for (attempt in 0..3) {
            if (attempt > 0) Thread.sleep(2_000L * attempt)
            val conn = URL(base + path).openConnection() as HttpURLConnection
            conn.connectTimeout = 12_000; conn.readTimeout = 12_000
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "LongTailRadarMobile/1.0 (CoinGecko Long Tail)")
            lastCode = conn.responseCode
            if (lastCode in 200..299) return conn.inputStream.bufferedReader().use { it.readText() }
            if (lastCode != 429) break
        }
        throw IllegalStateException("CoinGecko HTTP $lastCode")
    }

    private fun JSONObject.optDoubleOrNull(k: String): Double? =
        if (isNull(k)) null else optDouble(k, Double.NaN).takeUnless { it.isNaN() }

    /** Screen the Solana long tail: trending + solana-ecosystem markets + on-chain pools. */
    fun fetchLongTail(limit: Int = 40): List<Token> {
        // Essential call first, so a later rate limit only loses enrichment.
        val markets = JSONArray(
            get("/coins/markets?vs_currency=usd&category=solana-ecosystem" +
                "&order=market_cap_desc&per_page=100&page=1&price_change_percentage=24h,7d")
        )
        Thread.sleep(1_200)
        val trendingRank = mutableMapOf<String, Int>()
        runCatching {
            val coins = JSONObject(get("/search/trending")).optJSONArray("coins") ?: JSONArray()
            for (i in 0 until coins.length()) {
                val item = coins.getJSONObject(i).optJSONObject("item") ?: continue
                item.optString("id").takeIf { it.isNotBlank() }?.let { trendingRank[it] = i + 1 }
            }
        }
        // On-chain Solana trending pools, matched by base-token symbol.
        val pools = mutableMapOf<String, Triple<Double?, Int?, Int?>>()
        Thread.sleep(1_200)
        runCatching {
            val data = JSONObject(get("/onchain/networks/solana/trending_pools"))
                .optJSONArray("data") ?: JSONArray()
            for (i in 0 until data.length()) {
                val attr = data.getJSONObject(i).optJSONObject("attributes") ?: continue
                val name = attr.optString("name") // e.g. "BONK / SOL"
                val symbol = name.substringBefore("/").trim().uppercase()
                if (symbol.isBlank()) continue
                val tx = attr.optJSONObject("transactions")?.optJSONObject("h24")
                pools.putIfAbsent(
                    symbol,
                    Triple(
                        attr.optDoubleOrNull("reserve_in_usd"),
                        tx?.optInt("buys")?.takeIf { tx.has("buys") },
                        tx?.optInt("sells")?.takeIf { tx.has("sells") },
                    )
                )
            }
        }
        val out = mutableListOf<Token>()
        for (i in 0 until markets.length()) {
            val m = markets.getJSONObject(i)
            val mcap = m.optDoubleOrNull("market_cap")
            if (mcap == null || mcap > 250_000_000) continue // long tail only
            val symbol = m.optString("symbol").uppercase()
            val pool = pools[symbol]
            out += Token(
                id = m.optString("id"), symbol = symbol, name = m.optString("name"),
                priceUsd = m.optDoubleOrNull("current_price"),
                marketCapUsd = mcap, fdvUsd = m.optDoubleOrNull("fully_diluted_valuation"),
                volume24hUsd = m.optDoubleOrNull("total_volume"),
                priceChange24hPct = m.optDoubleOrNull("price_change_percentage_24h_in_currency")
                    ?: m.optDoubleOrNull("price_change_percentage_24h"),
                priceChange7dPct = m.optDoubleOrNull("price_change_percentage_7d_in_currency"),
                trendingRank = trendingRank[m.optString("id")],
                poolReserveUsd = pool?.first, poolBuys24h = pool?.second, poolSells24h = pool?.third,
            )
            if (out.size >= limit) break
        }
        if (out.isEmpty()) throw IllegalStateException("No long-tail tokens returned")
        return out
    }

    /** Look up one token by CoinGecko id, symbol, or pasted Solana mint via search. */
    fun lookup(query: String): Token? {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val search = JSONObject(get("/search?query=$q"))
        val coins = search.optJSONArray("coins") ?: return null
        if (coins.length() == 0) return null
        val id = coins.getJSONObject(0).optString("id")
        val arr = JSONArray(
            get("/coins/markets?vs_currency=usd&ids=$id&price_change_percentage=24h,7d")
        )
        if (arr.length() == 0) return null
        val m = arr.getJSONObject(0)
        return Token(
            id = m.optString("id"), symbol = m.optString("symbol").uppercase(),
            name = m.optString("name"), priceUsd = m.optDoubleOrNull("current_price"),
            marketCapUsd = m.optDoubleOrNull("market_cap"),
            fdvUsd = m.optDoubleOrNull("fully_diluted_valuation"),
            volume24hUsd = m.optDoubleOrNull("total_volume"),
            priceChange24hPct = m.optDoubleOrNull("price_change_percentage_24h_in_currency")
                ?: m.optDoubleOrNull("price_change_percentage_24h"),
            priceChange7dPct = m.optDoubleOrNull("price_change_percentage_7d_in_currency"),
        )
    }

    /** Labeled invented fixture — shown only when live data is unavailable. */
    fun fixture(): List<Token> = listOf(
        Token("sample-alpha", "ALPHA", "Sample Alpha", 1.24, 42e6, 55e6, 3.8e6, 6.2, 14.0, 3, 1.9e6, 4200, 3600, "sample-fixture"),
        Token("sample-delta", "DELTA", "Sample Delta", 0.86, 65e6, 70e6, 1.1e6, 1.8, 3.5, null, 4.2e6, 2100, 1950, "sample-fixture"),
        Token("sample-beta", "BETA", "Sample Beta", 0.12, 8.5e6, 40e6, 210e3, -4.1, -18.0, null, 320e3, 640, 910, "sample-fixture"),
        Token("sample-gamma", "GAMMA", "Sample Gamma", 0.004, 1.2e6, 1.3e6, 890e3, 112.0, 240.0, 1, 95e3, 9800, 1200, "sample-fixture"),
        Token("sample-epsilon", "EPS", "Sample Epsilon", 0.02, 300e3, 2.4e6, 18e3, -12.0, -30.0, null, 22e3, 140, 260, "sample-fixture"),
    )
}
