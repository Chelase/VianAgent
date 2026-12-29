package com.vian.agent.core.moss

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackLedgerTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun pcmForMs(ms: Int, sampleRate: Int = MossLiveConfig.OUTPUT_SAMPLE_RATE): ByteArray {
        val frames = sampleRate * ms / 1000
        return ByteArray(frames * 2) // 16-bit mono
    }

    private fun actionOf(raw: String): String =
        json.parseToJsonElement(raw).jsonObject["action"]!!.jsonPrimitive.content

    @Test
    fun `pairs contexts FIFO and emits chunk and run completion receipts after hardware playback`() {
        val ledger = PlaybackLedger()
        ledger.resetFrameCursor(baselineFrames = 1_000L, prerollFrames = 3_840L) // 80ms preroll

        ledger.onAudioStarted("r1", "t1")
        ledger.onContext(AudioContextRef("r1", "t1", "c1"))
        ledger.onContext(AudioContextRef("r1", "t1", "c2"))

        val q1 = ledger.onAudioFrame(pcmForMs(500)) // 24_000 frames: [3840, 27840)
        val q2 = ledger.onAudioFrame(pcmForMs(500)) // 24_000 frames: [27840, 51840)
        assertNotNull(q1)
        assertNotNull(q2)
        assertEquals(3_840L, q1!!.startFrame)
        assertEquals(27_840L, q1.endFrame)
        assertEquals(27_840L, q2!!.startFrame)
        assertEquals(51_840L, q2.endFrame)

        // Still inside preroll + first 400ms -> no chunk completed yet
        val early = ledger.pollPlayed(1_000L + 3_840L + 19_200L)
        assertTrue(early.receiptEvents.isEmpty())

        // Chunk 1 finished
        val afterC1 = ledger.pollPlayed(1_000L + 27_840L)
        assertEquals(listOf("playback.chunk.completed"), afterC1.receiptEvents.map(::actionOf))
        assertEquals("c1", json.parseToJsonElement(afterC1.receiptEvents[0]).jsonObject["chunk_id"]?.jsonPrimitive?.content)

        // Server sends response.audio.done while chunk 2 is still playing -> no playback.completed yet
        val doneEarly = ledger.onAudioDone("r1", "t1")
        assertTrue(doneEarly.receiptEvents.isEmpty())

        // Chunk 2 finishes -> emits playback.chunk.completed AND playback.completed
        val afterC2 = ledger.pollPlayed(1_000L + 51_840L)
        assertEquals(listOf("playback.chunk.completed", "playback.completed"), afterC2.receiptEvents.map(::actionOf))
        assertTrue("r1" in afterC2.completedRunIds)
        assertFalse(ledger.hasOutstanding("r1"))
    }

    @Test
    fun `barge-in stop reports ONLY partial ms of uncompleted head chunk not prior completed chunks`() {
        val ledger = PlaybackLedger()
        ledger.resetFrameCursor(baselineFrames = 0L, prerollFrames = 3_840L) // 80ms preroll

        ledger.onAudioStarted("r1", "t1")
        ledger.onContext(AudioContextRef("r1", "t1", "c1"))
        ledger.onContext(AudioContextRef("r1", "t1", "c2"))
        ledger.onContext(AudioContextRef("r1", "t1", "c3"))

        ledger.onAudioFrame(pcmForMs(500)) // c1: [3840, 27840)
        ledger.onAudioFrame(pcmForMs(500)) // c2: [27840, 51840)
        ledger.onAudioFrame(pcmForMs(500)) // c3: [51840, 75840)

        // Suppose c1 completely finished (24000 frames) AND 200ms (9600 frames) of c2 played before stop!
        // Total played frames = 3840 (preroll) + 24000 (c1) + 9600 (200ms of c2) = 37440
        val stop = ledger.onAudioStop(
            runId = "r1",
            turnId = "t1",
            playedFramesAtStop = 37_440L,
            reason = "interrupted",
        )

        // c1 was completed -> acked first; then playback.stopped reports ONLY 200ms (NOT 700ms!)
        assertEquals(listOf("playback.chunk.completed", "playback.stopped"), stop.receiptEvents.map(::actionOf))
        assertEquals(200, stop.partialMs)
        val stoppedObj = json.parseToJsonElement(stop.receiptEvents[1]).jsonObject
        assertEquals(200, stoppedObj["played_audio_ms"]?.jsonPrimitive?.int)
        assertEquals("interrupted", stoppedObj["reason"]?.jsonPrimitive?.content)

        // Duplicate stop must not emit another playback.stopped
        val duplicateStop = ledger.onAudioStop("r1", "t1", playedFramesAtStop = 37_440L)
        assertTrue(duplicateStop.receiptEvents.isEmpty())

        // Late frame arriving for stopped run is dropped
        ledger.onContext(AudioContextRef("r1", "t1", "c4"))
        assertNull(ledger.onAudioFrame(pcmForMs(100)))

        // Late audio.done for stopped run must not emit playback.completed
        assertTrue(ledger.onAudioDone("r1", "t1").receiptEvents.isEmpty())
    }

    @Test
    fun `stop increments generation and preserves other run chunks for requeue`() {
        val ledger = PlaybackLedger()
        ledger.resetFrameCursor(baselineFrames = 0L, prerollFrames = 0L)

        ledger.onAudioStarted("r1", "t1")
        ledger.onContext(AudioContextRef("r1", "t1", "c1"))
        val chunkR1 = ledger.onAudioFrame(pcmForMs(400))!!
        val genBefore = ledger.generation
        assertTrue(ledger.isGenerationCurrent(chunkR1.generation))

        ledger.onAudioStarted("r2", "t2")
        ledger.onContext(AudioContextRef("r2", "t2", "c1"))
        ledger.onAudioFrame(pcmForMs(300))

        val stop = ledger.onAudioStop("r1", "t1", playedFramesAtStop = 4_800L) // 100ms into r1
        assertEquals(100, stop.partialMs)
        assertEquals(genBefore + 1L, ledger.generation)
        assertFalse(ledger.isGenerationCurrent(chunkR1.generation))
        assertEquals(1, stop.remainingOtherRunChunks.size)
        assertEquals("r2", stop.remainingOtherRunChunks[0].ref.runId)

        val requeued = ledger.requeueOtherRunChunks(
            chunks = stop.remainingOtherRunChunks,
            newBaselineFrames = 4_800L,
            newPrerollFrames = 3_840L,
        )
        assertEquals(1, requeued.size)
        assertEquals(3_840L, requeued[0].startFrame)
        assertEquals(3_840L + 14_400L, requeued[0].endFrame)
        assertTrue(ledger.isGenerationCurrent(requeued[0].generation))
    }

    @Test
    fun `drops audio frame with no preceding context and completes audio-less reply immediately`() {
        val ledger = PlaybackLedger()
        assertNull(ledger.onAudioFrame(pcmForMs(100)))

        val audioLess = ledger.onAudioDone("r_silent", "t_silent")
        assertEquals(listOf("playback.completed"), audioLess.receiptEvents.map(::actionOf))
    }
}
