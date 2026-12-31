package de.crysxd.pocketknife.feature.pro

import android.app.Activity
import java.lang.ref.WeakReference

/**
 * The Activity Play's purchase sheet launches from. `MainActivity` sets itself in `onResume` and clears itself in `onPause`; only a weak
 * reference is kept, so nothing is leaked. No Activity (app in the background) means a purchase answers `Failed`.
 */
class ActivityHolder {
    private var ref: WeakReference<Activity>? = null

    @Synchronized
    fun set(activity: Activity) {
        ref = WeakReference(activity)
    }

    /** Clears only when [activity] is still the held one (a new Activity may already have resumed). */
    @Synchronized
    fun clear(activity: Activity) {
        if (ref?.get() === activity) ref = null
    }

    @Synchronized
    fun get(): Activity? = ref?.get()?.takeUnless { it.isFinishing || it.isDestroyed }
}
