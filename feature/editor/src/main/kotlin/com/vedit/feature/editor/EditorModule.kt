package com.vedit.feature.editor

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import com.vedit.core.data.di.ApplicationScope
import com.vedit.engine.media.timeline.TimelineAssetCache
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object EditorModule {
    /** One cache for the whole app; it drops thumbnail strips when the system asks for memory. */
    @Provides @Singleton
    fun timelineAssets(@ApplicationContext context: Context, @ApplicationScope scope: CoroutineScope): TimelineAssetCache {
        val cache = TimelineAssetCache(context, scope)
        context.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) = cache.onTrimMemory(level)
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = cache.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
        })
        return cache
    }
}
