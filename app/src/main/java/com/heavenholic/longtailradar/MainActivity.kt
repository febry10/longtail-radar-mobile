package com.heavenholic.longtailradar

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.solana.mobilewalletadapter.clientlib.ActivityResultSender
import com.solana.mobilewalletadapter.clientlib.ConnectionIdentity
import com.solana.mobilewalletadapter.clientlib.MobileWalletAdapter
import com.solana.mobilewalletadapter.clientlib.Solana
import com.solana.mobilewalletadapter.clientlib.TransactionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * LongTail Radar Mobile — native Android (Kotlin) Seeker-track app.
 * Radar: evidence-scored long-tail Solana tokens from CoinGecko.
 * Alerts: local price-move watchlist. Wallet: Mobile Wallet Adapter
 * connect + sign-message (no transactions, no funds ever move).
 */
class MainActivity : ComponentActivity() {
    private val bg = Color.parseColor("#0B1020")
    private val card = Color.parseColor("#151C33")
    private val teal = Color.parseColor("#2DD4BF")
    private val yellow = Color.parseColor("#FACC15")
    private val txt = Color.parseColor("#E5E7EB")
    private val muted = Color.parseColor("#94A3B8")
    private val red = Color.parseColor("#F87171")

    private lateinit var content: LinearLayout
    private lateinit var status: TextView
    private var scored: List<Scored> = emptyList()
    private var liveData = false
    private var walletAddress: String? = null
    private var walletPubKey: ByteArray? = null

    // Mobile Wallet Adapter (official Solana Mobile clientlib).
    // Must register before STARTED, otherwise connect crashes.
    private val sender = ActivityResultSender(this)
    private val walletAdapter by lazy {
        MobileWalletAdapter(
            ConnectionIdentity(
                identityUri = Uri.parse("https://github.com/febry10/longtail-radar-mobile"),
                iconUri = Uri.parse("favicon.ico"),
                identityName = "LongTail Radar",
            )
        ).apply { blockchain = Solana.Mainnet }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(bg)
        }
        root.addView(TextView(this).apply {
            text = "🛰 LongTail Radar"; textSize = 24f; setTextColor(txt)
            typeface = Typeface.DEFAULT_BOLD; setPadding(48, 56, 48, 0)
        })
        root.addView(TextView(this).apply {
            text = "Evidence first, hype last · Data by CoinGecko"
            textSize = 13f; setTextColor(muted); setPadding(48, 4, 48, 12)
        })
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(32, 0, 32, 8) }
        listOf("Radar" to { showRadar() }, "Alerts" to { showAlerts() }, "Wallet" to { showWallet() })
            .forEach { (label, action) ->
                tabs.addView(Button(this).apply {
                    text = label; setTextColor(bg); setBackgroundColor(teal)
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(8, 0, 8, 0) }
                    setOnClickListener { action() }
                })
            }
        root.addView(tabs)
        status = TextView(this).apply { textSize = 12f; setTextColor(muted); setPadding(48, 4, 48, 4) }
        root.addView(status)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 8, 32, 32) }
        root.addView(ScrollView(this).apply { addView(content) })
        setContentView(root)
        refresh()
    }

    private fun refresh() {
        status.text = "Loading CoinGecko long-tail screen…"
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { CoinGecko.fetchLongTail() }
            }
            result.onSuccess { tokens ->
                liveData = true; scored = Scorer.rank(tokens)
                status.text = "LIVE CoinGecko data · ${tokens.size} long-tail Solana tokens" +
                    if (CoinGecko.usingProxy) " · via proxy" else " · keyless public API"
            }.onFailure {
                liveData = false; scored = Scorer.rank(CoinGecko.fixture())
                status.text = "Live data unavailable (${it.message}) — showing labeled SAMPLE fixture"
            }
            showRadar()
        }
    }

    private fun cardView(block: LinearLayout.() -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(card)
            setPadding(36, 28, 36, 28)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 10, 0, 10) }
            block()
        }

    private fun tv(s: String, size: Float = 14f, color: Int = txt, bold: Boolean = false) =
        TextView(this).apply {
            text = s; textSize = size; setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun fmtUsd(v: Double?): String = when {
        v == null -> "—"; v >= 1e6 -> "$%.1fM".format(v / 1e6)
        v >= 1e3 -> "$%.1fk".format(v / 1e3); else -> "$%.2f".format(v)
    }

    private fun showRadar() {
        content.removeAllViews()
        val searchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val input = EditText(this).apply {
            hint = "Paste mint / symbol / name"; setTextColor(txt); setHintTextColor(muted)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        searchRow.addView(input)
        searchRow.addView(Button(this).apply {
            text = "Scan"; setTextColor(bg); setBackgroundColor(yellow)
            setOnClickListener {
                val q = input.text.toString().trim(); if (q.isEmpty()) return@setOnClickListener
                status.text = "Scanning $q on CoinGecko…"
                lifecycleScope.launch {
                    val found = withContext(Dispatchers.IO) { runCatching { CoinGecko.lookup(q) }.getOrNull() }
                    if (found == null) status.text = "Not found on CoinGecko: $q"
                    else { scored = listOf(Scorer.score(found)) + scored; status.text = "Scanned ${found.symbol}"; showRadar() }
                }
            }
        })
        content.addView(searchRow)
        content.addView(Button(this).apply {
            text = "↻ Refresh live screen"; setTextColor(bg); setBackgroundColor(teal)
            setOnClickListener { refresh() }
        })
        if (!liveData) content.addView(tv("⚠ SAMPLE fixture (invented tokens) — connect to load live CoinGecko data", 12f, yellow))
        scored.forEachIndexed { i, s ->
            val t = s.token
            content.addView(cardView {
                addView(tv("#${i + 1}  ${t.symbol} — ${t.name}", 17f, txt, true))
                addView(tv("Score ${s.score} / 100 · confidence ${s.confidence}", 15f, teal, true))
                addView(tv("mcap ${fmtUsd(t.marketCapUsd)} · vol24h ${fmtUsd(t.volume24hUsd)} · pool ${fmtUsd(t.poolReserveUsd)} · 24h ${t.priceChange24hPct?.let { "%+.1f%%".format(it) } ?: "—"}", 13f, muted))
                s.flags.forEach { addView(tv("⚠ $it", 12f, yellow)) }
                addView(Button(this@MainActivity).apply {
                    text = "＋ Alert if |24h| ≥ 20%"; setTextColor(bg); setBackgroundColor(teal)
                    setOnClickListener { addAlert(t.symbol, 20.0); Toast.makeText(this@MainActivity, "Alert saved for ${t.symbol}", Toast.LENGTH_SHORT).show() }
                })
            })
        }
        content.addView(tv("Screening aid only, not financial advice. Verify on CoinGecko before acting.", 11f, muted))
    }

    // ---- Alerts (local watchlist, checked against the latest screen) ----
    private fun prefs() = getSharedPreferences("alerts", Context.MODE_PRIVATE)
    private fun loadAlerts(): MutableList<Pair<String, Double>> {
        val arr = JSONArray(prefs().getString("list", "[]"))
        return MutableList(arr.length()) {
            val o = arr.getJSONObject(it); o.getString("symbol") to o.getDouble("threshold")
        }
    }
    private fun addAlert(symbol: String, threshold: Double) {
        val list = loadAlerts(); if (list.none { it.first == symbol }) list += symbol to threshold
        val arr = JSONArray(); list.forEach { arr.put(JSONObject().put("symbol", it.first).put("threshold", it.second)) }
        prefs().edit().putString("list", arr.toString()).apply()
    }

    private fun showAlerts() {
        content.removeAllViews()
        content.addView(tv("Price-move alerts", 18f, txt, true))
        content.addView(tv("Checked against the latest CoinGecko screen on refresh. Stored locally only.", 12f, muted))
        val alerts = loadAlerts()
        if (alerts.isEmpty()) content.addView(tv("No alerts yet — add one from the Radar tab.", 14f, muted))
        alerts.forEach { (symbol, threshold) ->
            val hit = scored.firstOrNull { it.token.symbol == symbol }
            val change = hit?.token?.priceChange24hPct
            val triggered = change != null && kotlin.math.abs(change) >= threshold
            content.addView(cardView {
                addView(tv("$symbol — alert at |24h| ≥ ${threshold.toInt()}%", 15f, txt, true))
                addView(tv(
                    when {
                        change == null -> "not in current screen"
                        triggered -> "🔔 TRIGGERED — 24h ${"%+.1f%%".format(change)}"
                        else -> "24h ${"%+.1f%%".format(change)} — not triggered"
                    }, 13f, if (triggered) red else muted))
            })
        }
    }

    // ---- Wallet: Mobile Wallet Adapter connect + sign message ----
    private fun showWallet() {
        content.removeAllViews()
        content.addView(tv("Solana wallet", 18f, txt, true))
        content.addView(tv(
            "Connect with Mobile Wallet Adapter (Seeker / any MWA wallet). " +
            "Signing proves ownership only — no transaction, no funds move.", 12f, muted))
        content.addView(cardView {
            addView(tv(walletAddress?.let { "Connected:\n$it" } ?: "Not connected", 14f, if (walletAddress != null) teal else muted, walletAddress != null))
        })
        content.addView(Button(this).apply {
            text = if (walletAddress == null) "Connect wallet" else "Reconnect wallet"
            setTextColor(bg); setBackgroundColor(teal)
            setOnClickListener { connectWallet() }
        })
        content.addView(Button(this).apply {
            text = "Sign message (prove ownership)"
            setTextColor(bg); setBackgroundColor(yellow); isEnabled = walletAddress != null
            setOnClickListener { signMessage() }
        })
        content.addView(tv("No MWA wallet installed? Install a Solana Mobile wallet (e.g. on Seeker) and retry — the app reports NoWalletFound instead of crashing.", 11f, muted))
    }

    private fun connectWallet() {
        status.text = "Opening wallet…"
        lifecycleScope.launch {
            when (val result = walletAdapter.connect(sender)) {
                is TransactionResult.Success -> {
                    val account = result.authResult.accounts.firstOrNull()
                    walletPubKey = account?.publicKey
                    walletAddress = account?.publicKey?.let { base58(it) }
                    status.text = "Wallet connected"
                }
                is TransactionResult.NoWalletFound -> status.text = "No MWA wallet found on this device"
                is TransactionResult.Failure -> status.text = "Connect failed: ${result.message}"
            }
            showWallet()
        }
    }

    private fun signMessage() {
        val pubKey = walletPubKey ?: return
        val message = "LongTail Radar: I own this wallet. Evidence first, hype last."
        status.text = "Asking wallet to sign…"
        lifecycleScope.launch {
            val result = walletAdapter.transact(sender) {
                signMessagesDetached(arrayOf(message.toByteArray(Charsets.UTF_8)), arrayOf(pubKey))
            }
            status.text = when (result) {
                is TransactionResult.Success -> "✅ Signature received from wallet"
                is TransactionResult.NoWalletFound -> "No MWA wallet found on this device"
                is TransactionResult.Failure -> "Sign failed: ${result.message}"
            }
            showWallet()
        }
    }

    private fun base58(bytes: ByteArray): String {
        val alphabet = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
        var zeros = 0; while (zeros < bytes.size && bytes[zeros].toInt() == 0) zeros++
        val digits = mutableListOf<Int>()
        for (b in bytes) {
            var carry = b.toInt() and 0xff
            for (i in digits.indices) { carry += digits[i] shl 8; digits[i] = carry % 58; carry /= 58 }
            while (carry > 0) { digits += carry % 58; carry /= 58 }
        }
        return "1".repeat(zeros) + digits.reversed().joinToString("") { alphabet[it].toString() }
    }
}
