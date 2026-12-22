package com.quantscan.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CandleDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(candles: List<CandleEntity>)

    @Query("SELECT * FROM candles WHERE coin = :coin AND interval = :interval ORDER BY openTimeMs ASC")
    suspend fun getCandles(coin: String, interval: String): List<CandleEntity>

    @Query("SELECT COUNT(*) FROM candles")
    suspend fun countAll(): Int

    @Query("DELETE FROM candles WHERE openTimeMs < :olderThanMs")
    suspend fun deleteOlderThan(olderThanMs: Long): Int
}

@Dao
interface DecisionDao {
    @Insert
    suspend fun insert(entity: DecisionEntity)

    @Query("SELECT * FROM decisions ORDER BY timestampMs DESC LIMIT :limit")
    fun observeRecent(limit: Int = 50): Flow<List<DecisionEntity>>

    @Query("DELETE FROM decisions WHERE timestampMs < :olderThanMs")
    suspend fun deleteOlderThan(olderThanMs: Long): Int
}

@Dao
interface TradeDao {
    @Insert
    suspend fun insert(entity: TradeEntity)

    @Query("SELECT * FROM trades ORDER BY openTimeMs DESC LIMIT :limit")
    fun observeRecent(limit: Int = 100): Flow<List<TradeEntity>>

    @Query("DELETE FROM trades WHERE openTimeMs < :olderThanMs")
    suspend fun deleteOlderThan(olderThanMs: Long): Int
}

@Dao
interface EquityDao {
    @Insert
    suspend fun insert(entity: EquityPointEntity)

    @Query("SELECT * FROM equity_points WHERE isSimulated = :isSimulated ORDER BY timestampMs ASC")
    fun observeCurve(isSimulated: Boolean): Flow<List<EquityPointEntity>>

    @Query("DELETE FROM equity_points WHERE timestampMs < :olderThanMs")
    suspend fun deleteOlderThan(olderThanMs: Long): Int
}

@Dao
interface DiagnosticLogDao {
    @Insert
    suspend fun insert(entity: DiagnosticLogEntity)

    @Query("DELETE FROM diagnostic_logs WHERE timestampMs < :olderThanMs")
    suspend fun deleteOlderThan(olderThanMs: Long): Int
}
