package com.vedit.core.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects WHERE :query = '' OR name LIKE '%' || :query || '%' OR folder LIKE '%' || :query || '%'")
    fun search(query: String): Flow<List<ProjectEntity>>

    @Query("SELECT DISTINCT folder FROM projects WHERE folder IS NOT NULL ORDER BY folder COLLATE NOCASE")
    fun folders(): Flow<List<String>>

    @Query("SELECT * FROM projects WHERE id = :id")
    suspend fun get(id: String): ProjectEntity?

    @Upsert
    suspend fun upsert(entity: ProjectEntity)

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM projects")
    suspend fun deleteAll()

    @Transaction
    suspend fun replaceAll(entities: List<ProjectEntity>) {
        deleteAll()
        entities.forEach { upsert(it) }
    }
}
