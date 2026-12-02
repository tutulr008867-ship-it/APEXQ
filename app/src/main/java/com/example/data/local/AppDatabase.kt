package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TraderAccountEntity::class,
        PositionEntity::class,
        OrderEntity::class,
        TradeJournalEntity::class,
        RiskConfigEntity::class,
        PriceAlertEntity::class,
        WatchlistSymbolEntity::class,
        SimulationRunEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun traderAccountDao(): TraderAccountDao
    abstract fun positionDao(): PositionDao
    abstract fun orderDao(): OrderDao
    abstract fun tradeJournalDao(): TradeJournalDao
    abstract fun riskConfigDao(): RiskConfigDao
    abstract fun priceAlertDao(): PriceAlertDao
    abstract fun watchlistDao(): WatchlistDao
    abstract fun simulationRunDao(): SimulationRunDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS simulation_runs (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        runType TEXT NOT NULL,
                        symbol TEXT NOT NULL,
                        summaryTitle TEXT NOT NULL,
                        expectedOrTotalReturnPct REAL NOT NULL,
                        maxDrawdownPct REAL NOT NULL,
                        profitFactor REAL NOT NULL,
                        sampleOrSimCount INTEGER NOT NULL,
                        createdAtMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "apexquant_workstation.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
