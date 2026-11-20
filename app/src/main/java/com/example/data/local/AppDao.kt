package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {
    // Watchlist
    @Query("SELECT * FROM watchlist ORDER BY addedAt DESC")
    fun observeWatchlist(): Flow<List<WatchlistEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM watchlist WHERE id = :id)")
    fun observeIsInWatchlist(id: String): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM watchlist WHERE id = :id)")
    suspend fun isInWatchlist(id: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWatchlist(entity: WatchlistEntity)

    @Query("DELETE FROM watchlist WHERE id = :id")
    suspend fun removeFromWatchlist(id: String)

    // Continue Watching
    @Query("SELECT * FROM continue_watching ORDER BY updatedAt DESC LIMIT 20")
    fun observeContinueWatching(): Flow<List<ContinueWatchingEntity>>

    @Query("SELECT * FROM continue_watching WHERE id = :id LIMIT 1")
    suspend fun getContinueWatchingById(id: String): ContinueWatchingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertContinueWatching(entity: ContinueWatchingEntity)

    @Query("DELETE FROM continue_watching WHERE id = :id")
    suspend fun removeContinueWatching(id: String)

    // Individual Saved Sources (Xtream, Stalker, Stremio)
    @Query("SELECT * FROM saved_sources ORDER BY createdAt DESC")
    fun observeSavedSources(): Flow<List<SavedSourceEntity>>

    @Query("SELECT * FROM saved_sources WHERE isEnabled = 1 ORDER BY createdAt DESC")
    suspend fun getEnabledSavedSources(): List<SavedSourceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSavedSource(entity: SavedSourceEntity): Long

    @Update
    suspend fun updateSavedSource(entity: SavedSourceEntity)

    @Query("UPDATE saved_sources SET isEnabled = :enabled WHERE id = :id")
    suspend fun setSourceEnabled(id: Long, enabled: Boolean)

    @Query("DELETE FROM saved_sources WHERE id = :id")
    suspend fun deleteSavedSource(id: Long)

    // TMDB Catalog Cache
    @Query("SELECT * FROM catalog_cache WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getCache(cacheKey: String): CatalogCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putCache(entry: CatalogCacheEntity)

    @Query("DELETE FROM catalog_cache")
    suspend fun clearCatalogCache()
}
