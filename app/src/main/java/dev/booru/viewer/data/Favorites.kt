package dev.booru.viewer.data

import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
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
import dev.booru.viewer.domain.Post
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

@Entity(tableName = "favorites")
data class FavoriteEntity(@PrimaryKey val key: String, val postJson: String, val savedAt: Long)

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites ORDER BY savedAt DESC")
    fun observe(): Flow<List<FavoriteEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entity: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE `key` = :key")
    suspend fun delete(key: String)
}

@Database(entities = [FavoriteEntity::class], version = 1, exportSchema = false)
abstract class FavoriteDatabase : RoomDatabase() {
    abstract fun favorites(): FavoriteDao
}

class FavoritesRepository(context: Context) {
    private val dao = Room.databaseBuilder(context, FavoriteDatabase::class.java, "favorites.db").build().favorites()

    val posts: Flow<List<Post>> = dao.observe().map { rows ->
        rows.mapNotNull { runCatching { Json.decodeFromString<Post>(it.postJson) }.getOrNull() }
    }.flowOn(Dispatchers.Default)

    suspend fun set(post: Post, favorite: Boolean) {
        if (favorite) dao.put(FavoriteEntity(post.key, Json.encodeToString(post), System.currentTimeMillis()))
        else dao.delete(post.key)
    }
}
