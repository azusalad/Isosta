package io.github.azusalad.isosta

import android.app.Activity
import android.app.Application
import android.os.Bundle
import io.github.azusalad.isosta.data.AppContainer
import io.github.azusalad.isosta.data.DefaultAppContainer
import java.lang.ref.WeakReference

// The application object is attached to the application container
class IsostaApplication : Application() {

    companion object {
        // Should match the WebView's own user agent as closely as possible,
        // since the Cloudflare cf_clearance cookie is bound to the UA.  This is
        // used for image loading (Glide/Coil) which happens outside the WebView.
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/123.0.0.0 Mobile Safari/537.36"

        // Tracks the currently resumed Activity so that the Cloudflare fetcher
        // can attach a visible WebView when an interactive challenge appears.
        private var currentActivityRef: WeakReference<Activity>? = null

        val currentActivity: Activity?
            get() = currentActivityRef?.get()
    }

    // Stores the default app container object.  lateinit because the container variable
    // will be initialized when onCreate() is called
    lateinit var container: AppContainer
    override fun onCreate() {
        super.onCreate()
        container = DefaultAppContainer(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                currentActivityRef = WeakReference(activity)
            }

            override fun onActivityPaused(activity: Activity) {
                if (currentActivityRef?.get() === activity) {
                    currentActivityRef = null
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

}
