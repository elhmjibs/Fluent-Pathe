package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.CollectionEntity
import com.example.data.local.LearningMaterialEntity
import com.example.ui.components.EmptyStateCard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    materials: List<LearningMaterialEntity>,
    collections: List<CollectionEntity>,
    onOpenMaterial: (LearningMaterialEntity) -> Unit,
    onAddYouTube: (url: String, title: String, subtitles: String, collectionId: Long?) -> Unit,
    onAddText: (title: String, type: String, text: String, category: String, collectionId: Long?) -> Unit,
    onImportUri: (android.net.Uri, collectionId: Long?) -> Unit,
    onUpdateMaterial: (LearningMaterialEntity) -> Unit,
    onDeleteMaterial: (LearningMaterialEntity) -> Unit,
    onCreateCollection: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf("ALL") }
    var selectedCollectionId by remember { mutableStateOf<Long?>(null) }
    var showAddSheet by remember { mutableStateOf(false) }
    var editingMaterial by remember { mutableStateOf<LearningMaterialEntity?>(null) }
    var deletingMaterial by remember { mutableStateOf<LearningMaterialEntity?>(null) }
    var showNewCollectionDialog by remember { mutableStateOf(false) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportUri(uri, selectedCollectionId)
            showAddSheet = false
        }
    }

    val filtered = remember(materials, searchQuery, selectedType, selectedCollectionId) {
        materials.filter { item ->
            val matchesQuery = searchQuery.isBlank() ||
                item.title.contains(searchQuery, ignoreCase = true) ||
                item.category.contains(searchQuery, ignoreCase = true) ||
                item.extractedText.contains(searchQuery, ignoreCase = true)
            val matchesType = selectedType == "ALL" || item.contentType.equals(selectedType, ignoreCase = true)
            val matchesCollection = selectedCollectionId == null || item.collectionId == selectedCollectionId
            matchesQuery && matchesType && matchesCollection
        }
    }

    val types = listOf("ALL", "YOUTUBE", "VIDEO", "AUDIO", "STORY", "ARTICLE", "TEXT", "PDF", "TXT", "SRT", "VTT")

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddSheet = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("library_add_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add learning material")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Content Library", style = MaterialTheme.typography.displayMedium)
                        Text(
                            "${materials.size} personal learning materials",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(onClick = { showNewCollectionDialog = true }) {
                        Icon(Icons.Rounded.Folder, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Collection")
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search titles, topics, or text...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("library_search_input")
                )
            }

            // Collection filter row
            if (collections.isNotEmpty()) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = selectedCollectionId == null,
                                onClick = { selectedCollectionId = null },
                                label = { Text("All Collections") }
                            )
                        }
                        items(collections) { col ->
                            FilterChip(
                                selected = selectedCollectionId == col.id,
                                onClick = {
                                    selectedCollectionId = if (selectedCollectionId == col.id) null else col.id
                                },
                                label = { Text(col.name) }
                            )
                        }
                    }
                }
            }

            // Content type chips
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(types) { t ->
                        FilterChip(
                            selected = selectedType == t,
                            onClick = { selectedType = t },
                            label = { Text(if (t == "ALL") "All Types" else t) }
                        )
                    }
                }
            }

            if (filtered.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Rounded.AutoStories,
                        title = "No matching materials",
                        message = "Add a YouTube link, paste an article or story, or import PDF, TXT, SRT, VTT, audio, or video files.",
                        actionLabel = "Add Material",
                        onAction = { showAddSheet = true }
                    )
                }
            } else {
                items(filtered, key = { it.id }) { item ->
                    LibraryItemCard(
                        item = item,
                        onOpen = { onOpenMaterial(item) },
                        onEdit = { editingMaterial = item },
                        onDelete = { deletingMaterial = item }
                    )
                }
            }
        }
    }

    if (showAddSheet) {
        AddMaterialSheet(
            collections = collections,
            onDismiss = { showAddSheet = false },
            onAddYouTube = { url, title, subs, colId ->
                onAddYouTube(url, title, subs, colId)
                showAddSheet = false
            },
            onAddText = { title, type, text, cat, colId ->
                onAddText(title, type, text, cat, colId)
                showAddSheet = false
            },
            onPickFile = {
                filePicker.launch(
                    arrayOf(
                        "text/plain",
                        "application/pdf",
                        "application/x-subrip",
                        "text/vtt",
                        "audio/*",
                        "video/*",
                        "*/*"
                    )
                )
            }
        )
    }

    editingMaterial?.let { mat ->
        var title by remember(mat.id) { mutableStateOf(mat.title) }
        var category by remember(mat.id) { mutableStateOf(mat.category) }
        AlertDialog(
            onDismissRequest = { editingMaterial = null },
            title = { Text("Edit Material") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        label = { Text("Category") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateMaterial(mat.copy(title = title.trim().ifBlank { mat.title }, category = category.trim().ifBlank { mat.category }))
                    editingMaterial = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingMaterial = null }) { Text("Cancel") }
            }
        )
    }

    deletingMaterial?.let { mat ->
        AlertDialog(
            onDismissRequest = { deletingMaterial = null },
            title = { Text("Remove from Library?") },
            text = {
                Text("\"${mat.title}\" will be removed. All vocabulary words and review history saved from it will remain safely in your Vocabulary database.")
            },
            confirmButton = {
                Button(onClick = {
                    onDeleteMaterial(mat)
                    deletingMaterial = null
                }) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { deletingMaterial = null }) { Text("Cancel") }
            }
        )
    }

    if (showNewCollectionDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewCollectionDialog = false },
            title = { Text("New Collection") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Collection name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    onCreateCollection(name)
                    showNewCollectionDialog = false
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewCollectionDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun LibraryItemCard(
    item: LearningMaterialEntity,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val icon: ImageVector = when (item.contentType.uppercase()) {
        "YOUTUBE" -> Icons.Rounded.SmartDisplay
        "STORY" -> Icons.Rounded.AutoStories
        "ARTICLE" -> Icons.AutoMirrored.Rounded.Article
        "PDF" -> Icons.Rounded.PictureAsPdf
        "SRT", "VTT" -> Icons.Rounded.Subtitles
        "AUDIO" -> Icons.Rounded.AudioFile
        "VIDEO" -> Icons.Rounded.Videocam
        else -> Icons.Rounded.Description
    }
    val dateStr = remember(item.importDate) {
        SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(item.importDate))
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onOpen)
            .testTag("library_item_${item.id}"),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = item.contentType,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .padding(10.dp)
                            .size(22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${item.contentType} · ${item.category} · $dateStr",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (item.processingStatus == "NEEDS_CAPTIONS") {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Captions needed — tap to attach SRT/VTT or transcript",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
                Row {
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Edit material", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Delete material", modifier = Modifier.size(18.dp))
                    }
                }
            }
            if (item.progressPercent > 0) {
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LinearProgressIndicator(
                        progress = { item.progressPercent / 100f },
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                    )
                    Text(
                        "${item.progressPercent}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddMaterialSheet(
    collections: List<CollectionEntity>,
    onDismiss: () -> Unit,
    onAddYouTube: (String, String, String, Long?) -> Unit,
    onAddText: (String, String, String, String, Long?) -> Unit,
    onPickFile: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var tabIndex by remember { mutableIntStateOf(0) }
    var ytUrl by remember { mutableStateOf("") }
    var ytTitle by remember { mutableStateOf("") }
    var ytSubs by remember { mutableStateOf("") }
    var textTitle by remember { mutableStateOf("") }
    var textType by remember { mutableStateOf("STORY") }
    var textCategory by remember { mutableStateOf("Reading") }
    var textBody by remember { mutableStateOf("") }
    val selectedCollectionId = remember { mutableStateOf<Long?>(collections.firstOrNull()?.id) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Add Learning Material", style = MaterialTheme.typography.headlineLarge)

            PrimaryTabRow(selectedTabIndex = tabIndex) {
                Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("YouTube") })
                Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("Text / Story") })
                Tab(selected = tabIndex == 2, onClick = { tabIndex = 2 }, text = { Text("Import File") })
            }

            when (tabIndex) {
                0 -> {
                    val extractedId = remember(ytUrl) { com.example.core.SubtitleParser.extractYouTubeVideoId(ytUrl) }
                    val showUrlError = ytUrl.isNotBlank() && extractedId == null
                    OutlinedTextField(
                        value = ytUrl,
                        onValueChange = { ytUrl = it },
                        label = { Text("YouTube URL") },
                        placeholder = { Text("https://youtu.be/... or youtube.com/watch?v=...") },
                        isError = showUrlError,
                        supportingText = {
                            when {
                                showUrlError -> Text("Enter a valid YouTube link (watch?v=, youtu.be/, shorts/, embed/, or live/).")
                                extractedId != null -> Text("Valid video ID detected: $extractedId")
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_youtube_url_input")
                    )
                    OutlinedTextField(
                        value = ytTitle,
                        onValueChange = { ytTitle = it },
                        label = { Text("Title (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = ytSubs,
                        onValueChange = { ytSubs = it },
                        label = { Text("Paste SRT/VTT or transcript (optional)") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Tip: You can also share any video directly from the YouTube app to FluentPath.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = { onAddYouTube(ytUrl, ytTitle, ytSubs, selectedCollectionId.value) },
                        enabled = extractedId != null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_youtube_submit_button")
                    ) {
                        Text("Save YouTube Video")
                    }
                }
                1 -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("STORY", "ARTICLE", "TEXT").forEach { t ->
                            FilterChip(
                                selected = textType == t,
                                onClick = { textType = t },
                                label = { Text(t) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = textTitle,
                        onValueChange = { textTitle = it },
                        label = { Text("Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = textCategory,
                        onValueChange = { textCategory = it },
                        label = { Text("Category") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = textBody,
                        onValueChange = { textBody = it },
                        label = { Text("English text") },
                        minLines = 5,
                        maxLines = 10,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { onAddText(textTitle, textType, textBody, textCategory, selectedCollectionId.value) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save & Open Reader")
                    }
                }
                2 -> {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Supported local files", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Select PDF documents, TXT files, SRT or VTT subtitles, audio (MP3, M4A, AAC, WAV, FLAC, OGG, OPUS), or local video (MP4, MOV, MKV, WEBM) using Android's secure document picker. Local audio and video transcribe 100% offline with Whisper.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            Button(onClick = onPickFile, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Rounded.UploadFile, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Choose File")
                            }
                        }
                    }
                }
            }
        }
    }
}
