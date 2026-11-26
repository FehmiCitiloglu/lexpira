package com.lexpira.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.lexpira.core.database.entity.SyncChangelogEntity
import com.lexpira.core.database.entity.SyncPeerStateEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChange(change: SyncChangelogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChanges(changes: List<SyncChangelogEntity>)

    @Query("SELECT * FROM sync_changelog WHERE changeId = :changeId LIMIT 1")
    suspend fun changeById(changeId: String): SyncChangelogEntity?

    @Query("SELECT * FROM sync_changelog WHERE synced = 0 ORDER BY hlcTimestamp ASC LIMIT :limit")
    suspend fun unsyncedChanges(limit: Int = 5_000): List<SyncChangelogEntity>

    @Query("SELECT COUNT(*) FROM sync_changelog WHERE synced = 0")
    suspend fun unsyncedCount(): Int

    @Query("SELECT COUNT(*) FROM sync_changelog WHERE synced = 0")
    fun observeUnsyncedCount(): Flow<Int>

    @Query("SELECT * FROM sync_changelog WHERE hlcTimestamp > :hlcExclusive ORDER BY hlcTimestamp ASC LIMIT :limit")
    suspend fun changesAfter(hlcExclusive: String, limit: Int = 5_000): List<SyncChangelogEntity>

    @Query(
        "SELECT * FROM sync_changelog WHERE entityType = :entityType AND entityId = :entityId " +
            "ORDER BY hlcTimestamp DESC LIMIT 1",
    )
    suspend fun latestForEntity(entityType: String, entityId: String): SyncChangelogEntity?

    @Query("SELECT MAX(hlcTimestamp) FROM sync_changelog")
    suspend fun latestClock(): String?

    @Query("UPDATE sync_changelog SET synced = 1 WHERE changeId IN (:changeIds)")
    suspend fun markSynced(changeIds: List<String>)

    @Query("SELECT * FROM sync_changelog ORDER BY hlcTimestamp DESC LIMIT :limit")
    suspend fun recentChanges(limit: Int = 100): List<SyncChangelogEntity>

    @Query("SELECT * FROM sync_changelog ORDER BY hlcTimestamp DESC LIMIT :limit")
    fun observeRecentChanges(limit: Int = 100): Flow<List<SyncChangelogEntity>>

    @Query("SELECT * FROM sync_changelog ORDER BY hlcTimestamp ASC")
    suspend fun allChanges(): List<SyncChangelogEntity>

    @Query("DELETE FROM sync_changelog WHERE synced = 1 AND hlcTimestamp < :maxHlcExclusive")
    suspend fun pruneSyncedOlderThan(maxHlcExclusive: String)

    @Query("DELETE FROM sync_changelog")
    suspend fun clearChangelog()

    // ---- Sync peer state -------------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPeer(peer: SyncPeerStateEntity)

    @Query("SELECT * FROM sync_peer_state WHERE peerId = :peerId LIMIT 1")
    suspend fun peerById(peerId: String): SyncPeerStateEntity?

    @Query("SELECT * FROM sync_peer_state ORDER BY peerId ASC")
    suspend fun allPeers(): List<SyncPeerStateEntity>

    @Query("SELECT * FROM sync_peer_state ORDER BY peerId ASC")
    fun observePeers(): Flow<List<SyncPeerStateEntity>>

    @Query("DELETE FROM sync_peer_state WHERE peerId = :peerId")
    suspend fun deletePeer(peerId: String)

    @Query("DELETE FROM sync_peer_state")
    suspend fun deleteAllPeers()
}
