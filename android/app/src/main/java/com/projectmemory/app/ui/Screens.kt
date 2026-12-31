package com.projectmemory.app.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.projectmemory.app.data.CodeBlockEntity
import com.projectmemory.app.data.ImportWarningEntity
import com.projectmemory.app.data.LinkEntity
import com.projectmemory.app.data.MemoryItemEntity
import com.projectmemory.app.data.MessageEntity
import com.projectmemory.app.data.ProjectEntity
import com.projectmemory.core.model.Status
import com.projectmemory.core.model.Type

@Composable
fun ProjectMemoryApp(viewModel: MainViewModel) {
    val projects by viewModel.projects.collectAsState()
    val selectedId by viewModel.selectedProjectId.collectAsState()
    val showPrompt by viewModel.showPrompt.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusMessage) {
        val msg = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    val currentProject = projects.find { it.id == selectedId }

    when {
        currentProject == null -> ProjectsHomeScreen(
            projects = projects,
            snackbarHostState = snackbarHostState,
            onCreateProject = viewModel::createProject,
            onOpenProject = { viewModel.selectProject(it.id) },
            onDeleteProject = { viewModel.deleteProject(it.id) }
        )
        showPrompt -> PromptScreen(
            project = currentProject,
            viewModel = viewModel,
            snackbarHostState = snackbarHostState,
            onBack = { viewModel.setShowPrompt(false) }
        )
        else -> ProjectDetailScreen(
            project = currentProject,
            viewModel = viewModel,
            snackbarHostState = snackbarHostState,
            onBack = { viewModel.selectProject(null) },
            onOpenPrompt = { viewModel.setShowPrompt(true) }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProjectsHomeScreen(
    projects: List<ProjectEntity>,
    snackbarHostState: SnackbarHostState,
    onCreateProject: (String, String) -> Unit,
    onOpenProject: (ProjectEntity) -> Unit,
    onDeleteProject: (ProjectEntity) -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var projectToDelete by remember { mutableStateOf<ProjectEntity?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Project Memory") }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreateDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = "Yeni layihə")
            }
        }
    ) { padding ->
        if (projects.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "İnternetsiz lokal yaddaş",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Söhbət ixracını (JSON, TXT, MD, HTML, ZIP, PDF) idxal etmək üçün yeni layihə yaradın.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { showCreateDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Layihə yarat")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(projects, key = { it.id }) { project ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenProject(project) },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    project.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (project.description.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        project.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            IconButton(onClick = { projectToDelete = project }) {
                                Icon(Icons.Default.Delete, contentDescription = "Layihəni sil")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var name by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Yeni layihə") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Layihə adı") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = desc,
                        onValueChange = { desc = it },
                        label = { Text("Qısa təsvir (istəyə bağlı)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = name.trim().isNotEmpty(),
                    onClick = {
                        onCreateProject(name, desc)
                        showCreateDialog = false
                    }
                ) {
                    Text("Yarat")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("Ləğv et") }
            }
        )
    }

    projectToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { projectToDelete = null },
            title = { Text("Layihə silinsin?") },
            text = { Text("\"${target.name}\" layihəsi və bütün lokal məlumatları silinəcək.") },
            confirmButton = {
                Button(onClick = {
                    onDeleteProject(target)
                    projectToDelete = null
                }) { Text("Sil") }
            },
            dismissButton = {
                TextButton(onClick = { projectToDelete = null }) { Text("Ləğv et") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProjectDetailScreen(
    project: ProjectEntity,
    viewModel: MainViewModel,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onOpenPrompt: () -> Unit
) {
    val activeTab by viewModel.activeTab.collectAsState()
    val items by viewModel.activeItems.collectAsState()
    val codeBlocks by viewModel.codeBlocks.collectAsState()
    val links by viewModel.links.collectAsState()
    val messages by viewModel.messages.collectAsState()
    val warnings by viewModel.warnings.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val isImporting by viewModel.isImporting.collectAsState()

    var editingItem by remember { mutableStateOf<MemoryItemEntity?>(null) }
    var showAddItemDialog by remember { mutableStateOf(false) }
    var sourceMessageToShow by remember { mutableStateOf<MessageEntity?>(null) }

    var pendingAppend by rememberSaveable { mutableStateOf(false) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importFiles(uris, append = pendingAppend)
        }
    }

    val filteredItems = remember(items, activeTab, searchQuery) {
        val q = searchQuery.trim().lowercase()
        items.filter { item ->
            val matchesQuery = q.isEmpty() || item.text.lowercase().contains(q)
            val matchesTab = when (activeTab) {
                MemoryTab.OPEN -> !item.isSuggestion &&
                    item.type in setOf(Type.TASK.name, Type.ERROR.name, Type.RISK.name, Type.GOAL.name) &&
                    item.status != Status.COMPLETED.name &&
                    item.status != Status.CANCELLED.name
                MemoryTab.DECISIONS -> !item.isSuggestion && item.type == Type.DECISION.name
                MemoryTab.DONE -> !item.isSuggestion &&
                    (item.status == Status.COMPLETED.name || item.status == Status.CANCELLED.name)
                MemoryTab.SUGGESTIONS -> item.isSuggestion
                else -> false
            }
            matchesQuery && matchesTab
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(project.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        pendingAppend = false
                        filePicker.launch(arrayOf("*/*"))
                    }) {
                        Icon(Icons.Default.FileOpen, contentDescription = "İdxal et")
                    }
                    if (messages.isNotEmpty()) {
                        TextButton(onClick = {
                            pendingAppend = true
                            filePicker.launch(arrayOf("*/*"))
                        }) {
                            Icon(Icons.Default.MergeType, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Birləşdir")
                        }
                    }
                    IconButton(onClick = onOpenPrompt) {
                        Icon(Icons.Default.Description, contentDescription = "Prompt")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddItemDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = "Qeyd əlavə et")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (isImporting) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LinearProgressIndicator(modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = viewModel::cancelImport) { Text("Ləğv et") }
                }
            }

            if (warnings.isNotEmpty() && activeTab != MemoryTab.WARNINGS) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.setActiveTab(MemoryTab.WARNINGS) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${warnings.size} idxal xəbərdarlığı var — baxmaq üçün toxunun",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            ScrollableTabRow(selectedTabIndex = MemoryTab.entries.indexOf(activeTab)) {
                MemoryTab.entries.forEach { tab ->
                    val label = if (tab == MemoryTab.WARNINGS && warnings.isNotEmpty()) {
                        "${tab.label} (${warnings.size})"
                    } else {
                        tab.label
                    }
                    Tab(
                        selected = activeTab == tab,
                        onClick = { viewModel.setActiveTab(tab) },
                        text = { Text(label) }
                    )
                }
            }

            if (activeTab in setOf(MemoryTab.OPEN, MemoryTab.DECISIONS, MemoryTab.DONE, MemoryTab.SUGGESTIONS)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = viewModel::setSearchQuery,
                    placeholder = { Text("Yaddaşda axtar...") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (activeTab) {
                    MemoryTab.OPEN, MemoryTab.DECISIONS, MemoryTab.DONE, MemoryTab.SUGGESTIONS -> {
                        if (filteredItems.isEmpty()) {
                            item {
                                Text(
                                    "Bu bölmədə qeyd yoxdur.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            items(filteredItems, key = { it.rowId }) { item ->
                                MemoryItemCard(
                                    item = item,
                                    onToggleDone = { viewModel.toggleTaskDone(item) },
                                    onConfirm = { viewModel.confirmSuggestion(item) },
                                    onEdit = { editingItem = item },
                                    onDelete = { viewModel.deleteItem(item) },
                                    onOpenSource = {
                                        sourceMessageToShow = messages.find { it.messageIndex == item.updatedMessage }
                                            ?: messages.find { it.messageIndex == item.sourceMessage }
                                    }
                                )
                            }
                        }
                    }
                    MemoryTab.CODE -> {
                        if (codeBlocks.isEmpty()) {
                            item { Text("Kod bloku tapılmadı.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        } else {
                            items(codeBlocks, key = { it.rowId }) { block -> CodeBlockCard(block) }
                        }
                    }
                    MemoryTab.LINKS -> {
                        if (links.isEmpty()) {
                            item { Text("Link tapılmadı.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        } else {
                            items(links, key = { it.rowId }) { link -> LinkCard(link) }
                        }
                    }
                    MemoryTab.MESSAGES -> {
                        if (messages.isEmpty()) {
                            item { Text("Mesaj yoxdur.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        } else {
                            items(messages, key = { it.rowId }) { msg -> MessageCard(msg) }
                        }
                    }
                    MemoryTab.WARNINGS -> {
                        if (warnings.isEmpty()) {
                            item { Text("Xəbərdarlıq yoxdur.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        } else {
                            items(warnings, key = { it.rowId }) { w -> WarningCard(w) }
                        }
                    }
                }
            }
        }
    }

    editingItem?.let { target ->
        ItemEditorDialog(
            title = "Qeydi düzəlt",
            initialText = target.text,
            initialType = runCatching { Type.valueOf(target.type) }.getOrDefault(Type.TASK),
            initialStatus = target.status?.let { runCatching { Status.valueOf(it) }.getOrNull() },
            onDismiss = { editingItem = null },
            onSave = { text, type, status ->
                viewModel.editItem(target, text, type, status)
                editingItem = null
            }
        )
    }

    if (showAddItemDialog) {
        ItemEditorDialog(
            title = "Yeni qeyd əlavə et",
            initialText = "",
            initialType = Type.TASK,
            initialStatus = Status.PENDING,
            onDismiss = { showAddItemDialog = false },
            onSave = { text, type, status ->
                viewModel.addManualItem(type, text, status)
                showAddItemDialog = false
            }
        )
    }

    sourceMessageToShow?.let { msg ->
        AlertDialog(
            onDismissRequest = { sourceMessageToShow = null },
            title = { Text("Mənbə mesaj #${msg.messageIndex} (${msg.role})") },
            text = {
                SelectionContainer {
                    Text(
                        msg.text,
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { sourceMessageToShow = null }) { Text("Bağla") }
            }
        )
    }
}

@Composable
private fun MemoryItemCard(
    item: MemoryItemEntity,
    onToggleDone: () -> Unit,
    onConfirm: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onOpenSource: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    item.type,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                item.status?.let { st ->
                    Text(st, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(item.confidence, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (item.claimed) {
                    Text("AI iddiası", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
                if (item.isUserEdited) {
                    Text("Düzəldilib", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(item.text, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (item.updatedMessage > 0) {
                    AssistChip(
                        onClick = onOpenSource,
                        label = { Text("Mesaj #${item.updatedMessage}") }
                    )
                }
                if (item.isSuggestion || item.claimed) {
                    AssistChip(
                        onClick = onConfirm,
                        label = { Text(if (item.claimed) "Tamamlandığını təsdiqlə" else "Təsdiqlə") },
                        leadingIcon = { Icon(Icons.Default.Check, contentDescription = null) }
                    )
                } else if (item.type == Type.TASK.name || item.type == Type.ERROR.name) {
                    AssistChip(
                        onClick = onToggleDone,
                        label = { Text(if (item.status == Status.COMPLETED.name) "Yenidən aç" else "Tamamla") }
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onEdit) {
                    Icon(Icons.Default.Edit, contentDescription = "Düzəlt")
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Sil")
                }
            }
        }
    }
}

@Composable
private fun CodeBlockCard(block: CodeBlockEntity) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                "${block.language.ifBlank { "kod" }} · mesaj #${block.sourceMessage}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(4.dp))
            SelectionContainer {
                Text(
                    block.raw,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@Composable
private fun LinkCard(link: LinkEntity) {
    Card(modifier = Modifier.fillMaxWidth()) {
        SelectionContainer {
            Text(
                link.url,
                modifier = Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun MessageCard(msg: MessageEntity) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                "#${msg.messageIndex} · ${msg.role}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(4.dp))
            SelectionContainer {
                Text(msg.text, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun WarningCard(warning: ImportWarningEntity) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                warning.code + (warning.fileName?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(warning.message, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItemEditorDialog(
    title: String,
    initialText: String,
    initialType: Type,
    initialStatus: Status?,
    onDismiss: () -> Unit,
    onSave: (String, Type, Status?) -> Unit
) {
    var text by remember { mutableStateOf(initialText) }
    var selectedType by remember { mutableStateOf(initialType) }
    var selectedStatus by remember { mutableStateOf(initialStatus ?: Status.PENDING) }
    val supportsStatus = selectedType != Type.GOAL && selectedType != Type.DECISION

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Mətn") },
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Növ", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Type.entries.forEach { type ->
                        FilterChip(
                            selected = selectedType == type,
                            onClick = { selectedType = type },
                            label = { Text(type.name) }
                        )
                    }
                }
                if (supportsStatus) {
                    Text("Status", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Status.entries.forEach { st ->
                            FilterChip(
                                selected = selectedStatus == st,
                                onClick = { selectedStatus = st },
                                label = { Text(st.name) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = text.trim().isNotEmpty(),
                onClick = { onSave(text, selectedType, if (supportsStatus) selectedStatus else null) }
            ) {
                Text("Yadda saxla")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Ləğv et") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PromptScreen(
    project: ProjectEntity,
    viewModel: MainViewModel,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit
) {
    val lastCount by viewModel.promptLastCount.collectAsState()
    val promptState by viewModel.promptState.collectAsState()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val canAct = !promptState.isLoading && promptState.errorMessage == null && promptState.promptText.isNotEmpty()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Davam promptu · ${project.name}") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Son mesaj sayı: $lastCount", style = MaterialTheme.typography.labelLarge)
            Slider(
                value = lastCount.toFloat(),
                onValueChange = { viewModel.setPromptLastCount(it.toInt()) },
                valueRange = 0f..25f
            )
            if (!promptState.isLoading && promptState.maskedCount > 0) {
                Text(
                    "${promptState.maskedCount} açara bənzər sətir avtomatik [gizlədildi].",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = canAct,
                    onClick = { clipboard.setText(AnnotatedString(promptState.promptText)) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Kopyala")
                }
                OutlinedButton(
                    enabled = canAct,
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, promptState.promptText)
                        }
                        context.startActivity(Intent.createChooser(send, "Promptu paylaş"))
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Paylaş")
                }
            }
            Card(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    promptState.isLoading -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator()
                                Text(
                                    "Prompt hazırlanır...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    promptState.errorMessage != null -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                                Text(
                                    promptState.errorMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Button(onClick = viewModel::retryPrompt) {
                                    Text("Yenidən cəhd et")
                                }
                            }
                        }
                    }
                    else -> {
                        SelectionContainer {
                            Text(
                                promptState.promptText,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(12.dp),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }
    }
}
