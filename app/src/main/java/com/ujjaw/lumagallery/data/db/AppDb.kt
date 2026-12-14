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
    val embedding: ByteArray? = null,
    /**
     * 0..1 "how good a cover this face is": frontal pose, open eyes and a large
     * face score high. Used to pick the card/cover face, so groups stop showing
     * blurry or side-on crops.
     */
    @ColumnInfo(defaultValue = "0") val quality: Float = 0f
)

/** A user-created album. Folder albums are computed from MediaStore instead. */
@Entity(tableName = "user_albums")
data class UserAlbumEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    /** Locked albums ask for the screen lock before showing their photos. */
    @ColumnInfo(defaultValue = "0") val locked: Boolean = false
)

@Entity(
    tableName = "user_album_items",
    primaryKeys = ["albumId", "uri"],
    indices = [Index("albumId")]
)
data class UserAlbumItemEntity(
    val albumId: Long,
    val uri: String,
    val addedAt: Long = System.currentTimeMillis()
)

/** A device folder (bucket) the user locked. Folders live in MediaStore, so only
 *  the lock flag is stored here. */
@Entity(tableName = "locked_folders")
data class LockedFolderEntity(
    @PrimaryKey val bucketId: Long,
    val name: String = ""
)

/** A "these two groups are the same person" suggestion the user rejected. */
@Entity(tableName = "merge_dismissed", primaryKeys = ["a", "b"])
data class MergeDismissedEntity(
    val a: Long,
    val b: Long
)

/**
 * Perceptual hash of a photo, so duplicate/burst cleanup does not have to
 * decode every file again on each visit.
 */
@Entity(tableName = "media_hashes")
data class MediaHashEntity(
    @PrimaryKey val uri: String,
    val hash: Long,
    val size: Long = 0,
    val date: Long = 0
)

/**
 * Marks a photo as already run through face detection. Needed because photos
 * without any face produce no `faces` rows — without this marker they would be
 * re-scanned on every run and the batch would never advance.
 */
@Entity(tableName = "scanned_media")
data class ScannedEntity(
    @PrimaryKey val uri: String,
    /** DATE_MODIFIED of the file when it was scanned. 0 for rows from older versions. */
    @ColumnInfo(defaultValue = "0") val modifiedAt: Long = 0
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
interface LockedFolderDao {
    @Query("SELECT * FROM locked_folders")
    fun all(): Flow<List<LockedFolderEntity>>

    @Query("SELECT * FROM locked_folders")
    suspend fun allOnce(): List<LockedFolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun lock(e: LockedFolderEntity)

    @Query("DELETE FROM locked_folders WHERE bucketId = :bucketId")
    suspend fun unlock(bucketId: Long)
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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ContentEntity>)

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

    /** A few faces by id, without the cost of reading the whole table. */
    @Query("SELECT * FROM faces WHERE id IN (:ids)")
    suspend fun byIds(ids: List<Long>): List<FaceEntity>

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

    @Query("UPDATE faces SET quality = :quality WHERE id = :id")
    suspend fun setQuality(id: Long, quality: Float)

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

@Dao
interface UserAlbumDao {
    @Query("SELECT * FROM user_albums ORDER BY createdAt DESC")
    fun all(): Flow<List<UserAlbumEntity>>

    @Query("SELECT * FROM user_albums ORDER BY createdAt DESC")
    suspend fun allOnce(): List<UserAlbumEntity>

    @Query("SELECT * FROM user_albums WHERE id = :id")
    suspend fun byId(id: Long): UserAlbumEntity?

    @Insert
    suspend fun insert(album: UserAlbumEntity): Long

    @Query("UPDATE user_albums SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("UPDATE user_albums SET locked = :locked WHERE id = :id")
    suspend fun setLocked(id: Long, locked: Boolean)

    @Query("DELETE FROM user_albums WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM user_album_items WHERE albumId = :albumId ORDER BY addedAt DESC")
    fun items(albumId: Long): Flow<List<UserAlbumItemEntity>>

    @Query("SELECT * FROM user_album_items ORDER BY addedAt DESC")
    fun allItems(): Flow<List<UserAlbumItemEntity>>

    @Query("SELECT * FROM user_album_items WHERE albumId = :albumId ORDER BY addedAt DESC")
    suspend fun itemsOnce(albumId: Long): List<UserAlbumItemEntity>

    @Query("SELECT COUNT(*) FROM user_album_items WHERE albumId = :albumId")
    fun count(albumId: Long): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun add(items: List<UserAlbumItemEntity>)

    @Query("DELETE FROM user_album_items WHERE albumId = :albumId AND uri = :uri")
    suspend fun remove(albumId: Long, uri: String)

    @Query("DELETE FROM user_album_items WHERE albumId = :albumId")
    suspend fun clear(albumId: Long)

    @Query("SELECT * FROM user_album_items")
    suspend fun allItemsOnce(): List<UserAlbumItemEntity>
}

@Dao
interface MergeDismissedDao {
    @Query("SELECT * FROM merge_dismissed")
    suspend fun allOnce(): List<MergeDismissedEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun add(e: MergeDismissedEntity)

    @Query("DELETE FROM merge_dismissed")
    suspend fun clear()
}

@Dao
interface MediaHashDao {
    @Query("SELECT * FROM media_hashes")
    suspend fun allOnce(): List<MediaHashEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(e: MediaHashEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MediaHashEntity>)

    @Query("DELETE FROM media_hashes WHERE uri = :uri")
    suspend fun delete(uri: String)

    @Query("DELETE FROM media_hashes")
    suspend fun clear()
}

@Database(
    entities = [
        FavoriteEntity::class, HiddenFolderEntity::class, HiddenItemEntity::class,
        PersonEntity::class, FaceEntity::class, ContentEntity::class, ScannedEntity::class,
        UserAlbumEntity::class, UserAlbumItemEntity::class, MergeDismissedEntity::class,
        MediaHashEntity::class, LockedFolderEntity::class
    ],
    version = 11,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun favoriteDao(): FavoriteDao
    abstract fun hiddenDao(): HiddenDao
    abstract fun lockedFolderDao(): LockedFolderDao
    abstract fun hiddenItemDao(): HiddenItemDao
    abstract fun personDao(): PersonDao
    abstract fun faceDao(): FaceDao
    abstract fun contentDao(): ContentDao
    abstract fun scannedDao(): ScannedDao
    abstract fun userAlbumDao(): UserAlbumDao
    abstract fun mergeDismissedDao(): MergeDismissedDao
    abstract fun mediaHashDao(): MediaHashDao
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

    private val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `user_albums` ADD COLUMN `locked` INTEGER NOT NULL DEFAULT 0")
        }
    }

    private val MIGRATION_9_10 = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `locked_folders` (" +
                    "`bucketId` INTEGER NOT NULL, `name` TEXT NOT NULL, " +
                    "PRIMARY KEY(`bucketId`))"
            )
        }
    }

    private val MIGRATION_10_11 = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `scanned_media` ADD COLUMN `modifiedAt` INTEGER NOT NULL DEFAULT 0")
        }
    }

    private val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `faces` ADD COLUMN `quality` REAL NOT NULL DEFAULT 0")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `user_albums` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                    "`createdAt` INTEGER NOT NULL)"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `user_album_items` (" +
                    "`albumId` INTEGER NOT NULL, `uri` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`albumId`, `uri`))"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_album_items_albumId` ON `user_album_items` (`albumId`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `merge_dismissed` (" +
                    "`a` INTEGER NOT NULL, `b` INTEGER NOT NULL, PRIMARY KEY(`a`, `b`))"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `media_hashes` (" +
                    "`uri` TEXT NOT NULL, `hash` INTEGER NOT NULL, `size` INTEGER NOT NULL, " +
                    "`date` INTEGER NOT NULL, PRIMARY KEY(`uri`))"
            )
        }
    }

    fun init(context: Context) {
        if (!::db.isInitialized) {
            db = Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "luma.db")
                .addMigrations(
                    MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5,
                    MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10,
                    MIGRATION_10_11
                )
                .fallbackToDestructiveMigration()
                .build()
        }
    }
}
