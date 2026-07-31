package com.whittle.photos

import android.net.Uri
import com.whittle.photos.data.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class Milestone1StressTest {

    // Mirroring ThreadLocal SimpleDateFormat mechanism from SwipeDeckScreen.kt
    private val captionDateFormat = ThreadLocal.withInitial {
        SimpleDateFormat("d MMMM yyyy", Locale.getDefault())
    }

    private fun captionTitleTest(dateSeconds: Long, displayName: String): String =
        if (dateSeconds > 0) {
            val formatter = captionDateFormat.get() ?: SimpleDateFormat("d MMMM yyyy", Locale.getDefault())
            formatter.format(Date(dateSeconds * 1000L))
        } else {
            displayName
        }

    // Helper class to test WhittleViewModel's @Volatile cachedAlbumPresenceSet pattern
    private class ViewModelCacheHarness {
        @Volatile
        var cachedAlbumPresenceSet: Set<Long> = emptySet()

        fun updateFromMedia(media: List<MediaItem>) {
            if (media.isEmpty()) {
                cachedAlbumPresenceSet = emptySet()
                return
            }
            cachedAlbumPresenceSet = media.map { it.bucketId }.toSet()
        }

        fun hasMediaForAlbum(albumId: Long): Boolean {
            val presence = cachedAlbumPresenceSet
            if (presence.isNotEmpty()) {
                return presence.contains(albumId)
            }
            return false
        }
    }

    @Test
    fun testThreadLocalSimpleDateFormatConcurrency() {
        val threadCount = 50
        val iterationsPerThread = 5000
        val executor = Executors.newFixedThreadPool(threadCount)
        val latch = CountDownLatch(threadCount)
        val errorCount = AtomicInteger(0)

        // Sample date timestamps
        val baseSeconds = 1747310400L

        for (t in 0 until threadCount) {
            executor.submit {
                try {
                    val threadDateSeconds = baseSeconds + (t * 86400L)
                    val expected = SimpleDateFormat("d MMMM yyyy", Locale.getDefault()).format(Date(threadDateSeconds * 1000L))
                    for (i in 0 until iterationsPerThread) {
                        val formatted = captionTitleTest(threadDateSeconds, "photo.jpg")
                        if (formatted != expected) {
                            errorCount.incrementAndGet()
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                    errorCount.incrementAndGet()
                } finally {
                    latch.countDown()
                }
            }
        }

        val completed = latch.await(15, TimeUnit.SECONDS)
        executor.shutdown()

        assertTrue("Stress test completed within timeout", completed)
        assertEquals("ThreadLocal SimpleDateFormat encountered 0 concurrency errors", 0, errorCount.get())
    }

    @Test
    fun testNonThreadLocalSimpleDateFormatFailsUnderConcurrency() {
        // Demonstrating that shared SimpleDateFormat without ThreadLocal FAILS when threads format different dates
        val sharedFormatter = SimpleDateFormat("d MMMM yyyy", Locale.getDefault())
        val threadCount = 30
        val iterationsPerThread = 5000
        val executor = Executors.newFixedThreadPool(threadCount)
        val latch = CountDownLatch(threadCount)
        val exceptionOrMismatchCount = AtomicInteger(0)

        val baseSeconds = 1747310400L

        for (t in 0 until threadCount) {
            executor.submit {
                try {
                    val threadDateSeconds = baseSeconds + (t * 86400L * 30) // different months/years
                    val expected = SimpleDateFormat("d MMMM yyyy", Locale.getDefault()).format(Date(threadDateSeconds * 1000L))
                    for (i in 0 until iterationsPerThread) {
                        val result = sharedFormatter.format(Date(threadDateSeconds * 1000L))
                        if (result != expected) {
                            exceptionOrMismatchCount.incrementAndGet()
                        }
                    }
                } catch (e: Throwable) {
                    exceptionOrMismatchCount.incrementAndGet()
                } finally {
                    latch.countDown()
                }
            }
        }

        latch.await(10, TimeUnit.SECONDS)
        executor.shutdown()

        println("Shared SimpleDateFormat failure/mismatch count under concurrency: ${exceptionOrMismatchCount.get()}")
        assertTrue("Non-ThreadLocal SimpleDateFormat showed concurrent failures as expected", exceptionOrMismatchCount.get() > 0)
    }

    @Test
    fun testVolatileCachedAlbumPresenceSetConcurrency() {
        // Test WhittleViewModel's cachedAlbumPresenceSet pattern:
        // Background threads update cachedAlbumPresenceSet via volatile write.
        // Reader threads execute hasMediaForAlbum via volatile read.
        val harness = ViewModelCacheHarness()

        val readerCount = 20
        val writerCount = 5
        val durationMs = 2000L
        val startTime = System.currentTimeMillis()
        val executor = Executors.newFixedThreadPool(readerCount + writerCount)
        val errorCount = AtomicInteger(0)
        val readOperations = AtomicInteger(0)

        // Writers continuously build new sets and assign to volatile property
        for (w in 0 until writerCount) {
            executor.submit {
                var cycle = 0L
                while (System.currentTimeMillis() - startTime < durationMs) {
                    cycle++
                    val activeIds = HashSet<Long>()
                    for (id in 1L..50L) {
                        if ((id + cycle) % 2L == 0L) {
                            activeIds.add(id)
                        }
                    }
                    harness.cachedAlbumPresenceSet = activeIds
                    Thread.sleep(1)
                }
            }
        }

        // Readers continuously read cachedAlbumPresenceSet and call contains via hasMediaForAlbum
        for (r in 0 until readerCount) {
            executor.submit {
                while (System.currentTimeMillis() - startTime < durationMs) {
                    try {
                        val checkId = (1..50).random().toLong()
                        val hasMedia = harness.hasMediaForAlbum(checkId)
                        readOperations.incrementAndGet()
                    } catch (e: Exception) {
                        e.printStackTrace()
                        errorCount.incrementAndGet()
                    }
                }
            }
        }

        executor.shutdown()
        executor.awaitTermination(10, TimeUnit.SECONDS)

        println("Total concurrent reads executed: ${readOperations.get()}")
        assertEquals("Volatile cachedAlbumPresenceSet had 0 concurrency errors", 0, errorCount.get())
        assertTrue("Reader threads performed operations", readOperations.get() > 1000)
    }

    @Test
    fun testEmptyMediaResetsCachedAlbumPresenceSet() {
        val harness = ViewModelCacheHarness()
        val item = MediaItem(
            id = 101L,
            uri = android.net.TestUri,
            displayName = "sample.jpg",
            bucketId = 42L,
            bucketName = "Camera",
            dateSeconds = 1700000000L,
            sizeBytes = 1024L,
            isVideo = false,
            durationMs = 0L,
            dateExpiresSeconds = 0L
        )

        harness.updateFromMedia(listOf(item))
        assertTrue("Presence set should contain bucketId 42L", harness.hasMediaForAlbum(42L))

        // Reset with empty list (mimicking buildAlbums behavior on empty media list)
        harness.updateFromMedia(emptyList())
        assertFalse("Presence set should be empty after empty media update", harness.hasMediaForAlbum(42L))
        assertTrue("Presence set is emptySet()", harness.cachedAlbumPresenceSet.isEmpty())
    }
}
