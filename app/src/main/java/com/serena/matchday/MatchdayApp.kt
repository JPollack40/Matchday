package com.serena.matchday

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.svg.SvgDecoder
import com.serena.matchday.alerts.Alerts
import com.serena.matchday.data.Prefs
import com.serena.matchday.data.Repository

class MatchdayApp : Application(), SingletonImageLoader.Factory {
    lateinit var repo: Repository
        private set

    override fun onCreate() {
        super.onCreate()
        repo = Repository(this, Prefs(this))
        Alerts.createChannels(this)
        Alerts.scheduleBackgroundRefresh(this, repo.prefs.settings.value.backgroundRefresh)
    }

    /** Logos are loaded from the feeds at run time and cached on the phone (NHL logos are SVG). */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(SvgDecoder.Factory()) }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("logos")).maxSizeBytes(30L * 1024 * 1024).build() }
        .build()
}
