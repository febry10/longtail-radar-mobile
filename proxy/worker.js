// CoinGecko proxy (Cloudflare Worker). The API key lives ONLY as a server
// secret:  wrangler secret put COINGECKO_API_KEY
// The Android app calls this worker; no key ever ships in the APK/repo.
const ALLOWED = [/^\/search/, /^\/coins\/markets/, /^\/onchain\/networks\/solana\//];
export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    if (!ALLOWED.some((r) => r.test(url.pathname)))
      return new Response("not allowed", { status: 403 });
    const upstream = "https://api.coingecko.com/api/v3" + url.pathname + url.search;
    const res = await fetch(upstream, {
      headers: { "x-cg-demo-api-key": env.COINGECKO_API_KEY, accept: "application/json" },
    });
    return new Response(res.body, { status: res.status, headers: { "content-type": "application/json" } });
  },
};
