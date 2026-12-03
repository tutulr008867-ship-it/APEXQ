package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.data.local.RiskConfigEntity
import com.example.data.local.TraderAccountEntity
import com.example.data.network.MarketRestDataSource
import com.example.data.network.MarketUniverseSeed
import com.example.data.network.WsConnectionState
import com.example.domain.model.AssetClass
import com.example.domain.model.Candle
import com.example.domain.model.FeedStatus
import com.example.domain.model.MarketTick
import com.example.ui.screens.DeskDashboardScreen
import com.example.ui.screens.RiskAndTerminalScreen
import com.example.ui.theme.ApexQuantTheme
import com.example.ui.viewmodel.WorkstationUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkstationRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun deskDashboard_rendersDirectlyWithoutAuthOrBrokerMode() {
        val sampleCandles = (0 until 20).map { idx ->
            val p = 3640.0 + idx * 0.5
            Candle(
                timestampMs = 1_796_250_000_000L + idx * 60_000L,
                open = p,
                high = p + 1.2,
                low = p - 0.8,
                close = p + 0.4,
                volume = 120.0
            )
        }
        val tickMap = mapOf(
            "XAU-USD" to MarketTick(
                symbol = "XAU-USD",
                assetClass = AssetClass.METALS,
                price = 3644.15,
                bid = 3643.80,
                ask = 3644.50,
                volume24h = 500.0,
                change24h = 12.40,
                changePercent24h = 0.34,
                high24h = 3650.0,
                low24h = 3620.0,
                feedStatus = FeedStatus.REST_POLL,
                sourceName = "Coinbase Live Spot",
                timestampMs = System.currentTimeMillis()
            )
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            ApexQuantTheme {
                DeskDashboardScreen(
                    uiState = WorkstationUiState(
                        selectedSymbol = "XAU-USD",
                        selectedAssetClass = AssetClass.METALS,
                        candles = sampleCandles,
                        candlesFeedStatus = FeedStatus.REST_POLL,
                        candlesSourceName = "Coinbase Live Spot"
                    ),
                    ticks = tickMap,
                    account = TraderAccountEntity(operatorName = "Trading Desk"),
                    positions = emptyList(),
                    journal = emptyList(),
                    riskConfig = RiskConfigEntity(),
                    universe = MarketUniverseSeed.defaultSymbols(),
                    coinbaseWsState = WsConnectionState.CONNECTED,
                    latencyMicros = 140L,
                    messagesPerSecond = 24,
                    showEma = true,
                    showVwap = true,
                    showRsi = false,
                    showMacd = false,
                    onSelectSymbol = { _, _, _ -> },
                    onToggleIndicators = { _, _, _, _ -> },
                    onScanAllTimeframes = {},
                    onSubmitOrder = { _, _, _, _, _, _, _, _, _ -> },
                    onClosePosition = {},
                    onInspectOpportunity = {},
                    onOpenAgentsTab = {}
                )
            }
        }

        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeBy(100)
        composeRule.onNodeWithText("TOTAL PORTFOLIO").assertIsDisplayed()
        composeRule.onAllNodesWithText("XAU-USD").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("All Pairs").assertIsDisplayed()
        composeRule.onAllNodesWithText("Metals").onFirst().assertExists()
        composeRule.onNodeWithText("Entry/TP/SL").assertExists()
        composeRule.onNodeWithText("Alpaca Live").assertDoesNotExist()
        composeRule.onNodeWithText("Enter Operator Passcode").assertDoesNotExist()
    }

    @Test
    fun swissquoteBboParser_extractsEliteBidAskForMetaTraderParity() {
        val sampleJson = """
            [
              {
                "topo":{"platform":"SwissquoteLtd","server":"Live5"},
                "spreadProfilePrices":[
                  {"spreadProfile":"premium","bid":3649.702,"ask":3650.102},
                  {"spreadProfile":"elite","bid":3649.802,"ask":3650.002}
                ],
                "ts":1796263164799
              }
            ]
        """.trimIndent()
        val tick = MarketRestDataSource.parseSwissquoteBboResponse(
            jsonBody = sampleJson,
            displaySymbol = "XAU-USD",
            assetClass = AssetClass.METALS,
            timestampMs = 1_796_263_164_799L
        )
        assertNotNull(tick)
        assertEquals("XAU-USD", tick!!.symbol)
        assertEquals(3649.802, tick.bid, 0.0001)
        assertEquals(3650.002, tick.ask, 0.0001)
        assertEquals(3649.802, tick.price, 0.0001)
        assertEquals("Swissquote Interbank Spot", tick.sourceName)
    }

    @Test
    fun riskAndTerminal_showsFeedsConfigWithoutLockOrBroker() {
        var resetCalled = false
        composeRule.setContent {
            ApexQuantTheme {
                RiskAndTerminalScreen(
                    uiState = WorkstationUiState(),
                    riskConfig = RiskConfigEntity(),
                    orders = emptyList(),
                    journal = emptyList(),
                    coinbaseWsState = WsConnectionState.CONNECTED,
                    finnhubWsState = WsConnectionState.DISCONNECTED,
                    hasFinnhubKey = false,
                    onTerminalSubmit = {},
                    onUpdateRiskConfig = {},
                    onUpdateJournalNote = { _, _ -> },
                    onResetPaperAccount = { resetCalled = true }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Feeds & Config").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("LIVE MARKET FEED CONNECTIVITY").assertIsDisplayed()
        composeRule.onNodeWithTag("reset_paper_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(resetCalled)
    }
}
