package dev.ronova.randomizer.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Профиль-аккаунт: своё имя, необязательная аватарка и полностью свои данные и настройки. */
data class Account(val id: String, val name: String, val avatar: String? = null)

/** Всё, что принадлежит одному профилю: своя БД, свои фото, свои настройки. */
class Workspace(
    val id: String,
    val db: AppDb,
    val photos: PhotoStore,
    val repo: Repo,
    val prefs: SharedPreferences,
)

/**
 * Список профилей и переключение между ними.
 * Каждый профиль = отдельный файл БД + папка фото + файл настроек, поэтому данные не пересекаются.
 * Первый профиль («Основной») использует прежние файлы приложения (randomizer.db, photos, settings),
 * так что после обновления у пользователя ничего не пропадает.
 */
class AccountManager(private val ctx: Context) {
    private val meta = ctx.getSharedPreferences("accounts", Context.MODE_PRIVATE)
    private val avatarStore = PhotoStore(ctx, File(ctx.filesDir, "avatars"), 384)
    private val cache = HashMap<String, Workspace>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    var accounts: List<Account> by mutableStateOf(loadAccounts())
        private set

    var currentId: String by mutableStateOf(loadCurrent())
        private set

    // ---------- имена файлов ----------
    private fun dbName(id: String) = if (id == DEFAULT_ID) "randomizer.db" else "randomizer_$id.db"
    private fun photosDirName(id: String) = if (id == DEFAULT_ID) "photos" else "photos_$id"
    private fun prefsName(id: String) = if (id == DEFAULT_ID) "settings" else "settings_$id"

    fun avatarFile(name: String): File = avatarStore.file(name)

    /** Открывает (и кэширует) хранилище профиля. */
    @Synchronized
    fun workspace(id: String): Workspace = cache.getOrPut(id) {
        val db = AppDb.create(ctx, dbName(id))
        val photos = PhotoStore(ctx, File(ctx.filesDir, photosDirName(id)))
        val repo = Repo(db, photos)
        val prefs = ctx.getSharedPreferences(prefsName(id), Context.MODE_PRIVATE)
        scope.launch {
            repo.seedIfNeeded(prefs)
            repo.gcPhotos()
        }
        Workspace(id, db, photos, repo, prefs)
    }

    fun setCurrent(id: String) {
        if (accounts.none { it.id == id }) return
        currentId = id
        meta.edit().putString("current", id).apply()
    }

    suspend fun create(name: String, avatar: Uri?): Account {
        val file = if (avatar != null) avatarStore.importFromUri(avatar) else null
        val acc = Account(newId(), name.trim(), file)
        // новый профиль начинается с чистого листа: демо-данные только у первого
        ctx.getSharedPreferences(prefsName(acc.id), Context.MODE_PRIVATE).edit().putBoolean("seeded", true).apply()
        accounts = accounts + acc
        persist(accounts)
        return acc
    }

    suspend fun update(id: String, name: String, newAvatar: Uri?, removeAvatar: Boolean) {
        val old = accounts.firstOrNull { it.id == id } ?: return
        var avatar = old.avatar
        if (newAvatar != null) {
            val imported = avatarStore.importFromUri(newAvatar)
            if (imported != null) avatar = imported
        } else if (removeAvatar) {
            avatar = null
        }
        val oldAvatar = old.avatar
        if (oldAvatar != null && avatar != oldAvatar) avatarStore.file(oldAvatar).delete()
        accounts = accounts.map { if (it.id == id) it.copy(name = name.trim(), avatar = avatar) else it }
        persist(accounts)
    }

    /** Удаляет профиль вместе со всеми его данными. Текущий и последний профиль удалить нельзя. */
    suspend fun delete(id: String) {
        val acc = accounts.firstOrNull { it.id == id } ?: return
        if (accounts.size <= 1 || id == currentId) return
        accounts = accounts.filter { it.id != id }
        persist(accounts)
        val ws = synchronized(this) { cache.remove(id) }
        withContext(Dispatchers.IO) {
            delay(400) // дать UI отписаться от потоков этой БД
            try { ws?.db?.close() } catch (e: Exception) {}
            ctx.deleteDatabase(dbName(id))
            File(ctx.filesDir, photosDirName(id)).deleteRecursively()
            ctx.deleteSharedPreferences(prefsName(id))
            val av = acc.avatar
            if (av != null) avatarStore.file(av).delete()
        }
    }

    // ---------- хранение списка ----------
    private fun persist(list: List<Account>) {
        val arr = JSONArray()
        list.forEach { a ->
            arr.put(JSONObject().put("id", a.id).put("name", a.name).put("avatar", a.avatar))
        }
        meta.edit().putString("list", arr.toString()).apply()
    }

    private fun loadAccounts(): List<Account> {
        val raw = meta.getString("list", null)
        val parsed = if (raw == null) emptyList() else try {
            val a = JSONArray(raw)
            List(a.length()) {
                val o = a.getJSONObject(it)
                Account(o.getString("id"), o.getString("name"), o.optString("avatar", "").ifEmpty { null })
            }
        } catch (e: Exception) {
            emptyList()
        }
        if (parsed.isNotEmpty()) return parsed
        val first = listOf(Account(DEFAULT_ID, "Основной"))
        persist(first)
        return first
    }

    private fun loadCurrent(): String {
        val saved = meta.getString("current", null)
        return if (saved != null && accounts.any { it.id == saved }) saved else accounts.first().id
    }

    companion object {
        const val DEFAULT_ID = "default"
    }
}
