package com.whittle.photos

import org.junit.Assert.assertEquals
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
}
