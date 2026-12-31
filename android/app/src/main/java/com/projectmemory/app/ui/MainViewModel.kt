package com.projectmemory.app.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.projectmemory.app.data.CodeBlockEntity
import com.projectmemory.app.data.ImportWarningEntity
import com.projectmemory.app.data.LinkEntity
import com.projectmemory.app.data.MemoryItemEntity
import com.projectmemory.app.data.MemoryRepository
import com.projectmemory.app.data.MessageEntity
import com.projectmemory.app.data.ProjectEntity
import com.projectmemory.core.model.Status
import com.projectmemory.core.model.Type
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class MemoryTab(val label: String) {
    OPEN("Açıq"),
    DECISIONS("Qərarlar"),
    DONE("Tamamlanan"),
    SUGGESTIONS("Təkliflər"),
    CODE("Kod"),
    LINKS("Linklər"),
    MESSAGES("Mesajlar"),
    WARNINGS("Xəbərdarlıq")
}

data class PromptUiState(
    val isLoading: Boolean = false,
    val promptText: String = "",
    val maskedCount: Int = 0,
    val errorMessage: String? = null,
    val generation: Long = 0L
)

private data class PromptInputs(
    val visible: Boolean,
    val projectId: String?,
    val items: List<MemoryItemEntity>,
    val codeBlocks: List<CodeBlockEntity>,
    val links: List<LinkEntity>,
    val messages: List<MessageEntity>,
    val lastCount: Int
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MainViewModel(private val repository: MemoryRepository) : ViewModel() {

    val projects: StateFlow<List<ProjectEntity>> = repository.observeProjects()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedProjectId = MutableStateFlow<String?>(null)
    val selectedProjectId: StateFlow<String?> = _selectedProjectId.asStateFlow()

    private val _showPrompt = MutableStateFlow(false)
    val showPrompt: StateFlow<Boolean> = _showPrompt.asStateFlow()

    private val _activeTab = MutableStateFlow(MemoryTab.OPEN)
    val activeTab: StateFlow<MemoryTab> = _activeTab.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _promptLastCount = MutableStateFlow(12)
    val promptLastCount: StateFlow<Int> = _promptLastCount.asStateFlow()

    private val _promptState = MutableStateFlow(PromptUiState())
    val promptState: StateFlow<PromptUiState> = _promptState.asStateFlow()

    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private var importJob: Job? = null
    private var promptJob: Job? = null
    private var promptGeneration: Long = 0L

    val activeItems: StateFlow<List<MemoryItemEntity>> = _selectedProjectId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repository.observeActiveItems(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val messages: StateFlow<List<MessageEntity>> = _selectedProjectId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repository.observeMessages(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val codeBlocks: StateFlow<List<CodeBlockEntity>> = _selectedProjectId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repository.observeCodeBlocks(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val links: StateFlow<List<LinkEntity>> = _selectedProjectId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repository.observeLinks(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val warnings: StateFlow<List<ImportWarningEntity>> = _selectedProjectId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repository.observeWarnings(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        val dataFlow = combine(activeItems, codeBlocks, links, messages, _promptLastCount) { i, c, l, m, count ->
            PromptInputs(
                visible = true,
                projectId = null,
                items = i,
                codeBlocks = c,
                links = l,
                messages = m,
                lastCount = count
            )
        }
        viewModelScope.launch {
            combine(_showPrompt, _selectedProjectId, dataFlow) { visible, projectId, data ->
                data.copy(visible = visible, projectId = projectId)
            }.collectLatest { inputs ->
                if (!inputs.visible || inputs.projectId == null) {
                    promptJob?.cancel()
                    promptGeneration++
                    _promptState.value = PromptUiState(generation = promptGeneration)
                } else {
                    refreshPrompt(inputs)
                }
            }
        }
    }

    private fun refreshPrompt(inputs: PromptInputs) {
        val targetProjectId = inputs.projectId ?: return
        promptJob?.cancel()
        val gen = ++promptGeneration
        _promptState.value = PromptUiState(isLoading = true, generation = gen)
        promptJob = viewModelScope.launch {
            try {
                val (text, masked) = repository.buildPromptAsync(
                    items = inputs.items,
                    codeBlocks = inputs.codeBlocks,
                    links = inputs.links,
                    messages = inputs.messages,
                    lastCount = inputs.lastCount
                )
                // Guard against stale async completion overwriting newer memory or project.
                if (gen == promptGeneration && _selectedProjectId.value == targetProjectId && _showPrompt.value) {
                    _promptState.value = PromptUiState(
                        isLoading = false,
                        promptText = text,
                        maskedCount = masked,
                        errorMessage = null,
                        generation = gen
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (gen == promptGeneration && _selectedProjectId.value == targetProjectId && _showPrompt.value) {
                    _promptState.value = PromptUiState(
                        isLoading = false,
                        promptText = "",
                        maskedCount = 0,
                        errorMessage = e.message ?: "Prompt hazırlanarkən xəta baş verdi.",
                        generation = gen
                    )
                }
            }
        }
    }

    fun retryPrompt() {
        val projectId = _selectedProjectId.value ?: return
        if (!_showPrompt.value) return
        refreshPrompt(
            PromptInputs(
                visible = true,
                projectId = projectId,
                items = activeItems.value,
                codeBlocks = codeBlocks.value,
                links = links.value,
                messages = messages.value,
                lastCount = _promptLastCount.value
            )
        )
    }

    fun selectProject(projectId: String?) {
        promptJob?.cancel()
        promptGeneration++
        _selectedProjectId.value = projectId
        _showPrompt.value = false
        _promptState.value = PromptUiState(generation = promptGeneration)
        _activeTab.value = MemoryTab.OPEN
        _searchQuery.value = ""
    }

    fun setActiveTab(tab: MemoryTab) {
        _activeTab.value = tab
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setShowPrompt(show: Boolean) {
        _showPrompt.value = show
    }

    fun setPromptLastCount(count: Int) {
        _promptLastCount.value = count.coerceIn(0, 30)
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun createProject(name: String, description: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val created = repository.createProject(clean, description)
            _selectedProjectId.value = created.id
            _statusMessage.value = "Layihə yaradıldı: ${created.name}"
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            repository.deleteProject(projectId)
            if (_selectedProjectId.value == projectId) {
                _selectedProjectId.value = null
            }
            _statusMessage.value = "Layihə silindi."
        }
    }

    fun importFiles(uris: List<Uri>, titleFilter: String = "", append: Boolean = false) {
        val projectId = _selectedProjectId.value ?: return
        if (uris.isEmpty()) return
        importJob?.cancel()
        importJob = viewModelScope.launch {
            _isImporting.value = true
            try {
                val outcome = repository.importUris(
                    projectId = projectId,
                    uris = uris,
                    titleFilter = titleFilter.trim().ifEmpty { null },
                    appendToExisting = append
                )
                val action = if (append) "Birləşdirmə" else "İdxal"
                val parts = buildList {
                    if (append) {
                        add("${outcome.addedMessages} yeni mesaj")
                        if (outcome.skippedDuplicates > 0) add("${outcome.skippedDuplicates} dublikat ötürüldü")
                        add("cəmi ${outcome.importedMessages}")
                    } else {
                        add("${outcome.importedMessages} mesaj")
                        if (outcome.skippedDuplicates > 0) add("${outcome.skippedDuplicates} dublikat ötürüldü")
                    }
                    add("${outcome.extractedItems} qeyd")
                    if (outcome.maskedSecrets > 0) add("${outcome.maskedSecrets} açar gizlədildi")
                    if (outcome.warnings.isNotEmpty()) add("${outcome.warnings.size} xəbərdarlıq")
                }
                _statusMessage.value = "$action tamamlandı: ${parts.joinToString(", ")}"
                if (outcome.addedMessages == 0 && outcome.importedMessages == 0 && outcome.warnings.isNotEmpty()) {
                    _activeTab.value = MemoryTab.WARNINGS
                }
            } catch (_: CancellationException) {
                _statusMessage.value = "İdxal ləğv edildi."
            } catch (e: Exception) {
                _statusMessage.value = "İdxal xətası: ${e.message ?: "naməlum xəta"}"
            } finally {
                _isImporting.value = false
            }
        }
    }

    fun cancelImport() {
        importJob?.cancel()
    }

    fun addManualItem(type: Type, text: String, status: Status?) {
        val projectId = _selectedProjectId.value ?: return
        viewModelScope.launch {
            repository.addManualItem(projectId, type, text, status)
            _statusMessage.value = "Qeyd əlavə edildi."
        }
    }

    fun editItem(item: MemoryItemEntity, newText: String, newType: Type, newStatus: Status?) {
        viewModelScope.launch {
            repository.editItem(item, newText, newType, newStatus)
            _statusMessage.value = "Düzəliş yadda saxlandı."
        }
    }

    fun toggleTaskDone(item: MemoryItemEntity) {
        viewModelScope.launch {
            val type = runCatching { Type.valueOf(item.type) }.getOrDefault(Type.TASK)
            val next = if (item.status == Status.COMPLETED.name) Status.PENDING else Status.COMPLETED
            repository.editItem(item, item.text, type, next)
        }
    }

    fun confirmSuggestion(item: MemoryItemEntity) {
        viewModelScope.launch {
            repository.confirmSuggestion(item)
            _statusMessage.value = "Təklif təsdiqləndi."
        }
    }

    fun deleteItem(item: MemoryItemEntity) {
        viewModelScope.launch {
            repository.softDeleteItem(item)
            _statusMessage.value = "Qeyd silindi."
        }
    }

    class Factory(private val repository: MemoryRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(repository) as T
        }
    }
}
