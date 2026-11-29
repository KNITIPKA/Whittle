package com.whittle.photos

import android.net.Uri
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.whittle.photos.ui.VideoPlaybackState
import com.whittle.photos.ui.WithSharedExoPlayer
import com.whittle.photos.ui.rememberVideoPlaybackState
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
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
}
