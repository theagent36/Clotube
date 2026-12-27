package com.clotube.app.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WatchHistoryArchiveRegressionTest {

    @Before
    fun setUp() {
        AndroidWatchHistoryManager.clearInMemory()
    }

    @After
    fun tearDown() {
        AndroidWatchHistoryManager.clearInMemory()
    }

    @Test
    fun consumePendingArchiveSync_isNonDestructiveUntilUploadAcknowledged() {
        val gen = AndroidWatchHistoryManager.markArchiveDirty()
        assertTrue(AndroidWatchHistoryManager.consumePendingArchiveSync())
        assertTrue(AndroidWatchHistoryManager.isArchiveDirty())

        // Concurrent eviction before upload completes must keep dirty flag set
        val newerGen = AndroidWatchHistoryManager.markArchiveDirty()
        AndroidWatchHistoryManager.markArchiveUploaded(gen)
        assertTrue(AndroidWatchHistoryManager.isArchiveDirty())

        AndroidWatchHistoryManager.markArchiveUploaded(newerGen)
        assertFalse(AndroidWatchHistoryManager.isArchiveDirty())
    }

    @Test
    fun prunedToMaxBytesWithOverflow_preservesAllDroppedItems() {
        val baseTs = 1_766_500_000_000L
        val items = (1..20).map { i ->
            HistoryItemEntityV2(
                id = "homeland_ep_$i",
                title = "Long Episode Title For Android Byte Cap Overflow Testing #$i",
                positionMs = 2_400_000L,
                durationMs = 2_400_000L,
                timestamp = baseTs + i * 1000L,
                isWatched = true,
                seriesId = "series_homeland",
                seasonNumber = if (i <= 12) 1 else 2,
                episodeNumber = if (i <= 12) i else i - 12
            )
        }
        val payload = WatchHistoryPayloadV2(
            version = 2,
            updatedAt = baseTs + 20_000L,
            active = items,
            watchedIds = items.map { it.id }
        )

        val (pruned, overflow) = payload.prunedToMaxBytesWithOverflow(maxBytes = 750)
        assertTrue(pruned.active.isNotEmpty())
        assertTrue(overflow.isNotEmpty())
        val combinedIds = (pruned.active.map { it.id } + overflow.map { it.id }).toSet()
        assertEquals(20, combinedIds.size)
    }

    @Test
    fun archivePayload_ignoresInflatedRootUpdatedAtWhenItemsExist() {
        val realItemTs = 1_766_500_000_000L
        val inflatedRootTs = 1_799_999_999_000L
        val json = """
            {
              "v": 2,
              "updatedAt": $inflatedRootTs,
              "watchedIds": ["ep_1"],
              "items": [
                {"id":"ep_1","t":"Pilot","p":2400000,"d":2400000,"ts":$realItemTs,"w":true,"sid":"homeland","s":1,"e":1}
              ]
            }
        """.trimIndent()

        val parsed = ArchivePayloadV2.fromJsonString(json)
        assertEquals(realItemTs, parsed.latestItemTimestampMs)
        assertEquals(realItemTs, parsed.updatedAt)
    }

    @Test
    fun mergeArchivePayloads_unionsDuplicatesByLatestTimestamp() {
        val older = ArchivePayloadV2(
            version = 2,
            updatedAt = 1_766_500_002_000L,
            watchedIds = listOf("ep_1", "ep_2"),
            items = listOf(
                HistoryItemEntityV2("ep_1", "Old 1", 2000L, 2000L, 1_766_500_001_000L, true),
                HistoryItemEntityV2("ep_2", "Old 2", 2000L, 2000L, 1_766_500_002_000L, true)
            )
        )
        val newer = ArchivePayloadV2(
            version = 2,
            updatedAt = 1_766_500_009_000L,
            watchedIds = listOf("ep_3"),
            items = listOf(
                HistoryItemEntityV2("ep_2", "New 2", 100L, 2000L, 1_766_500_009_000L, false),
                HistoryItemEntityV2("ep_3", "New 3", 2000L, 2000L, 1_766_500_005_000L, true)
            )
        )

        val merged = DriveWatchHistorySync.mergeArchivePayloads(listOf(older, newer))
        assertTrue("ep_1" in merged.watchedIds)
        assertFalse("ep_2" in merged.watchedIds)
        assertTrue("ep_3" in merged.watchedIds)
        assertEquals(1_766_500_009_000L, merged.latestItemTimestampMs)
    }

    @Test
    fun mergeArchiveForUpload_mirrorsWatchedActiveHonorsPendingDeletesAndAckByGeneration() {
        val baseTs = 1_766_500_000_000L
        val remoteArchive = ArchivePayloadV2(
            version = 2,
            updatedAt = baseTs + 2_000L,
            watchedIds = listOf("ep_remote_kept", "ep_deleted", "ep_unwatched"),
            items = listOf(
                HistoryItemEntityV2("ep_remote_kept", "Kept", 2000L, 2000L, baseTs + 1_000L, true),
                HistoryItemEntityV2("ep_deleted", "Deleted", 2000L, 2000L, baseTs + 2_000L, true),
                HistoryItemEntityV2("ep_unwatched", "Unwatched", 2000L, 2000L, baseTs + 2_000L, true)
            )
        )
        val activeItems = listOf(
            HistoryItemEntityV2("ep_active_watched", "Active Watched", 2000L, 2000L, baseTs + 5_000L, true, "homeland", 1, 2),
            HistoryItemEntityV2("ep_unwatched", "Unwatched", 0L, 2000L, baseTs + 6_000L, false, "homeland", 1, 3)
        )
        val overflowItems = listOf(
            HistoryItemEntityV2("ep_overflow", "Overflow", 2000L, 2000L, baseTs + 3_000L, true, "homeland", 1, 1)
        )

        AndroidWatchHistoryManager.recordPendingArchiveDelete("ep_deleted")
        val genSnap = AndroidWatchHistoryManager.getArchiveGeneration()
        val deleteSnap = AndroidWatchHistoryManager.snapshotPendingArchiveDeletes()

        val (mergedWatched, mergedItems) = DriveWatchHistorySync.mergeArchiveForUpload(
            remoteArchive = remoteArchive,
            localArchivedItems = emptyMap(),
            localArchivedIds = emptySet(),
            activeItems = activeItems,
            overflowItems = overflowItems,
            pendingDeleted = deleteSnap.keys
        )

        assertTrue("ep_remote_kept" in mergedWatched)
        assertTrue("ep_active_watched" in mergedWatched)
        assertTrue("ep_overflow" in mergedWatched)
        assertFalse("ep_deleted" in mergedWatched)
        assertFalse("ep_unwatched" in mergedWatched)
        assertEquals("homeland", mergedItems["ep_overflow"]?.seriesId)

        // Newer delete for ep_deleted must survive ack of the earlier snapshot
        AndroidWatchHistoryManager.recordPendingArchiveDelete("ep_deleted")
        AndroidWatchHistoryManager.markArchiveUploaded(genSnap, deleteSnap)
        assertTrue("ep_deleted" in AndroidWatchHistoryManager.snapshotPendingDeletedFromArchiveIds())
    }
}
