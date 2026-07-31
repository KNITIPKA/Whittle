package com.whittle.photos.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TAG = "WhittleBaselineProfile"

/**
 * How long to wait for a screen to settle. Deliberately short: every one of these is paid on every
 * iteration, and a miss just means one journey covers a little less — never a broken profile.
 */
private const val SETTLE_MS = 3_000L

/**
 * Walks the journeys that matter for perceived speed, so their code paths get AOT-compiled at
 * install time: cold start, the album grid scroll, and a card-sorting run.
 *
 * Every journey is best-effort. The app might be on the onboarding screen, might not have media
 * permission, might have an empty gallery, and UiAutomator objects go stale the moment the screen
 * changes underneath them — none of that should fail profile generation. A run that only manages
 * cold start still produces a valid and useful profile; it just covers less. So each step is
 * isolated: it logs what went wrong and the next one still gets its turn.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    private val device: UiDevice
        get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Test
    fun generate() {
        rule.collect(
            packageName = targetPackage,
            // The defaults are maxIterations = 15, stableIterations = 3. Each iteration resets the
            // app's compiled state, cold-starts it and replays every journey, so on a real gallery
            // the defaults tie up the phone for a quarter of an hour. Five attempts converging on
            // two stable results gives an equivalent profile in a couple of minutes.
            maxIterations = 5,
            stableIterations = 2,
        ) {
            pressHome()
            startActivityAndWait()

            // The splash holds until the first library load finishes.
            device.waitForIdle()
            device.wait(Until.hasObject(By.scrollable(true)), SETTLE_MS)

            step("home grid") { scrollHomeGrid() }
            step("album grid") { openFirstAlbumAndScroll() }
            step("sorting deck") { sortAFewCards() }
        }
    }

    /**
     * Run one journey, swallowing anything it throws. UiAutomator's StaleObjectException in
     * particular is routine here: any of these gestures can navigate the screen out from under the
     * node we are holding.
     */
    private fun step(name: String, block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            android.util.Log.w(TAG, "journey '$name' stopped early: ${t.javaClass.simpleName}: ${t.message}")
        }
        device.waitForIdle()
    }

    /** Freshly-resolved scrollable, so we never fling a node that has gone stale. */
    private fun scrollable(): UiObject2? =
        device.wait(Until.findObject(By.scrollable(true)), SETTLE_MS)?.apply {
            setGestureMargin(device.displayWidth / 5)
        }

    /** Fling the current scrollable [times] times, re-resolving it before each gesture. */
    private fun flingScrollable(times: Int, direction: Direction) {
        repeat(times) {
            val target = scrollable() ?: return
            try {
                target.fling(direction)
            } catch (t: Throwable) {
                android.util.Log.w(TAG, "fling skipped: ${t.javaClass.simpleName}")
                return
            }
            device.waitForIdle()
        }
    }

    // --- journeys ---

    /** The home screen's album grid. */
    private fun scrollHomeGrid() {
        flingScrollable(1, Direction.DOWN)
        flingScrollable(1, Direction.UP)
    }

    /**
     * Open an album and fling its photo grid hard. This is the path the lazy-grid cache window, the
     * tile placeholder and the thumbnail fetcher all live on — the "torn scrolling" journey.
     */
    private fun openFirstAlbumAndScroll() {
        // The hero "All media" card sits at the top of the home grid.
        device.click(device.displayWidth / 2, (device.displayHeight * 0.32).toInt())
        device.waitForIdle()
        device.wait(Until.hasObject(By.scrollable(true)), SETTLE_MS)

        // Two hard flings is enough to compile the scroll path; more is just phone time.
        flingScrollable(2, Direction.DOWN)
        flingScrollable(1, Direction.UP)
    }

    /**
     * Run a short sorting session: this compiles the deck's gesture handling, the card transforms,
     * the fly-away animation and the image pipeline at full-screen sizes.
     */
    private fun sortAFewCards() {
        // Tap the first thumbnail to enter the deck at that photo.
        device.click(device.displayWidth / 4, device.displayHeight / 3)
        device.waitForIdle()

        val midY = device.displayHeight / 2
        val left = device.displayWidth / 6
        val right = device.displayWidth * 5 / 6

        // One of each commit direction compiles both paths.
        device.swipe(left, midY, right, midY, 8)
        device.waitForIdle()
        device.swipe(right, midY, left, midY, 8)
        device.waitForIdle()
        // Back out of the deck, which is also what flushes the batched system trash request.
        device.pressBack()
        device.waitForIdle()
    }

    /**
     * The app id to profile, injected by the baseline-profile Gradle plugin. `targetAppId` (the key
     * in the older generated templates) is not what the 1.5.x plugin passes; it sets
     * `androidx.benchmark.targetPackageName`. Both are accepted so this keeps working either way.
     */
    private val targetPackage: String
        get() {
            val args = InstrumentationRegistry.getArguments()
            return args.getString("androidx.benchmark.targetPackageName")
                ?: args.getString("targetAppId")
                ?: error(
                    "No target package in the instrumentation args — run this through the " +
                        "generateBaselineProfile Gradle tasks, not directly.",
                )
        }
}
