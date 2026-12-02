# ApexQuant — Autonomous AI Day Trading & Quantitative Research Workstation (Android)

ApexQuant is a production-grade, high-frequency Android trading workstation built in Kotlin & Jetpack Compose with real-time WebSocket market feeds, a 1,000-symbol technical scanner, an 11-agent AI orchestration architecture, Time Machine historical backtesting, 10,000-run Monte Carlo simulation, strict risk guardrails, paper trading + Alpaca broker integration, and an interactive AI trading terminal.

## Architecture Overview

- **UI Layer (Jetpack Compose + Material 3 Dark Terminal)**:
  - Custom 60fps hardware-accelerated `Canvas` candlestick chart with EMA(9/21), SMA(50), VWAP, RSI(14), MACD(12,26,9), pinch-zoom/pan, crosshair inspection, and Level-2 orderbook depth ladder.
  - Adaptive layout supporting `Compact` (phones), `Medium` (foldables), and `Expanded` (tablets/DeX) via `NavigationBar` / `NavigationRail`.
- **Real-Time Market Data & WebSocket Engine (`com.example.data.network`)**:
  - **Live Crypto WebSockets (Zero Key Required)**: Connects directly to **Coinbase Exchange WebSocket** (`wss://ws-feed.exchange.coinbase.com`) and **Kraken WebSocket v2** (`wss://ws.kraken.com/v2`) for live tick prices, bid/ask spread, 24h volume, and Level-2 depth with microsecond ingestion latency tracking.
  - **Multi-Timeframe Historical OHLCV**: Real candle fetches via Coinbase Exchange REST, Kraken Public OHLC REST, and Yahoo Finance Chart API (`1m`, `5m`, `15m`, `30m`, `1h`, `4h`, `1d`). Delayed or offline feeds are always explicitly badged (`LIVE WS`, `DELAYED 15M`, `OFFLINE`).
  - **Optional Equities/News/Broker Feeds**: Configurable via AI Studio Secrets / `.env` (`FINNHUB_API_KEY`, `ALPACA_API_KEY`, `ALPACA_SECRET_KEY`).
- **11-Agent AI Architecture (`com.example.domain.agents` + `AiRepository`)**:
  - Central AI Orchestrator coordinates 11 specialized agents (Chart Scanner, News Monitor, Entry Finder, Exit Planner, Risk Manager, Budget Manager, Order Executor, Price Alert, Earnings Analyzer, Market Trend, Trade Performance) with individual status, inputs, outputs, structured logs, and metrics.
  - All generative synthesis calls route through `AiRepository`. When Firebase is not enabled, `PlaceholderAiRepository` clearly labels sample agent responses and informs the operator that Gemini AI Logic requires Firebase.
- **Persistence & Migrations (`com.example.data.local`)**:
  - **Room Database** (`AppDatabase`, v2 with explicit `MIGRATION_1_2`) storing accounts, open positions, orders, trade journal entries, risk configuration, price alerts, 1,000-symbol universe watchlist, backtest runs, and Monte Carlo runs.
  - **DataStore Preferences** for terminal preferences and feed settings.
- **Quantitative Engines (`com.example.domain.quant`)**:
  - `TechnicalIndicatorEngine`: RSI(14), MACD(12,26,9), EMA, SMA, VWAP, ATR, Bollinger Bands, Candlestick patterns, Support/Resistance, Market Structure.
  - `RiskEngine`: Position sizing calculator, stop-loss validation, max daily loss, max drawdown, portfolio exposure limit, correlation check, daily trade limit, and Emergency Trading Lock.
  - `BacktestEngine` (Time Machine): Replay historical candles without look-ahead bias, including configurable maker/taker fees (bps) and slippage (bps).
  - `MonteCarloEngine`: Parallelized 1,000–10,000+ trade sequence & path simulations with target-first, stop-first, neither probability, expected return, max drawdown, profit factor, and risk of ruin.

## Setup & Secrets Configuration

1. Open the **Secrets panel in AI Studio** (or create a local `.env` from `.env.example` — never commit `.env`).
2. Optional keys:
   - `FINNHUB_API_KEY`: Enables real-time US Equities WebSocket ticks, company news, and earnings calendar.
   - `ALPACA_API_KEY` & `ALPACA_SECRET_KEY`: Enables Alpaca Paper/Live broker order routing (Live trading is disabled by default and requires explicit two-step authorization).
3. Build & run unit + Robolectric tests:
   ```bash
   gradle :app:testDebugUnitTest
   gradle :app:assembleDebug
   ```
4. CI/CD is configured in `.github/workflows/android-ci-cd.yml`.
