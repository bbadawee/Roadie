package io.roadie.app

import android.content.ComponentName
import android.os.Handler
import android.os.Looper
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class RoadiePlaybackServiceTest {

    private fun <T> onMain(block: () -> T): T {
        val f = CompletableFuture<T>()
        Handler(Looper.getMainLooper()).post {
            try {
                f.complete(block())
            } catch (t: Throwable) {
                f.completeExceptionally(t)
            }
        }
        return f.get(15, TimeUnit.SECONDS)
    }

    @Test
    fun androidAutoBrowseAndPlayFirstItem() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val token = SessionToken(context, ComponentName(context, RoadiePlaybackService::class.java))
        val browser = onMain {
            MediaBrowser.Builder(context, token).buildAsync()
        }.get(10, TimeUnit.SECONDS)

        try {
            val rootResult = onMain { browser.getLibraryRoot(null) }.get(10, TimeUnit.SECONDS)
            assertNotNull("Root should not be null", rootResult.value)

            val homeResult = onMain { browser.getChildren("home", 0, 10, null) }.get(15, TimeUnit.SECONDS)
            val items = homeResult.value
            assertNotNull("Home items should not be null", items)
            assertTrue("Home items should not be empty", !items.isNullOrEmpty())

            val first = items!!.first()
            val readyLatch = CountDownLatch(1)
            var capturedError: PlaybackException? = null
            var reachedReady = false

            onMain {
                browser.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY) {
                            reachedReady = true
                            readyLatch.countDown()
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        capturedError = error
                        readyLatch.countDown()
                    }
                })
                browser.setMediaItem(first)
                browser.prepare()
                browser.play()
            }

            readyLatch.await(20, TimeUnit.SECONDS)
            assertEquals("Playback error: ${capturedError?.errorCodeName}: ${capturedError?.message}", null, capturedError)
            assertTrue("Player never reached STATE_READY for ${first.mediaId}", reachedReady)
        } finally {
            onMain { browser.release() }
        }
    }
}
