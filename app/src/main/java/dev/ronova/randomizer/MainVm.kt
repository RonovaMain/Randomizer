package dev.ronova.randomizer

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.ronova.randomizer.data.*
import dev.ronova.randomizer.logic.Cascade
import dev.ronova.randomizer.logic.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class MainVm(app: Application) : AndroidViewModel(app) {
    private val a = app as RandomizerApp
    private val acc = a.accounts
    val feedback = a.feedback

    // ---------- профили-аккаунты ----------
    val accounts: List<Account> get() = acc.accounts
    val currentAccount: Account
        get() = acc.accounts.firstOrNull { it.id == acc.currentId } ?: acc.accounts.first()

    /** Хранилище активного профиля (своя БД, фото, настройки). Читает Compose-состояние, поэтому UI обновляется при смене профиля. */
    private val ws: Workspace get() = acc.workspace(acc.currentId)
    val repo: Repo get() = ws.repo
    val photos: PhotoStore get() = ws.photos

    fun avatarFile(name: String): File = acc.avatarFile(name)

    // ---------- потоки данных активного профиля ----------
    private val wsFlow: Flow<Workspace> = snapshotFlow { acc.currentId }.map { acc.workspace(it) }

    /** При смене профиля сначала сбрасывается в initial, чтобы на экране не мелькали данные прошлого профиля. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun <T> perProfile(initial: T, pick: (Repo) -> Flow<T>): StateFlow<T> =
        wsFlow
            .flatMapLatest { w -> pick(w.repo).onStart { emit(initial) } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, initial)

    val lists: StateFlow<List<ListEntity>> = perProfile(emptyList()) { it.lists }
    val elements: StateFlow<List<ElementEntity>> = perProfile(emptyList()) { it.elements }
    val stages: StateFlow<List<StageEntity>> = perProfile(emptyList()) { it.stages }
    val categories: StateFlow<List<CategoryEntity>> = perProfile(emptyList()) { it.categories }
    val rules: StateFlow<List<RuleEntity>> = perProfile(emptyList()) { it.rules }
    val history: StateFlow<List<HistoryEntity>> = perProfile(emptyList()) { it.history }

    // ---------- выбор на главном экране ----------
    var selectedCategoryId by mutableStateOf<String?>(null)
    var mode by mutableStateOf("CASCADE")
    var singleStageId by mutableStateOf<String?>(null)
    private var inited = false

    private fun loadSelection() {
        val p = ws.prefs
        // "profile" — ключ из версий, где категории ещё назывались профилями
        selectedCategoryId = p.getString("category", null) ?: p.getString("profile", null)
        mode = "CASCADE"
        singleStageId = null
        inited = false
    }

    fun selectCategory(c: CategoryEntity) {
        selectedCategoryId = c.id
        mode = c.defaultMode
        singleStageId = c.defaultSingleStageId
        inited = true
        ws.prefs.edit().putString("category", c.id).apply()
    }

    private fun ensureCategory(list: List<CategoryEntity>) {
        val cur = list.firstOrNull { it.id == selectedCategoryId }
        if (cur == null) {
            list.firstOrNull()?.let { selectCategory(it) }
        } else if (!inited) {
            mode = cur.defaultMode
            singleStageId = cur.defaultSingleStageId
            inited = true
        }
    }

    // ---------- сессия вращения ----------
    var session by mutableStateOf<Session?>(null)
        private set
    var savedToHistory by mutableStateOf(false)
        private set

    /** Возвращает текст ошибки или null, если сессия создана. */
    fun startSession(): String? {
        val c = categories.value.firstOrNull { it.id == selectedCategoryId }
            ?: return "Нет категории — создайте её в Редакторе"
        val all = stages.value
        val activeIds = c.activeStageIds.csv().toSet()
        val chosen = if (mode == "SINGLE") {
            listOfNotNull(
                all.firstOrNull { it.id == singleStageId }
                    ?: all.firstOrNull { it.id in activeIds }
                    ?: all.firstOrNull()
            )
        } else {
            all.filter { it.id in activeIds }
        }
        if (chosen.isEmpty()) return "В категории нет активных этапов"
        session = Session(
            categoryName = c.name,
            mode = mode,
            stages = chosen,
            tagFilter = c.tagFilter.csv().map { it.lowercase() }.toSet(),
            results = List(chosen.size) { null },
            locks = emptySet(),
            index = 0,
        )
        savedToHistory = false
        return null
    }

    fun poolFor(s: Session, i: Int): List<ElementEntity> =
        Cascade.pool(s.stages[i], if (i > 0) s.results[i - 1] else null, elements.value, rules.value, s.tagFilter)

    fun setResult(i: Int, e: ElementEntity?) {
        val s = session ?: return
        session = s.copy(results = s.results.toMutableList().also { it[i] = e })
        savedToHistory = false
    }

    fun advance() {
        val s = session ?: return
        session = s.copy(index = (s.index + 1).coerceAtMost(s.stages.lastIndex))
    }

    fun toggleLock(i: Int) {
        val s = session ?: return
        session = s.copy(locks = if (i in s.locks) s.locks - i else s.locks + i)
    }

    /** Перекручивает все этапы, кроме зафиксированных замочком. */
    fun rerollUnlocked() {
        val s = session ?: return
        val res = s.results.toMutableList()
        for (i in s.stages.indices) {
            if (i in s.locks && res[i] != null) continue
            val prev = if (i > 0) res[i - 1] else null
            res[i] = Cascade.pick(Cascade.pool(s.stages[i], prev, elements.value, rules.value, s.tagFilter))
        }
        session = s.copy(results = res)
        savedToHistory = false
    }

    fun saveHistory() {
        val s = session ?: return
        val r = repo
        val arr = JSONArray()
        s.stages.forEachIndexed { i, st ->
            val e = s.results[i]
            arr.put(JSONObject().put("stage", st.name).put("elementId", e?.id ?: "").put("name", e?.name ?: "—"))
        }
        viewModelScope.launch {
            r.saveHistory(HistoryEntity(newId(), s.categoryName, System.currentTimeMillis(), s.mode, arr.toString()))
            savedToHistory = true
        }
    }

    // ---------- редактор ----------
    fun saveList(l: ListEntity) = viewModelScope.launch { repo.saveList(l) }
    fun deleteList(id: String) = viewModelScope.launch { repo.deleteList(id) }
    fun saveStage(s: StageEntity) = viewModelScope.launch { repo.saveStage(s) }
    fun deleteStage(id: String) = viewModelScope.launch { repo.deleteStage(id) }
    fun reorderStages(list: List<StageEntity>) = viewModelScope.launch { repo.saveStagesOrder(list) }
    fun saveElement(e: ElementEntity) = viewModelScope.launch { repo.saveElement(e) }
    fun deleteElement(id: String) = viewModelScope.launch { repo.deleteElement(id) }
    fun setActive(ids: List<String>, active: Boolean) = viewModelScope.launch { repo.setActive(ids, active) }
    fun saveRule(r: RuleEntity) = viewModelScope.launch { repo.saveRule(r) }
    fun deleteRule(id: String) = viewModelScope.launch { repo.deleteRule(id) }
    fun saveCategory(c: CategoryEntity) = viewModelScope.launch { repo.saveCategory(c) }
    fun deleteCategory(id: String) = viewModelScope.launch { repo.deleteCategory(id) }

    // ---------- история ----------
    fun deleteHistory(id: String) = viewModelScope.launch { repo.deleteHistory(id) }
    fun setHistoryPhoto(id: String, uri: Uri?) = viewModelScope.launch { repo.setHistoryPhoto(id, uri) }

    // ---------- перенос (работает с активным профилем) ----------
    suspend fun export(full: Boolean): File {
        val w = ws
        return BackupManager(getApplication(), w.repo, w.photos, feedback).export(full)
    }

    suspend fun import(uri: Uri, replace: Boolean): String {
        val w = ws
        return withContext(Dispatchers.IO) { BackupManager(getApplication(), w.repo, w.photos, feedback).import(uri, replace) }
    }

    // ---------- управление профилями ----------
    fun switchAccount(id: String) {
        if (id == acc.currentId || acc.accounts.none { it.id == id }) return
        session = null
        savedToHistory = false
        acc.setCurrent(id)
        feedback.attach(ws.prefs)
        loadSelection()
    }

    fun createAccount(name: String, avatar: Uri?) = viewModelScope.launch {
        val created = acc.create(name, avatar)
        switchAccount(created.id)
    }

    fun updateAccount(id: String, name: String, avatar: Uri?, removeAvatar: Boolean) =
        viewModelScope.launch { acc.update(id, name, avatar, removeAvatar) }

    fun deleteAccount(id: String) = viewModelScope.launch {
        if (acc.accounts.size <= 1) return@launch
        if (id == acc.currentId) {
            val next = acc.accounts.first { it.id != id }
            switchAccount(next.id)
        }
        acc.delete(id)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun watchCategories() {
        viewModelScope.launch {
            wsFlow
                .flatMapLatest { w -> w.repo.categories.map { list -> w to list } }
                .collect { (w, list) ->
                    // список другого (уже покинутого) профиля игнорируем
                    if (w === ws) ensureCategory(list)
                }
        }
    }

    // Должен идти последним: корутина стартует сразу и обращается ко всем свойствам выше.
    init {
        loadSelection()
        watchCategories()
    }
}
