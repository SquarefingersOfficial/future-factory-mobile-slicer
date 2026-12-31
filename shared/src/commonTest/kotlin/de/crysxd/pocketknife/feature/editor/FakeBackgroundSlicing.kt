package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.background.BackgroundNotification
import de.crysxd.pocketknife.background.BackgroundSlicing

class FakeBackgroundSlicing(
    override var notificationsEnabled: Boolean = false,
) : BackgroundSlicing {
    var quietRequested = 0

    override fun requestQuietNotifications() {
        quietRequested++
    }

    var started = 0
    var finished = 0
    var title: String? = null
    var subtitle: String? = null
    var fraction: Float? = null
    var onCancelled: (() -> Unit)? = null
    val notifications = mutableListOf<BackgroundNotification?>()
    val running get() = started > finished

    override fun start(title: String, subtitle: String, onCancelled: () -> Unit) {
        check(!running) { "start while running" }
        started++
        this.title = title
        this.subtitle = subtitle
        this.onCancelled = onCancelled
    }

    override fun update(fraction: Float, subtitle: String) {
        check(running) { "update while not running" }
        this.fraction = fraction
        this.subtitle = subtitle
    }

    override fun finish(notification: BackgroundNotification?) {
        check(running) { "finish while not running" }
        finished++
        notifications += notification
    }
}
