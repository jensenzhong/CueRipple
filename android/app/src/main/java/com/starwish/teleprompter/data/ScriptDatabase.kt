package com.starwish.teleprompter.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow
import java.util.UUID

const val MAX_SCRIPT_CHARS = 100_000

fun newScript(title: String = "", text: String = "", now: Long = System.currentTimeMillis()): ScriptEntity {
    require(text.length <= MAX_SCRIPT_CHARS) { "稿件超过 10 万字，请分篇导入" }
    return ScriptEntity(UUID.randomUUID().toString(), title.take(60), text, now, now)
}

data class ScriptSummary(val id: String, val title: String, val size: Int)

@Entity(tableName = "scripts")
data class ScriptEntity(
    @PrimaryKey val id: String,
    val title: String,
    val text: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Dao
interface ScriptDao {
    @Query("SELECT id, title, length(text) AS size FROM scripts ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ScriptSummary>>

    @Query("SELECT * FROM scripts ORDER BY updatedAt DESC LIMIT 1")
    suspend fun latest(): ScriptEntity?

    @Query("SELECT * FROM scripts WHERE id = :id LIMIT 1")
    suspend fun find(id: String): ScriptEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(script: ScriptEntity)

}

@Database(entities = [ScriptEntity::class], version = 1, exportSchema = true)
abstract class ScriptDatabase : RoomDatabase() {
    abstract fun scripts(): ScriptDao

    companion object {
        @Volatile private var instance: ScriptDatabase? = null

        fun get(context: Context): ScriptDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, ScriptDatabase::class.java, "starwish-scripts.db")
                .build()
                .also { instance = it }
        }
    }
}
