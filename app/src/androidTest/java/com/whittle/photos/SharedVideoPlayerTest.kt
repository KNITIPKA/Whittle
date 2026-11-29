package com.whittle.photos

import android.net.Uri
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.whittle.photos.ui.VideoPlaybackState
import com.whittle.photos.ui.VideoSurface
import com.whittle.photos.ui.WithSharedExoPlayer
import com.whittle.photos.ui.rememberVideoPlaybackState
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@OptIn(markerClass = [UnstableApi::class])
class SharedVideoPlayerTest {
    @Test
    fun replacingTheTopVideoRetainsItsMediaOnTheSharedPlayer() {
        // Only timeline binding is under test. No codec or media library is needed.
        val uris = listOf(Uri.parse("file:///dev/null#first"), Uri.parse("file:///dev/null#second"))
        val selected = mutableIntStateOf(0)
        val ready = List(uris.size) { CountDownLatch(1) }
        val playback = arrayOfNulls<VideoPlaybackState>(uris.size)

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    WithSharedExoPlayer {
                        val index = selected.intValue
                        key(index) {
                            val active = rememberVideoPlaybackState(uris[index], soundEnabled = false)
                            SideEffect {
                                if (active != null) {
                                    playback[index] = active
                                    ready[index].countDown()
                                }
                            }
                        }
                    }
                }
            }

            assertTrue("The first card never attached", ready[0].await(5, TimeUnit.SECONDS))
            scenario.onActivity {
                assertEquals(uris[0], playback[0]?.player?.currentMediaItem?.localConfiguration?.uri)
                selected.intValue = 1
            }

            assertTrue("The second card never attached", ready[1].await(5, TimeUnit.SECONDS))
            scenario.onActivity {
                assertSame(playback[0]?.player, playback[1]?.player)
                assertEquals(uris[1], playback[1]?.player?.currentMediaItem?.localConfiguration?.uri)
            }
        }
    }

    @Test
    fun bothVideoCardsRenderTheirOwnFirstFrame() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val files = List(2) {
            File.createTempFile("whittle-video", ".mp4", instrumentation.targetContext.cacheDir)
        }
        try {
            for (file in files) {
                // A half-second synthetic H.264 clip, independent of the device's media library.
                instrumentation.context.assets.open("video-first-frame.mp4").use { input ->
                    file.outputStream().use { output -> input.copyTo(output) }
                }
            }

            val selected = mutableIntStateOf(0)
            val firstFrames = List(files.size) { CountDownLatch(1) }
            val attached = arrayOfNulls<VideoPlaybackState>(files.size)
            val wasReadyAtAttach = BooleanArray(files.size)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        WithSharedExoPlayer {
                            val index = selected.intValue
                            key(index) {
                                val playback = rememberVideoPlaybackState(Uri.fromFile(files[index]), soundEnabled = false)
                                if (playback != null) {
                                    VideoSurface(playback, Modifier.fillMaxSize())
                                    SideEffect {
                                        if (attached[index] == null) {
                                            attached[index] = playback
                                            wasReadyAtAttach[index] = playback.firstFrameRendered
                                        }
                                    }
                                    LaunchedEffect(playback) {
                                        snapshotFlow { playback.firstFrameRendered }.first { it }
                                        firstFrames[index].countDown()
                                    }
                                }
                            }
                        }
                    }
                }

                assertTrue("The first video never rendered", firstFrames[0].await(10, TimeUnit.SECONDS))
                scenario.onActivity { selected.intValue = 1 }
                assertTrue("The replacement video never rendered", firstFrames[1].await(10, TimeUnit.SECONDS))

                scenario.onActivity {
                    assertFalse(wasReadyAtAttach[0])
                    assertFalse(wasReadyAtAttach[1])
                    assertSame(attached[0]?.player, attached[1]?.player)
                    assertEquals(Uri.fromFile(files[1]), attached[1]?.player?.currentMediaItem?.localConfiguration?.uri)
                }
            }
        } finally {
            files.forEach { it.delete() }
        }
    }
}
