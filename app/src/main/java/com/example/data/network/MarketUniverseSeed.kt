package com.example.data.network

import com.example.data.local.WatchlistSymbolEntity
import com.example.domain.model.AssetClass

object MarketUniverseSeed {
    fun defaultSymbols(): List<WatchlistSymbolEntity> = listOf(
        // Crypto - Live WebSocket (Coinbase Exchange + Kraken)
        WatchlistSymbolEntity("BTC-USD", "Bitcoin / USD", AssetClass.CRYPTO.name, "COINBASE WS", true),
        WatchlistSymbolEntity("ETH-USD", "Ethereum / USD", AssetClass.CRYPTO.name, "COINBASE WS", true),
        WatchlistSymbolEntity("SOL-USD", "Solana / USD", AssetClass.CRYPTO.name, "COINBASE WS", true),
        WatchlistSymbolEntity("XRP-USD", "Ripple / USD", AssetClass.CRYPTO.name, "COINBASE WS", true),
        WatchlistSymbolEntity("AVAX-USD", "Avalanche / USD", AssetClass.CRYPTO.name, "COINBASE WS", true),
        WatchlistSymbolEntity("LINK-USD", "Chainlink / USD", AssetClass.CRYPTO.name, "COINBASE WS", true),
        WatchlistSymbolEntity("DOGE-USD", "Dogecoin / USD", AssetClass.CRYPTO.name, "COINBASE WS", true),
        WatchlistSymbolEntity("ADA-USD", "Cardano / USD", AssetClass.CRYPTO.name, "COINBASE WS", true),
        WatchlistSymbolEntity("DOT-USD", "Polkadot / USD", AssetClass.CRYPTO.name, "COINBASE WS", true),
        WatchlistSymbolEntity("LTC-USD", "Litecoin / USD", AssetClass.CRYPTO.name, "COINBASE WS", true),
        WatchlistSymbolEntity("SUI-USD", "Sui / USD", AssetClass.CRYPTO.name, "COINBASE WS", true),
        WatchlistSymbolEntity("NEAR-USD", "NEAR Protocol / USD", AssetClass.CRYPTO.name, "COINBASE WS", true),

        // US Equities (Finnhub WS if configured, else Yahoo Delayed 15M)
        WatchlistSymbolEntity("NVDA", "NVIDIA Corp.", AssetClass.STOCK.name, "NASDAQ", true),
        WatchlistSymbolEntity("AAPL", "Apple Inc.", AssetClass.STOCK.name, "NASDAQ", true),
        WatchlistSymbolEntity("MSFT", "Microsoft Corp.", AssetClass.STOCK.name, "NASDAQ", true),
        WatchlistSymbolEntity("TSLA", "Tesla Inc.", AssetClass.STOCK.name, "NASDAQ", true),
        WatchlistSymbolEntity("AMD", "Advanced Micro Devices", AssetClass.STOCK.name, "NASDAQ", true),
        WatchlistSymbolEntity("META", "Meta Platforms", AssetClass.STOCK.name, "NASDAQ", true),
        WatchlistSymbolEntity("AMZN", "Amazon.com Inc.", AssetClass.STOCK.name, "NASDAQ", true),
        WatchlistSymbolEntity("PLTR", "Palantir Technologies", AssetClass.STOCK.name, "NASDAQ", true),
        WatchlistSymbolEntity("COIN", "Coinbase Global", AssetClass.STOCK.name, "NASDAQ", true),
        WatchlistSymbolEntity("JPM", "JPMorgan Chase", AssetClass.STOCK.name, "NYSE", true),

        // ETFs
        WatchlistSymbolEntity("SPY", "SPDR S&P 500 ETF", AssetClass.ETF.name, "NYSE ARCA", true),
        WatchlistSymbolEntity("QQQ", "Invesco QQQ Trust", AssetClass.ETF.name, "NASDAQ", true),
        WatchlistSymbolEntity("IWM", "iShares Russell 2000", AssetClass.ETF.name, "NYSE ARCA", true),
        WatchlistSymbolEntity("GLD", "SPDR Gold Shares", AssetClass.ETF.name, "NYSE ARCA", true),
        WatchlistSymbolEntity("TLT", "iShares 20+ Yr Treasury", AssetClass.ETF.name, "NASDAQ", true),

        // Forex (Live Swissquote Interbank Spot + Yahoo FX WS)
        WatchlistSymbolEntity("EURUSD=X", "EUR / USD Spot", AssetClass.FOREX.name, "INTERBANK SPOT", true),
        WatchlistSymbolEntity("GBPUSD=X", "GBP / USD Spot", AssetClass.FOREX.name, "INTERBANK SPOT", true),
        WatchlistSymbolEntity("USDJPY=X", "USD / JPY Spot", AssetClass.FOREX.name, "INTERBANK SPOT", true),
        WatchlistSymbolEntity("EURC-USDC", "Euro Coin / USDC (WS)", AssetClass.FOREX.name, "COINBASE WS", true),

        // Energy Pairs & Futures
        WatchlistSymbolEntity("CL=F", "WTI Crude Oil / USD", AssetClass.ENERGY.name, "NYMEX", true),
        WatchlistSymbolEntity("BZ=F", "Brent Crude Oil / USD", AssetClass.ENERGY.name, "ICE", true),
        WatchlistSymbolEntity("NG=F", "Natural Gas / USD", AssetClass.ENERGY.name, "NYMEX", true),
        WatchlistSymbolEntity("RB=F", "RBOB Gasoline / USD", AssetClass.ENERGY.name, "NYMEX", true),
        WatchlistSymbolEntity("HO=F", "Heating Oil / USD", AssetClass.ENERGY.name, "NYMEX", true),

        // Metal Pairs (Swissquote Interbank Spot FIRST, then WS Tokenized Gold & COMEX Futures)
        WatchlistSymbolEntity("XAU-USD", "Gold Spot / USD", AssetClass.METALS.name, "INTERBANK SPOT", true),
        WatchlistSymbolEntity("XAG-USD", "Silver Spot / USD", AssetClass.METALS.name, "INTERBANK SPOT", true),
        WatchlistSymbolEntity("XPT-USD", "Platinum Spot / USD", AssetClass.METALS.name, "INTERBANK SPOT", true),
        WatchlistSymbolEntity("XPD-USD", "Palladium Spot / USD", AssetClass.METALS.name, "INTERBANK SPOT", true),
        WatchlistSymbolEntity("PAXG-USD", "Gold Token / USD (WS)", AssetClass.METALS.name, "COINBASE WS", true),
        WatchlistSymbolEntity("GC=F", "Gold Futures (COMEX)", AssetClass.METALS.name, "COMEX", true),
        WatchlistSymbolEntity("SI=F", "Silver Futures (COMEX)", AssetClass.METALS.name, "COMEX", true),
        WatchlistSymbolEntity("HG=F", "Copper Futures (COMEX)", AssetClass.METALS.name, "COMEX", true),
        WatchlistSymbolEntity("PL=F", "Platinum Futures (NYMEX)", AssetClass.METALS.name, "NYMEX", true),
        WatchlistSymbolEntity("PA=F", "Palladium Futures (NYMEX)", AssetClass.METALS.name, "NYMEX", true),

        // Equity Index Futures
        WatchlistSymbolEntity("ES=F", "E-mini S&P 500 Futures", AssetClass.FUTURES.name, "CME", true),
        WatchlistSymbolEntity("NQ=F", "E-mini Nasdaq-100 Futures", AssetClass.FUTURES.name, "CME", true)
    )

    fun commodityPairs(): List<WatchlistSymbolEntity> = defaultSymbols().filter {
        it.assetClass == AssetClass.ENERGY.name ||
            it.assetClass == AssetClass.METALS.name ||
            it.symbol in setOf("EURUSD=X", "GBPUSD=X", "USDJPY=X", "EURC-USDC")
    }

    val expandedInstitutionalTickers: List<WatchlistSymbolEntity> by lazy {
        val stocks = listOf(
            "GOOGL", "GOOG", "AVGO", "NFLX", "CRM", "ORCL", "ADBE", "INTC", "QCOM", "MU",
            "SMCI", "ARM", "MRVL", "SNOW", "PANW", "CRWD", "DDOG", "ZS", "NET", "SHOP",
            "UBER", "ABNB", "SQ", "PYPL", "V", "MA", "BAC", "GS", "MS", "C",
            "WFC", "BLK", "SCHW", "BRK-B", "XOM", "CVX", "COP", "SLB", "OXY", "LLY",
            "UNH", "JNJ", "PFE", "MRK", "ABBV", "TMO", "AMGN", "GILD", "ISRG", "BA",
            "CAT", "DE", "GE", "HON", "LMT", "RTX", "NOC", "UPS", "FDX", "WMT",
            "COST", "HD", "LOW", "TGT", "NKE", "SBUX", "MCD", "DIS", "CMCSA", "T",
            "VZ", "TMUS", "F", "GM", "RIVN", "LCID", "NIO", "BABA", "TSM", "ASML",
            "NEM", "FCX", "GOLD", "BP", "SHEL", "HAL", "BKR"
        ).map { WatchlistSymbolEntity(it, "$it Equity", AssetClass.STOCK.name, "US EQUITIES", true) }

        val etfs = listOf(
            "DIA", "VOO", "VTI", "SOXX", "SMH", "XLF", "XLE", "XLK", "XLV", "XLI",
            "ARKK", "HYG", "LQD", "SLV", "USO", "UNG", "GDX", "GDXJ", "XOP", "OIH",
            "PPLT", "COPX", "UVXY", "SQQQ", "TQQQ", "SOXL"
        ).map { WatchlistSymbolEntity(it, "$it ETF", AssetClass.ETF.name, "US ETF", true) }

        val crypto = listOf(
            "BCH-USD", "APT-USD", "ARB-USD", "OP-USD", "ATOM-USD", "FIL-USD", "AAVE-USD",
            "UNI-USD", "MKR-USD", "INJ-USD", "TIA-USD", "SEI-USD", "RENDER-USD", "FET-USD",
            "SHIB-USD", "PEPE-USD", "BONK-USD", "ALGO-USD", "HBAR-USD", "XLM-USD"
        ).map { WatchlistSymbolEntity(it, it, AssetClass.CRYPTO.name, "COINBASE WS", true) }

        val fxAndFutures = listOf(
            WatchlistSymbolEntity("AUDUSD=X", "AUD / USD", AssetClass.FOREX.name, "FX", true),
            WatchlistSymbolEntity("USDCAD=X", "USD / CAD", AssetClass.FOREX.name, "FX", true),
            WatchlistSymbolEntity("USDCHF=X", "USD / CHF", AssetClass.FOREX.name, "FX", true),
            WatchlistSymbolEntity("EURGBP=X", "EUR / GBP", AssetClass.FOREX.name, "FX", true),
            WatchlistSymbolEntity("YM=F", "Mini Dow Futures", AssetClass.FUTURES.name, "CBOT", true),
            WatchlistSymbolEntity("RTY=F", "E-mini Russell Futures", AssetClass.FUTURES.name, "CME", true),
            WatchlistSymbolEntity("ZB=F", "30Y US Treasury Bond", AssetClass.FUTURES.name, "CBOT", true)
        )

        stocks + etfs + crypto + fxAndFutures
    }
}
