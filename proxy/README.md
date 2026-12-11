# CoinGecko proxy
Deploy: `wrangler deploy worker.js` then `wrangler secret put COINGECKO_API_KEY`.
Set the worker URL in `local.properties`: `coingecko.proxy.url=https://<worker>.workers.dev`
Only `/search`, `/coins/markets`, `/onchain/networks/solana/*` are forwarded.
