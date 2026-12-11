# LongTail Radar Mobile 🛰

Native Android app (Kotlin, no WebView/PWA) that screens long-tail Solana
tokens with CoinGecko data and ranks them by evidence, not hype. Built for
the CoinGecko Long Tail hackathon — **Seeker (Mobile Apps)** track.

**Installable APK:** [GitHub Release v1.0.0](https://github.com/febry10/longtail-radar-mobile/releases/tag/v1.0.0)
(debug-signed APK; enable "install unknown apps" on Seeker/Android).

## Screenshots

| Radar | Scan detail | Alerts | Wallet (MWA) |
|---|---|---|---|
| ![Radar](docs/screenshots/radar.png) | ![Scan](docs/screenshots/scan.png) | ![Alerts](docs/screenshots/alerts.png) | ![Wallet](docs/screenshots/wallet.png) |

## What it does

- **Radar** — live screen of Solana-ecosystem tokens with market cap ≤ $250M,
  ranked by an evidence-first score (0–100) with confidence and risk flags.
- **Scan** — paste a mint address, symbol, or name to score one token.
- **Alerts** — local watchlist; flags tokens whose |24h move| crosses your
  threshold on refresh. Stored on-device only.
- **Wallet** — Mobile Wallet Adapter connect + sign-message to prove
  ownership. No transactions are ever sent and no funds move.

## How CoinGecko is used

CoinGecko is the app's only market-data source:

| Endpoint | Used for |
|---|---|
| `/search/trending` | attention signal (trending rank) |
| `/coins/markets?category=solana-ecosystem` | mcap, FDV, volume, 24h/7d change; long-tail filter (≤ $250M) |
| `/onchain/networks/solana/trending_pools` | real pool reserve (liquidity) + buy/sell flow balance |
| `/search` + `/coins/markets?ids=` | single-token scan |

Scoring weights: liquidity 26%, turnover 20%, momentum (pump-damped) 14%,
dilution (mcap/FDV) 14%, attention 12%, flow balance 14%. Missing data
lowers **confidence** instead of inflating the score; ranking is
confidence-weighted so thin data cannot top the board. Risk flags (thin
pool, one-sided flow, unlock overhang, pump territory) print next to every
score.

**API key safety:** no key ships in the APK or this repo. By default the app
calls CoinGecko's keyless public endpoints and falls back to a clearly
labeled sample fixture when rate-limited/offline. For production, deploy
[`proxy/`](proxy/) (Cloudflare Worker) with the key as a server-side secret
and set `coingecko.proxy.url` in `local.properties` — see `.env.example`.

Data by [CoinGecko](https://www.coingecko.com). Screening aid only, not
financial advice.

## How Solana Mobile is used

- Official **Mobile Wallet Adapter** client library
  (`com.solanamobile:mobile-wallet-adapter-clientlib-ktx:2.0.8`).
- `MobileWalletAdapter.connect()` authorizes via the device wallet
  (Seeker's built-in wallet or any MWA wallet), chain `Solana.Mainnet`.
- `signMessagesDetached()` signs a plain-text ownership message; the app
  shows the connected base58 address and signature result.
- `NoWalletFound` is handled gracefully with an in-app explanation.

## Setup / build

Requirements: JDK 17, Android SDK 34, Gradle 8.7.

```bash
cp .env.example .env        # reference only; no key needed to build/run
echo "sdk.dir=$ANDROID_HOME" > local.properties
# optional proxy: echo "coingecko.proxy.url=https://your-worker.workers.dev" >> local.properties
gradle assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

CI builds the APK on every push (`.github/workflows/build.yml`).

## Limitations (honest)

- Pool matching between markets and on-chain pools is by symbol; a stable
  address join would be better.
- Keyless public endpoints are rate-limited; the labeled sample fixture is
  shown when live data is unavailable, and the UI says so.
- Alerts are checked on refresh, not via background push.
- Heuristic score, not yet live-validated as a predictor.

## License

MIT — see [LICENSE](LICENSE).
