package de.nextinternet.kitsch.core.notifications

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tracks whether any Activity of Kitsch is currently visible in the foreground,
 * as well as the currently resumed Activity for safe in-task Activity launches.
 */
@Singleton
class AppForegroundTracker @Inject constructor() : Application.ActivityLifecycleCallbacks {

    private val startedCount = AtomicInteger(0)

    @Volatile
    private var isChangingConfigurations: Boolean = false

    @Volatile
    private var resumedActivityRef: WeakReference<Activity>? = null

    private val onResumeListeners = CopyOnWriteArrayList<(Activity) -> Unit>()

    val isInForeground: Boolean
        get() = startedCount.get() > 0 || isChangingConfigurations

    val currentResumedActivity: Activity?
        get() = resumedActivityRef?.get()?.takeUnless { it.isFinishing || it.isDestroyed }

    fun addOnResumeListener(listener: (Activity) -> Unit) {
        onResumeListeners.addIfAbsent(listener)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityStarted(activity: Activity) {
        startedCount.incrementAndGet()
        isChangingConfigurations = false
    }

    override fun onActivityResumed(activity: Activity) {
        resumedActivityRef = WeakReference(activity)
        onResumeListeners.forEach { listener ->
            runCatching { listener(activity) }
        }
    }

    override fun onActivityPaused(activity: Activity) {
        if (resumedActivityRef?.get() === activity) {
            resumedActivityRef = null
        }
    }

    override fun onActivityStopped(activity: Activity) {
        isChangingConfigurations = activity.isChangingConfigurations
        startedCount.updateAndGet { (it - 1).coerceAtLeast(0) }
    }

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) {
        if (resumedActivityRef?.get() === activity) {
            resumedActivityRef = null
        }
    }
}
