package de.nextinternet.kitsch.core.notifications

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tracks whether any Activity of Kitsch is currently visible in the foreground.
 * Used to suppress "download complete" notifications when the user is already in the app.
 */
@Singleton
class AppForegroundTracker @Inject constructor() : Application.ActivityLifecycleCallbacks {

    private val startedCount = AtomicInteger(0)

    @Volatile
    private var isChangingConfigurations: Boolean = false

    val isInForeground: Boolean
        get() = startedCount.get() > 0 || isChangingConfigurations

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityStarted(activity: Activity) {
        startedCount.incrementAndGet()
        isChangingConfigurations = false
    }

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivityStopped(activity: Activity) {
        isChangingConfigurations = activity.isChangingConfigurations
        startedCount.updateAndGet { (it - 1).coerceAtLeast(0) }
    }

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}
