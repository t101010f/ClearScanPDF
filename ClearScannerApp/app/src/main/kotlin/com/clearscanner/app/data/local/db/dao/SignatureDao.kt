package com.clearscanner.app.data.local.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import com.clearscanner.app.data.local.db.entity.SignatureEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SignatureDao {
    @Query("SELECT * FROM signatures ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<SignatureEntity>>

    @Query("SELECT * FROM signatures WHERE id = :id")
    suspend fun getById(id: Long): SignatureEntity?

    @Insert
    suspend fun insert(signature: SignatureEntity): Long

    @Delete
    suspend fun delete(signature: SignatureEntity)
}
