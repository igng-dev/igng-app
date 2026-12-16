package net.igng.ink

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.model.InkSiteEndpoints

class InkApplication : Application(), SingletonImageLoader.Factory, net.igng.ink.feature.creator.CreatorHost {

    override lateinit var container: InkAppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = InkAppContainer(
            context = this,
            endpoints = InkSiteEndpoints(
                apiBaseUrl = BuildConfig.IGNG_API_BASE_URL,
                ssoBaseUrl = BuildConfig.IGNG_SSO_BASE_URL,
                inkWebBaseUrl = BuildConfig.IGNG_INK_BASE_URL,
                bbsDashBaseUrl = BuildConfig.IGNG_BBS_DASH_BASE_URL,
            ),
            appVersion = BuildConfig.VERSION_NAME,
            appVersionCode = BuildConfig.VERSION_CODE,
            appPackageName = BuildConfig.APPLICATION_ID,
        )
        container.warmCoreDiskCaches()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::container.isInitialized && level >= TRIM_MEMORY_BACKGROUND) {
            container.trimMemory(aggressive = level > TRIM_MEMORY_BACKGROUND)
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = container.imageLoader
}
