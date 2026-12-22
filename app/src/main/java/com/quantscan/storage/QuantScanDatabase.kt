package com.quantscan.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        CandleEntity::class,
        DecisionEntity::class,
        TradeEntity::class,
        EquityPointEntity::class,
        DiagnosticLogEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class QuantScanDatabase : RoomDatabase() {
    abstract fun candleDao(): CandleDao
    abstract fun decisionDao(): DecisionDao
    abstract fun tradeDao(): TradeDao
    abstract fun equityDao(): EquityDao
    abstract fun diagnosticLogDao(): DiagnosticLogDao

    suspend fun enforceRetention(retentionDays: Int) {
        val cutoff = System.currentTimeMillis() - (retentionDays.coerceIn(7, 365) * 86_400_000L)
        candleDao().deleteOlderThan(cutoff)
        decisionDao().deleteOlderThan(cutoff)
        tradeDao().deleteOlderThan(cutoff)
        equityDao().deleteOlderThan(cutoff)
        diagnosticLogDao().deleteOlderThan(cutoff)
    }

    companion object {
        @Volatile
        private var INSTANCE: QuantScanDatabase? = null

        fun getInstance(context: Context): QuantScanDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    QuantScanDatabase::class.java,
                    "quant_scan_local.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
