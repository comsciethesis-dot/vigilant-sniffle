package com.vedit.core.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = [ProjectEntity::class], version = 1, exportSchema = true)
abstract class VeditDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
}
