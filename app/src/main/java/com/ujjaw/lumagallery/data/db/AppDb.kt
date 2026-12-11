package com.ujjaw.lumagallery.data.db

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val uri: String,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "hidden_folders")
data class HiddenFolderEntity(
    @PrimaryKey val bucketId: Long,
    val name: String
)

@Entity(tableName = "hidden_items")
data class HiddenItemEntity(
    @PrimaryKey val uri: String
)

@Entity(tableName = "persons")
data class PersonEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val centroid: Long,
    val count: Int,
    val coverUri: String?,
    /**
     * Absolute path of a locally saved avatar image (chosen from this person's
     * photos and cropped by the user). Empty means "use a face crop".
     */
    @ColumnInfo(defaultValue = "") val avatarPath: String = "",
    /**
     * Where the current avatar came from: the gallery photo URI the user framed,
     * or the saved avatar file when it was re-cropped from the previous cover.
     * Lets "Edit cover photo" reopen the original instead of the flattened 512px
     * copy. Empty for avatars saved before this was tracked.
     */
    @ColumnInfo(defaultValue = "") val avatarSourceUri: String = ""
)

@Entity(tableName = "content_index")
data class ContentEntity(
    @PrimaryKey val mediaUri: String,
    val text: String,
    val labels: String
)

@Entity(tableName = "faces", indices = [Index("mediaUri"), Index("personId")])
data class FaceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mediaUri: String,
    val personId: Long,
    val hash: Long,
    val l: Float,
    val t: Float,
    val r: Float,
    val b: Float,
    /**
     * 192-d L2-normalised MobileFaceNet identity vector, little-endian floats.
     * Null for rows written by older versions (recomputed on the next scan).
     */
    val embedding: ByteArray? = null
)

/**
 * Marks a photo as already run through face detection. Needed because photos
 * without any face produce no `faces` rows — without this marker they would be
 * re-scanned on every run and the batch would never advance.
 */
@Entity(tableName = "scanned_media")
data class ScannedEntity(
    @PrimaryKey val uri: String
)

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites ORDER BY addedAt DESC")
    fun all(): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorites")
    suspend fun allOnce(): List<FavoriteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun add(e: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE uri = :uri")
    suspend fun remove(uri: String)

    @Query("SELECT COUNT(*) FROM favorites WHERE uri = :uri")
    suspend fun count(uri: String): Int
}

@Dao
interface HiddenDao {
    @Query("SELECT * FROM hidden_folders")
    fun all(): Flow<List<HiddenFolderEntity>>

    @Query("SELECT * FROM hidden_folders")
    suspend fun allOnce(): List<HiddenFolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun hide(e: HiddenFolderEntity)

    @Query("DELETE FROM hidden_folders WHERE bucketId = :bucketId")
    suspend fun unhide(bucketId: Long)
}

@Dao
interface HiddenItemDao {
    @Query("SELECT * FROM hidden_items")
    fun all(): Flow<List<HiddenItemEntity>>

    @Query("SELECT * FROM hidden_items")
    suspend fun allOnce(): List<HiddenItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun hide(e: HiddenItemEntity)

    @Query("DELETE FROM hidden_items WHERE uri = :uri")
    suspend fun unhide(uri: String)
}

@Dao
interface PersonDao {
    @Query("SELECT * FROM persons ORDER BY count DESC")
    fun all(): Flow<List<PersonEntity>>

    @Query("SELECT * FROM persons")
    suspend fun allOnce(): List<PersonEntity>

    @Query("SELECT * FROM persons WHERE id = :id")
    suspend fun byId(id: Long): PersonEntity?

    @Insert
    suspend fun insert(p: PersonEntity): Long

    @Update
    suspend fun update(p: PersonEntity)

    @Query("UPDATE persons SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    /** Live count during a scan, so groups never show "0 photos" while filling. */
    @Query("UPDATE persons SET count = (SELECT COUNT(DISTINCT mediaUri) FROM faces WHERE personId = :id) WHERE id = :id")
    suspend fun recount(id: Long)

    @Query("DELETE FROM persons WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM persons")
    suspend fun deleteAll()

    @Query("DELETE FROM persons WHERE id NOT IN (:keep)")
    suspend fun deleteExcept(keep: List<Long>)
}

@Dao
interface ContentDao {
    @Query("SELECT * FROM content_index")
    fun all(): Flow<List<ContentEntity>>

    @Query("SELECT * FROM content_index")
    suspend fun allOnce(): List<ContentEntity>

    @Query("SELECT COUNT(*) FROM content_index")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(e: ContentEntity)

    @Query("DELETE FROM content_index")
    suspend fun clear()
}

@Dao
interface FaceDao {
    @Query("SELECT * FROM faces WHERE mediaUri = :uri")
    suspend fun byMedia(uri: String): List<FaceEntity>

    @Query("SELECT * FROM faces WHERE personId = :personId")
    fun forPerson(personId: Long): Flow<List<FaceEntity>>

    @Query("SELECT * FROM faces WHERE personId = :personId")
    suspend fun forPersonOnce(personId: Long): List<FaceEntity>

    @Insert
    suspend fun insertAll(faces: List<FaceEntity>)

    @Query("SELECT * FROM faces")
    suspend fun allOnce(): List<FaceEntity>

    @Query("SELECT * FROM faces")
    fun allFlow(): Flow<List<FaceEntity>>

    @Query("UPDATE faces SET personId = :to WHERE id = :faceId")
    suspend fun reassign(faceId: Long, to: Long)

    @Query("DELETE FROM faces WHERE id = :faceId")
    suspend fun deleteFace(faceId: Long)

    @Query("UPDATE faces SET personId = :to WHERE personId = :from")
    suspend fun moveFaces(from: Long, to: Long)

    @Query("DELETE FROM faces WHERE personId = :personId")
    suspend fun deleteForPerson(personId: Long)

    @Query("DELETE FROM faces")
    suspend fun deleteAll()

    @Query("DELETE FROM faces WHERE personId NOT IN (:keep)")
    suspend fun deleteExcept(keep: List<Long>)

    @Query("UPDATE faces SET embedding = :embedding WHERE id = :id")
    suspend fun setEmbedding(id: Long, embedding: ByteArray)

    @Query("SELECT COUNT(*) FROM faces")
    suspend fun total(): Int
}

@Dao
interface ScannedDao {
    @Query("SELECT * FROM scanned_media")
    suspend fun allOnce(): List<ScannedEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun markAll(items: List<ScannedEntity>)

    @Query("DELETE FROM scanned_media")
    suspend fun clear()
}

@Database(
    entities = [FavoriteEntity::class, HiddenFolderEntity::class, HiddenItemEntity::class, PersonEntity::class, FaceEntity::class, ContentEntity::class, ScannedEntity::class],
    version = 7,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun favoriteDao(): FavoriteDao
    abstract fun hiddenDao(): HiddenDao
    abstract fun hiddenItemDao(): HiddenItemDao
    abstract fun personDao(): PersonDao
    abstract fun faceDao(): FaceDao
    abstract fun contentDao(): ContentDao
    abstract fun scannedDao(): ScannedDao
}

object AppDb {
    lateinit var db: AppDatabase
        private set

    private val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `content_index` (" +
                    "`mediaUri` TEXT NOT NULL, `text` TEXT NOT NULL, `labels` TEXT NOT NULL, " +
                    "PRIMARY KEY(`mediaUri`))"
            )
        }
    }

    private val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `hidden_items` (" +
                    "`uri` TEXT NOT NULL, PRIMARY KEY(`uri`))"
            )
        }
    }

    private val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `scanned_media` (" +
                    "`uri` TEXT NOT NULL, PRIMARY KEY(`uri`))"
            )
        }
    }

    private val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `faces` ADD COLUMN `embedding` BLOB")
        }
    }

    private val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `persons` ADD COLUMN `avatarPath` TEXT NOT NULL DEFAULT ''")
        }
    }

    private val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `persons` ADD COLUMN `avatarSourceUri` TEXT NOT NULL DEFAULT ''")
        }
    }

    fun init(context: Context) {
        if (!::db.isInitialized) {
            db = Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "luma.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                .fallbackToDestructiveMigration()
                .build()
        }
    }
}
