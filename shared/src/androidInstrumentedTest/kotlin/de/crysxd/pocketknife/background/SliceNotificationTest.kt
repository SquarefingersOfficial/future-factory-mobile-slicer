package de.crysxd.pocketknife.background

import android.app.Notification
import android.app.NotificationManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The progress notification qualifies as a Live Update (background-slicing spec AC12). */
class SliceNotificationTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun build(fraction: Float): Notification {
        AndroidBackgroundSlicing(context) // creates the channels
        return AndroidBackgroundSlicing.Session(
            title = "Slicing Cube",
            subtitle = "Generating supports",
            fraction = fraction,
            onCancelled = {},
        ).buildNotification(context)
    }

    @Test
    fun ac12_requestsPromotionWithPercentChip() {
        val notification = build(fraction = 0.426f)
        assertTrue(NotificationCompat.isRequestPromotedOngoing(notification))
        assertEquals(expected = "42%", actual = NotificationCompat.getShortCriticalText(notification))
        assertEquals(expected = 426, actual = notification.extras.getInt(Notification.EXTRA_PROGRESS))
        assertEquals(expected = 1000, actual = notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
    }

    @Test
    fun ac12_channelShowsOnLockScreenWithoutSound() {
        val channel = context.getSystemService(NotificationManager::class.java)
            .also { AndroidBackgroundSlicing(context) }
            .getNotificationChannel(AndroidBackgroundSlicing.CHANNEL_PROGRESS)
        assertEquals(expected = NotificationManager.IMPORTANCE_DEFAULT, actual = channel.importance)
        assertNull(channel.sound)
        assertFalse(channel.shouldVibrate())
    }

    @Test
    fun ac12_showsOnLockScreenWithSensitiveContentHidden() {
        assertEquals(expected = Notification.VISIBILITY_PUBLIC, actual = build(fraction = 0.5f).visibility)
    }

    @Test
    fun ac12_hasPromotableCharacteristics() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA)
        assertTrue(NotificationCompat.hasPromotableCharacteristics(build(fraction = 0f)))
        assertTrue(NotificationCompat.hasPromotableCharacteristics(build(fraction = 1f)))
    }
}
