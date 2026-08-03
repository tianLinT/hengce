# Hengce Quant WeChat Mini Program

This project is the native WeChat Mini Program counterpart of `smart-admin-mobile`.
It is an independent Vue 3 + uni-app project and reuses the existing Java backend.

## Feature mapping

- Login and encrypted password submission
- Home dashboard, indices, portfolio and risk gate
- Watchlist groups, quotes and intraday charts
- Daily and intraday security decisions
- Existing positions and paper account summary
- Market analysis, capital flow, heat, changes and limit review
- News, financial flashes and company research
- Security center, candidate pool, strategies and signals
- Paper trading, runtime monitoring and small-capital validation

## Prerequisites

1. Complete ICP filing for `hengce.cloud`.
2. Keep `https://hengce.cloud` certificate valid.
3. Add `https://hengce.cloud` to WeChat Mini Program request and download domains.
4. Replace the empty `mp-weixin.appid` in `src/manifest.json` with the actual AppID.
5. Replace `touristappid` in `project.config.json` when importing into WeChat DevTools.

## Development

```bash
npm install
npm run dev:mp-weixin
```

Import `dist/dev/mp-weixin` into WeChat DevTools.

Local development uses `http://127.0.0.1:1024`. Disable domain validation in WeChat
DevTools only for local debugging. Real-device preview must use a configured HTTPS domain.

## Production build

```bash
npm run build:mp-weixin
```

Import or upload `dist/build/mp-weixin` in WeChat DevTools.

## Platform differences

- External financial-news links are copied to the clipboard because Mini Programs cannot
  open arbitrary third-party websites.
- CSV exports are downloaded and saved to Mini Program local storage.
- The intraday chart uses a native Mini Program canvas rather than browser ECharts.
- Backend, MySQL, Redis and AKShare deployment remain unchanged.

The application is for personal research and strategy validation. It does not provide
broker order placement, managed accounts or public securities advisory services.
