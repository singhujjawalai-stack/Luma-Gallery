package com.ujjaw.lumagallery.util

import android.content.Context
import android.util.Base64
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.data.MediaItem
import com.ujjaw.lumagallery.data.db.AppDatabase
import com.ujjaw.lumagallery.data.db.FaceEntity
import com.ujjaw.lumagallery.data.db.FavoriteEntity
import com.ujjaw.lumagallery.data.db.HiddenFolderEntity
import com.ujjaw.lumagallery.data.db.HiddenItemEntity
import com.ujjaw.lumagallery.data.db.LockedFolderEntity
import com.ujjaw.lumagallery.data.db.PersonEntity
import com.ujjaw.lumagallery.data.db.UserAlbumEntity
import com.ujjaw.lumagallery.data.db.UserAlbumItemEntity
import com.ujjaw.lumagallery.ui.components.isNamedPerson
import com.ujjaw.lumagallery.ui.components.personLabel
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.sqrt

/**
 * Shared People helpers used by the naming queue, the merge suggestions and the
 * backup file. Kept outside the screens so all three agree on what a "cover
 * face" is and how a group's identity vector is computed.
 */

/** Faces worth showing on a card: live photos first, then best quality, then size. */
fun repFacesByPerson(
    faces: List<FaceEntity>,
    liveUris: Set<String> = emptySet()
): Map<Long, List<FaceEntity>> =
    faces.groupBy { it.personId }.mapValues { (_, fs) ->
        fs.sortedWith(
            compareByDescending<FaceEntity> { MediaLib.norm(it.mediaUri) in liveUris }
                .thenByDescending { it.quality }
                .thenByDescending { (it.r - it.l) * (it.b - it.t) }
        )
            .distinctBy { MediaLib.norm(it.mediaUri) }
            .take(6)
    }

/** Mean of the group's L2-normalised identity vectors, re-normalised. */
fun centroidOf(faces: List<FaceEntity>): FloatArray? {
    val vectors = faces.mapNotNull { it.embedding?.toFloats() }
    if (vectors.isEmpty()) return null
    val dim = vectors.first().size
    if (vectors.any { it.size != dim }) return null
    val sum = FloatArray(dim)
    for (v in vectors) for (i in 0 until dim) sum[i] += v[i]
    var norm = 0f
    for (x in sum) norm += x * x
    norm = sqrt(norm)
    if (norm <= 0f) return null
    for (i in sum.indices) sum[i] /= norm
    return sum
}

/** Recompute a person's count, cover and best face after faces move around. */
suspend fun refreshPersonRow(db: AppDatabase, personId: Long) {
    val fs = db.faceDao().forPersonOnce(personId)
    val p = db.personDao().byId(personId) ?: return
    if (fs.isEmpty()) {
        db.personDao().delete(personId)
        return
    }
    val best = fs.maxWithOrNull(
        compareBy<FaceEntity> { it.quality }.thenBy { (it.r - it.l) * (it.b - it.t) }
    ) ?: fs.first()
    db.personDao().update(
        p.copy(
            count = fs.map { it.mediaUri }.distinct().size,
            coverUri = best.mediaUri,
            centroid = best.hash
        )
    )
}

/**
 * Local backup of everything the user taught the app: names and one identity
 * vector per named group, plus favorites, hidden folders, album locks and
 * custom albums. Restoring matches those vectors against freshly clustered
 * groups, so it survives a reinstall without ever uploading a face. Avatars
 * travel as JPEG bytes inside the same file. Everything else is stored as a
 * photo key (file name + size), so it still matches after the phone renumbers
 * its media.
 */
object PeopleBackup {
    private const val MAGIC = "luma-people"
    private const val MATCH_THRESHOLD = 0.45f

    data class RestoreResult(
        val matched: Int,
        val avatars: Int,
        val extras: Int = 0
    )

    /** File name + size: survives a new device and new MediaStore ids. */
    private fun photoKey(m: MediaItem): String = "${m.name}|${m.size}"

    suspend fun export(db: AppDatabase, context: Context, out: OutputStream): Int {
        runCatching { MediaLib.loadSync(context) }
        val persons = db.personDao().allOnce().filter { isNamedPerson(it.name) }
        val byPerson = db.faceDao().allOnce().groupBy { it.personId }
        val people = JSONArray()
        for (p in persons) {
            val centroid = centroidOf(byPerson[p.id].orEmpty()) ?: continue
            val obj = JSONObject()
            obj.put("name", personLabel(p.name))
            obj.put("count", p.count)
            obj.put("centroid", JSONArray(centroid.map { it.toDouble() }))
            val avatar = p.avatarPath.takeIf { it.isNotBlank() }?.let { File(it) }
            if (avatar != null && avatar.exists() && avatar.length() < 4_000_000) {
                obj.put("avatar", Base64.encodeToString(avatar.readBytes(), Base64.NO_WRAP))
            }
            people.put(obj)
        }
        val root = JSONObject()
        root.put("magic", MAGIC)
        root.put("version", 2)
        root.put("exportedAt", System.currentTimeMillis())
        root.put("people", people)

        // Favorites, hidden and locked folders, and albums, so a new phone keeps
        // the whole setup rather than only the names.
        val keyOf = HashMap<String, String>()
        MediaLib.items.forEach { m -> keyOf[MediaLib.norm(m.uri)] = photoKey(m) }
        fun key(uri: String): String? = keyOf[MediaLib.norm(uri)]

        root.put(
            "favorites",
            JSONArray(db.favoriteDao().allOnce().mapNotNull { key(it.uri) }.distinct())
        )
        root.put(
            "hiddenItems",
            JSONArray(db.hiddenItemDao().allOnce().mapNotNull { key(it.uri) }.distinct())
        )
        root.put("hiddenFolders", JSONArray(db.hiddenDao().allOnce().map { it.name }))
        root.put("lockedFolders", JSONArray(db.lockedFolderDao().allOnce().map { it.name }))
        val albumItems = db.userAlbumDao().allItemsOnce().groupBy { it.albumId }
        val albums = JSONArray()
        db.userAlbumDao().allOnce().forEach { album ->
            albums.put(
                JSONObject().apply {
                    put("name", album.name)
                    put("locked", album.locked)
                    put(
                        "photos",
                        JSONArray(
                            albumItems[album.id].orEmpty()
                                .mapNotNull { key(it.uri) }.distinct()
                        )
                    )
                }
            )
        }
        root.put("albums", albums)

        out.write(root.toString().toByteArray(Charsets.UTF_8))
        out.flush()
        return people.length()
    }

    /**
     * Matches restored vectors to groups that exist on this device. Groups that
     * already have a name are never renamed, so importing can only add names.
     */
    suspend fun import(db: AppDatabase, context: Context, input: InputStream): RestoreResult {
        val text = input.readBytes().toString(Charsets.UTF_8)
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return RestoreResult(0, 0)
        if (root.optString("magic") != MAGIC) return RestoreResult(0, 0)
        val incoming = root.optJSONArray("people") ?: return RestoreResult(0, 0)

        val persons = db.personDao().allOnce()
        val byPerson = db.faceDao().allOnce().groupBy { it.personId }
        val current = persons.mapNotNull { p ->
            val c = centroidOf(byPerson[p.id].orEmpty())
            if (c == null) null else p to c
        }.toMutableList()

        var matched = 0
        var avatars = 0
        for (i in 0 until incoming.length()) {
            val obj = incoming.optJSONObject(i) ?: continue
            val name = obj.optString("name").trim()
            if (name.isBlank()) continue
            val vec = obj.optJSONArray("centroid") ?: continue
            val target = FloatArray(vec.length()) { vec.optDouble(it, 0.0).toFloat() }
            if (target.isEmpty()) continue

            val best = current
                .filter { isNamedPerson(it.first.name).not() }
                .maxByOrNull { (_, c) -> similarity(c, target) }
                ?: continue
            if (similarity(best.second, target) < MATCH_THRESHOLD) continue

            val person = best.first
            db.personDao().update(person.copy(name = name))
            current.removeAll { it.first.id == person.id }
            matched++

            val b64 = obj.optString("avatar")
            if (b64.isNotBlank()) {
                val bytes = runCatching { Base64.decode(b64, Base64.NO_WRAP) }.getOrNull()
                if (bytes != null && bytes.isNotEmpty()) {
                    val path = saveRestoredAvatar(context, person.id, bytes)
                    if (path != null) {
                        val fresh = db.personDao().byId(person.id) ?: continue
                        db.personDao().update(fresh.copy(avatarPath = path, avatarSourceUri = ""))
                        avatars++
                    }
                }
            }
        }
        val extras = restoreExtras(db, context, root)
        return RestoreResult(matched, avatars, extras)
    }

    /** Favorites, hidden items, locked folders and albums from the same file. */
    private suspend fun restoreExtras(
        db: AppDatabase,
        context: Context,
        root: JSONObject
    ): Int {
        runCatching { MediaLib.loadSync(context) }
        val byKey = MediaLib.items.associateBy { photoKey(it) }
        fun uriOf(key: String): String? = byKey[key]?.uri
        var count = 0

        root.optJSONArray("favorites")?.let { arr ->
            for (i in 0 until arr.length()) {
                val uri = uriOf(arr.optString(i)) ?: continue
                db.favoriteDao().add(FavoriteEntity(MediaLib.norm(uri)))
                count++
            }
        }
        root.optJSONArray("hiddenItems")?.let { arr ->
            for (i in 0 until arr.length()) {
                val uri = uriOf(arr.optString(i)) ?: continue
                db.hiddenItemDao().hide(HiddenItemEntity(uri))
                count++
            }
        }
        // Folder ids differ per device, so folders are matched by name.
        fun bucketOf(name: String): Pair<Long, String>? =
            MediaLib.items.firstOrNull { it.bucketName.equals(name, ignoreCase = true) }
                ?.let { it.bucketId to it.bucketName }
        root.optJSONArray("hiddenFolders")?.let { arr ->
            for (i in 0 until arr.length()) {
                val found = bucketOf(arr.optString(i)) ?: continue
                db.hiddenDao().hide(HiddenFolderEntity(found.first, found.second))
                count++
            }
        }
        root.optJSONArray("lockedFolders")?.let { arr ->
            for (i in 0 until arr.length()) {
                val found = bucketOf(arr.optString(i)) ?: continue
                db.lockedFolderDao().lock(LockedFolderEntity(found.first, found.second))
                count++
            }
        }
        root.optJSONArray("albums")?.let { arr ->
            val existing = db.userAlbumDao().allOnce().associateBy { it.name.lowercase() }
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                if (name.isEmpty()) continue
                val albumId = existing[name.lowercase()]?.id
                    ?: db.userAlbumDao().insert(
                        UserAlbumEntity(name = name, locked = obj.optBoolean("locked"))
                    )
                val photos = obj.optJSONArray("photos") ?: continue
                val items = ArrayList<UserAlbumItemEntity>()
                for (p in 0 until photos.length()) {
                    val uri = uriOf(photos.optString(p)) ?: continue
                    items += UserAlbumItemEntity(albumId, uri)
                }
                if (items.isNotEmpty()) {
                    db.userAlbumDao().add(items)
                    count += items.size
                }
            }
        }
        return count
    }

    private fun saveRestoredAvatar(context: Context, personId: Long, bytes: ByteArray): String? = try {
        val dir = File(context.filesDir, "person_avatars").apply { mkdirs() }
        val file = File(dir, "restored_${personId}_${System.currentTimeMillis()}.jpg")
        file.writeBytes(bytes)
        file.absolutePath
    } catch (e: Exception) {
        null
    }
}

/** Person used by both the naming queue and merge suggestions. */
suspend fun loadPeopleSnapshot(db: AppDatabase): Pair<List<PersonEntity>, List<FaceEntity>> =
    db.personDao().allOnce() to db.faceDao().allOnce()
