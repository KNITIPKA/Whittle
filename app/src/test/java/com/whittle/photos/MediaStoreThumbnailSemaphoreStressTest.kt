package com.whittle.photos

import android.os.CancellationSignal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

class MediaStoreThumbnailSemaphoreStressTest {

    private companion object {
        // Mirrors MediaStoreThumbnailFetcher. Lowered from 16 permits / 500 ms: MediaProvider
        // answers loadThumbnail from a single sqlite-backed process, so beyond a handful of
        // requests the extra concurrency only made every request blow the timeout and fall through
        // to decoding the full original — paying for the abandoned provider call as well.
        private const val PERMITS = 6
        private const val TIMEOUT_MS = 700L
    }

    /**
     * Mirrors the exact semaphore + timeout + CancellationSignal implementation in
     * MediaStoreThumbnailFetcher.kt.
     */
    private class SimulatedSystemThumbnailFetcher(
        private val semaphore: Semaphore = Semaphore(PERMITS),
        private val mockLoadDurationMs: Long = 100L,
        private val simulateFailure: Boolean = false,
    ) {
        val activeCount = AtomicInteger(0)
        val maxObservedActive = AtomicInteger(0)
        val completedCount = AtomicInteger(0)
        val timeoutCount = AtomicInteger(0)
        val cancelledSignalCount = AtomicInteger(0)

        suspend fun loadSystemThumbnailOrNull(requestId: Int): String? = semaphore.withPermit {
            val current = activeCount.incrementAndGet()
            maxObservedActive.updateAndGet { maxOf(it, current) }
            try {
                withTimeoutOrNull(TIMEOUT_MS) {
                    val signal = CancellationSignal()
                    val deferred = async(Dispatchers.IO) {
                        try {
                            if (mockLoadDurationMs > 0) {
                                Thread.sleep(mockLoadDurationMs)
                            }
                            if (simulateFailure) {
                                throw RuntimeException("MediaProvider error")
                            }
                            "bitmap_$requestId"
                        } catch (e: InterruptedException) {
                            null
                        } catch (e: Exception) {
                            null
                        }
                    }
                    try {
                        deferred.await()
                    } catch (e: CancellationException) {
                        signal.cancel()
                        cancelledSignalCount.incrementAndGet()
                        throw e
                    }
                }?.also {
                    completedCount.incrementAndGet()
                } ?: run {
                    timeoutCount.incrementAndGet()
                    null
                }
            } finally {
                activeCount.decrementAndGet()
            }
        }

        fun availablePermits(): Int = semaphore.availablePermits
    }

    @Test
    fun testSemaphoreStrictPermitLimitUnderHighConcurrency() = runBlocking {
        val fetcher = SimulatedSystemThumbnailFetcher(mockLoadDurationMs = 50L)
        val totalRequests = 200
        val jobs = List(totalRequests) { id ->
            launch(Dispatchers.Default) {
                val result = fetcher.loadSystemThumbnailOrNull(id)
                assertEquals("bitmap_$id", result)
            }
        }
        jobs.joinAll()

        assertEquals("Max concurrency must never exceed PERMITS", PERMITS, fetcher.maxObservedActive.get())
        assertEquals("All 200 requests should complete successfully", 200, fetcher.completedCount.get())
        assertEquals("Available permits must return to PERMITS", PERMITS, fetcher.availablePermits())
        assertEquals("Active count must return to 0", 0, fetcher.activeCount.get())
    }

    @Test
    fun testQueueTimeoutHandlingWhenMediaProviderIsSlow() = runBlocking {
        // Derived from TIMEOUT_MS rather than hardcoded, so raising the timeout can't silently
        // turn this into a race that sometimes completes instead of timing out.
        val fetcher = SimulatedSystemThumbnailFetcher(mockLoadDurationMs = TIMEOUT_MS + 300L)
        val totalRequests = 32

        val jobs = List(totalRequests) { id ->
            launch(Dispatchers.Default) {
                val result = fetcher.loadSystemThumbnailOrNull(id)
                assertNull("Slow requests (>TIMEOUT_MS) must return null on timeout", result)
            }
        }
        jobs.joinAll()

        assertEquals("All requests should time out", totalRequests, fetcher.timeoutCount.get())
        assertEquals("0 requests should complete successfully", 0, fetcher.completedCount.get())
        assertEquals("Permits must be fully released", PERMITS, fetcher.availablePermits())
    }

    @Test
    fun testRapidFastScrollingSimulationWithFrequentCancellations() = runBlocking {
        val fetcher = SimulatedSystemThumbnailFetcher(mockLoadDurationMs = 150L)
        val totalRequests = 200
        val cancelledCount = AtomicInteger(0)
        val finishedCount = AtomicInteger(0)

        val jobs = List(totalRequests) { id ->
            launch(Dispatchers.Default) {
                try {
                    fetcher.loadSystemThumbnailOrNull(id)
                    finishedCount.incrementAndGet()
                } catch (e: CancellationException) {
                    cancelledCount.incrementAndGet()
                    throw e
                }
            }
        }

        delay(30)
        jobs.filterIndexed { index, _ -> index % 2 == 1 }.forEach { job ->
            job.cancel()
        }

        jobs.joinAll()

        assertEquals("No permits leaked", PERMITS, fetcher.availablePermits())
        assertEquals("Active count 0", 0, fetcher.activeCount.get())
        assertTrue("Max active count reached or approached limit", fetcher.maxObservedActive.get() in 1..PERMITS)
    }

    @Test
    fun testCancellationSignalTriggeredOnCoroutineCancellation() = runBlocking {
        val fetcher = SimulatedSystemThumbnailFetcher(mockLoadDurationMs = 1000L)

        val job = launch(Dispatchers.Default) {
            fetcher.loadSystemThumbnailOrNull(1)
        }

        delay(50)
        job.cancel()
        job.join()

        assertTrue("CancellationSignal should be cancelled on scope cancellation", fetcher.cancelledSignalCount.get() > 0)
        assertEquals("Permit should be immediately restored to PERMITS", PERMITS, fetcher.availablePermits())
    }

    @Test
    fun testSequentialBatchingQueueLatencyAnalysis() = runBlocking {
        // Three permit-fulls of work, each load comfortably inside the timeout so they all
        // complete. Expressed via PERMITS so the round arithmetic stays true if the gate changes.
        val loadMs = 300L
        val rounds = 3
        val fetcher = SimulatedSystemThumbnailFetcher(mockLoadDurationMs = loadMs)
        val totalRequests = PERMITS * rounds

        val startTime = System.currentTimeMillis()
        val jobs = List(totalRequests) { id ->
            launch(Dispatchers.Default) {
                fetcher.loadSystemThumbnailOrNull(id)
            }
        }
        jobs.joinAll()
        val totalDuration = System.currentTimeMillis() - startTime

        // The gate serialises the work into rounds, so this cannot finish in one load's time.
        // A loose lower bound (rounds - 1) keeps it robust on a loaded CI machine.
        assertTrue(
            "Semaphore must serialise $totalRequests requests into ~$rounds rounds of ${loadMs}ms",
            totalDuration >= loadMs * (rounds - 1),
        )
        assertEquals("Permits recovered to PERMITS", PERMITS, fetcher.availablePermits())
    }

    @Test
    fun testJxlInFlightMutexDeduplicationUnderConcurrentRequests() = runBlocking {
        val jxlInFlightMap = ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
        val mediaId = "test_jxl_123"
        val decodeCount = AtomicInteger(0)
        val cacheHitCount = AtomicInteger(0)
        val isCached = java.util.concurrent.atomic.AtomicBoolean(false)

        val coroutineCount = 50
        val jobs = List(coroutineCount) {
            launch(Dispatchers.Default) {
                val lock = jxlInFlightMap.getOrPut(mediaId) { kotlinx.coroutines.sync.Mutex() }
                try {
                    lock.withLock {
                        if (isCached.get()) {
                            cacheHitCount.incrementAndGet()
                        } else {
                            delay(50)
                            decodeCount.incrementAndGet()
                            isCached.set(true)
                        }
                    }
                } finally {
                    jxlInFlightMap.remove(mediaId, lock)
                }
            }
        }
        jobs.joinAll()

        assertEquals("Only 1 decode should have been performed", 1, decodeCount.get())
        assertEquals("Remaining 49 concurrent requests should hit cache", 49, cacheHitCount.get())
        assertTrue("In-flight lock map should be empty", jxlInFlightMap.isEmpty())
    }
}
