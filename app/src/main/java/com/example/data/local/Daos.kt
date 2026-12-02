package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TraderAccountDao {
    @Query("SELECT * FROM trader_accounts WHERE accountId = 'primary_operator' LIMIT 1")
    fun observeAccount(): Flow<TraderAccountEntity?>

    @Query("SELECT * FROM trader_accounts WHERE accountId = 'primary_operator' LIMIT 1")
    suspend fun getAccount(): TraderAccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAccount(account: TraderAccountEntity)

    @Query("UPDATE trader_accounts SET availableCash = :cash, realizedPnlTotal = :realizedPnl WHERE accountId = 'primary_operator'")
    suspend fun updateBalances(cash: Double, realizedPnl: Double)

    @Query("UPDATE trader_accounts SET lastAuthenticatedAtMs = :ts WHERE accountId = 'primary_operator'")
    suspend fun updateLastAuthenticated(ts: Long)
}

@Dao
interface PositionDao {
    @Query("SELECT * FROM positions ORDER BY openedAtMs DESC")
    fun observePositions(): Flow<List<PositionEntity>>

    @Query("SELECT * FROM positions")
    suspend fun getPositionsSync(): List<PositionEntity>

    @Query("SELECT * FROM positions WHERE symbol = :symbol LIMIT 1")
    suspend fun getPositionBySymbol(symbol: String): PositionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPosition(position: PositionEntity)

    @Query("DELETE FROM positions WHERE symbol = :symbol")
    suspend fun deletePosition(symbol: String)

    @Query("DELETE FROM positions")
    suspend fun clearAll()
}

@Dao
interface OrderDao {
    @Query("SELECT * FROM orders ORDER BY createdAtMs DESC LIMIT 200")
    fun observeOrders(): Flow<List<OrderEntity>>

    @Query("SELECT COUNT(*) FROM orders WHERE createdAtMs >= :dayStartMs AND status = 'FILLED'")
    suspend fun countFilledOrdersSince(dayStartMs: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrder(order: OrderEntity): Long

    @Query("UPDATE orders SET status = :status WHERE id = :orderId")
    suspend fun updateOrderStatus(orderId: Long, status: String)
}

@Dao
interface TradeJournalDao {
    @Query("SELECT * FROM trade_journal ORDER BY closedAtMs DESC")
    fun observeJournal(): Flow<List<TradeJournalEntity>>

    @Query("SELECT * FROM trade_journal ORDER BY closedAtMs DESC")
    suspend fun getJournalSync(): List<TradeJournalEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrade(entry: TradeJournalEntity): Long

    @Query("UPDATE trade_journal SET notes = :notes WHERE id = :id")
    suspend fun updateNotes(id: Long, notes: String)
}

@Dao
interface RiskConfigDao {
    @Query("SELECT * FROM risk_config WHERE id = 1 LIMIT 1")
    fun observeRiskConfig(): Flow<RiskConfigEntity?>

    @Query("SELECT * FROM risk_config WHERE id = 1 LIMIT 1")
    suspend fun getRiskConfigSync(): RiskConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRiskConfig(config: RiskConfigEntity)
}

@Dao
interface PriceAlertDao {
    @Query("SELECT * FROM price_alerts ORDER BY createdAtMs DESC")
    fun observeAlerts(): Flow<List<PriceAlertEntity>>

    @Query("SELECT * FROM price_alerts WHERE triggered = 0")
    suspend fun getActiveAlertsSync(): List<PriceAlertEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAlert(alert: PriceAlertEntity): Long

    @Query("UPDATE price_alerts SET triggered = 1, triggeredAtMs = :ts WHERE id = :id")
    suspend fun markTriggered(id: Long, ts: Long)

    @Query("DELETE FROM price_alerts WHERE id = :id")
    suspend fun deleteAlert(id: Long)
}

@Dao
interface WatchlistDao {
    @Query("SELECT * FROM watchlist_symbols ORDER BY symbol ASC")
    fun observeUniverse(): Flow<List<WatchlistSymbolEntity>>

    @Query("SELECT * FROM watchlist_symbols WHERE enabled = 1 ORDER BY symbol ASC LIMIT 1000")
    suspend fun getEnabledUniverseSync(): List<WatchlistSymbolEntity>

    @Query("SELECT COUNT(*) FROM watchlist_symbols")
    suspend fun countSymbols(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSymbols(symbols: List<WatchlistSymbolEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSymbol(symbol: WatchlistSymbolEntity)

    @Query("DELETE FROM watchlist_symbols WHERE symbol = :symbol")
    suspend fun deleteSymbol(symbol: String)
}

@Dao
interface SimulationRunDao {
    @Query("SELECT * FROM simulation_runs ORDER BY createdAtMs DESC LIMIT 50")
    fun observeRuns(): Flow<List<SimulationRunEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRun(run: SimulationRunEntity): Long
}
