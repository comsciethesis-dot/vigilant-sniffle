package com.vedit.core.data.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.vedit.core.data.db.ProjectDao
import com.vedit.core.data.db.VeditDatabase
import com.vedit.core.data.log.FileLogSink
import com.vedit.core.project.BackupManager
import com.vedit.core.project.ProjectStore
import com.vedit.core.project.SessionMarkers
import com.vedit.core.project.VeditArchive
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher

/** Scope that outlives screens, for saves that must finish (for example after `onStop`). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides @Singleton @IoDispatcher
    fun ioDispatcher(): CoroutineDispatcher = Dispatchers.IO

    @Provides @Singleton @ApplicationScope
    fun appScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Projects live in app-private storage: `files/projects/<id>/`. */
    @Provides @Singleton
    fun projectStore(@ApplicationContext context: Context): ProjectStore = ProjectStore(context.filesDir)

    @Provides @Singleton
    fun backupManager(store: ProjectStore): BackupManager = BackupManager(store)

    @Provides @Singleton
    fun veditArchive(store: ProjectStore): VeditArchive = VeditArchive(store)

    @Provides @Singleton
    fun sessionMarkers(@ApplicationContext context: Context): SessionMarkers = SessionMarkers(context.filesDir)

    @Provides @Singleton
    fun database(@ApplicationContext context: Context): VeditDatabase =
        // The index is rebuildable from manifests, so a schema change may simply recreate it.
        Room.databaseBuilder(context, VeditDatabase::class.java, "vedit-index.db")
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    @Provides
    fun projectDao(db: VeditDatabase): ProjectDao = db.projectDao()

    @Provides @Singleton
    fun dataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("settings") }

    @Provides @Singleton
    fun fileLogSink(@ApplicationContext context: Context): FileLogSink = FileLogSink(File(context.filesDir, "logs"))
}
