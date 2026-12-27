package com.clotube.app.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HistoryLedgerV3Test {

    @Before
    fun setUp() {
        AndroidWatchHistoryManager.clearInMemory()
    }

    @After
    fun tearDown() {
        AndroidWatchHistoryManager.clearInMemory()
    }

    @Test
    fun gzipRoundTripAndAutoDecode_handlesThousandEpisodesCompactly() {
        val baseTs = 1_766_500_000_000L
        val items = LinkedHashMap<String, HistoryRecordV3>()
        for (i in 1..1000) {
            items["1DriveFileIdPaddingString_${i.toString().padStart(5, '0')}"] = HistoryRecordV3(
                p = 2_400_000L,
                d = 2_400_000L,
                w = true,
                ts = baseTs + i * 1000L,
                sid = "series_homeland_${i / 12}",
                sn = (i % 8) + 1,
                en = (i % 12) + 1,
                t = "Episode $i",
                pc = 1,
                dev = "a_test0001"
            )
        }
        val payload = HistoryLedgerPayloadV3(updatedAt = baseTs + 1_000_000L, items = items)
        val gzipped = HistoryLedgerV3.encodeGzip(payload)
        assertTrue(HistoryLedgerV3.isGzip(gzipped))
        assertTrue("Expected < 45 KB gzipped, got ${gzipped.size}", gzipped.size < 45 * 1024)

        val decodedGzip = HistoryLedgerV3.decodeAuto(gzipped)
        assertEquals(1000, decodedGzip.items.size)
        assertFalse(payload.differsFrom(decodedGzip))

        val decodedPlain = HistoryLedgerV3.decodeAuto(payload.toJsonString().toByteArray(Charsets.UTF_8))
        assertEquals(1000, decodedPlain.items.size)
        assertFalse(payload.differsFrom(decodedPlain))
    }

    @Test
    fun crossDeviceLwwMerge_preservesBothDevicesAndMetadata() {
        val baseTs = 1_766_500_000_000L
        val desktop = HistoryLedgerPayloadV3(
            items = mapOf(
                "homeland_s1e1" to HistoryRecordV3(
                    p = 2_800_000L, d = 2_800_000L, w = true, ts = baseTs + 1_000L,
                    sid = "homeland", sn = 1, en = 1, t = "Pilot", pc = 1, dev = "d_desktop"
                ),
                "show_a_e1" to HistoryRecordV3(
                    p = 900_000L, d = 2_400_000L, w = false, ts = baseTs + 5_000L,
                    sid = "show_a", sn = 1, en = 1, t = "Show A", dev = "d_desktop"
                )
            )
        )
        val android = HistoryLedgerPayloadV3(
            items = mapOf(
                "homeland_s1e1" to HistoryRecordV3(
                    p = 2_800_000L, d = 2_800_000L, w = true, ts = baseTs + 2_000L,
                    dev = "a_android"
                ),
                "show_b_e1" to HistoryRecordV3(
                    p = 1_200_000L, d = 3_000_000L, w = false, ts = baseTs + 6_000L,
                    sid = "show_b", sn = 1, en = 1, t = "Show B", dev = "a_android"
                )
            )
        )

        val merged1 = HistoryLedgerV3.mergeLedgers(desktop, android)
        val merged2 = HistoryLedgerV3.mergeLedgers(android, desktop)

        assertFalse(merged1.differsFrom(merged2))
        assertEquals(3, merged1.items.size)
        assertTrue(merged1.items["homeland_s1e1"]!!.isWatchedEffective)
        assertEquals("homeland", merged1.items["homeland_s1e1"]!!.sid)
        assertEquals("Pilot", merged1.items["homeland_s1e1"]!!.t)
        assertEquals(900_000L, merged1.items["show_a_e1"]!!.p)
        assertEquals(1_200_000L, merged1.items["show_b_e1"]!!.p)
    }

    @Test
    fun clearedAtWatermark_dropsOldEntriesAndKeepsNewerOnes() {
        val baseTs = 1_766_500_000_000L
        val cleared = HistoryLedgerPayloadV3(
            clearedAt = baseTs + 5_000L,
            items = mapOf(
                "new_ep" to HistoryRecordV3(w = true, ts = baseTs + 6_000L, sid = "s2", sn = 1, en = 1, dev = "a_1")
            )
        )
        val stale = HistoryLedgerPayloadV3(
            items = mapOf(
                "old_ep" to HistoryRecordV3(w = true, ts = baseTs + 4_000L, sid = "s1", sn = 1, en = 1, dev = "d_1"),
                "exact_ep" to HistoryRecordV3(w = true, ts = baseTs + 5_000L, sid = "s1", sn = 1, en = 2, dev = "d_1")
            )
        )
        val merged = HistoryLedgerV3.mergeLedgers(cleared, stale)
        assertNull(merged.items["old_ep"])
        assertNull(merged.items["exact_ep"])
        assertNotNull(merged.items["new_ep"])
    }

    @Test
    fun updateEntries_retainsOver70EpisodesWithoutEviction() {
        val baseTs = 1_766_500_000_000L
        AndroidWatchHistoryManager.updateEntries {
            for (i in 1..75) {
                val id = "homeland_ep_$i"
                this["${id}_title"] = AndroidTypedEntry("string", "Ep $i")
                this["${id}_pos"] = AndroidTypedEntry("long", 2_800_000L)
                this["${id}_dur"] = AndroidTypedEntry("long", 2_800_000L)
                this["${id}_fraction"] = AndroidTypedEntry("float", 1.0f)
                this["${id}_timestamp"] = AndroidTypedEntry("long", baseTs + i * 1000L)
                this["${id}_is_watched"] = AndroidTypedEntry("boolean", true)
                this["${id}_is_series"] = AndroidTypedEntry("boolean", true)
                this["${id}_series_id"] = AndroidTypedEntry("string", "homeland")
                this["${id}_season_num"] = AndroidTypedEntry("int", ((i - 1) / 12) + 1)
                this["${id}_episode_num"] = AndroidTypedEntry("int", ((i - 1) % 12) + 1)
            }
        }
        assertEquals(75, AndroidWatchHistoryManager.getWatchedEpisodeIds().size)
        assertEquals(75, AndroidWatchHistoryManager.snapshotLedgerV3().items.size)
        assertTrue(AndroidWatchHistoryManager.isEpisodeWatched("homeland_ep_1"))
        assertTrue(AndroidWatchHistoryManager.isEpisodeWatched("homeland_ep_75"))
    }
}
