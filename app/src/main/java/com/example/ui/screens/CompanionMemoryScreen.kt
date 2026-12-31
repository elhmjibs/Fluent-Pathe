package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.companion.CompanionMemoryLogic
import com.example.data.local.CompanionMemoryEntity
import com.example.data.local.CompanionProfileEntity

/**
 * Companion A: "What FluentPath remembers" — the learner can inspect, correct,
 * add, and delete every structured learning memory. Memories come only from
 * real settings/records or the learner's own words; nothing is invented.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CompanionMemoryScreen(
    profile: CompanionProfileEntity?,
    memories: List<CompanionMemoryEntity>,
    onAddMemory: (kind: String, content: String) -> Unit,
    onCorrectMemory: (CompanionMemoryEntity, String) -> Unit,
    onDeleteMemory: (Long) -> Unit,
    onDeleteAllMemories: () -> Unit,
    onUpdateProfile: (CompanionProfileEntity) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var newKind by remember { mutableStateOf(CompanionMemoryLogic.KIND_GOAL) }
    var newContent by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<CompanionMemoryEntity?>(null) }
    var editText by remember { mutableStateOf("") }
    var confirmDeleteAll by remember { mutableStateOf(false) }
    var goalsText by remember(profile?.goals) { mutableStateOf(profile?.goals ?: "") }
    var interestsText by remember(profile?.interests) { mutableStateOf(profile?.interests ?: "") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Text("What FluentPath remembers", style = MaterialTheme.typography.displayMedium)
        }
        Text(
            "Your learning companion remembers only what is written here — from your " +
                "settings, your real practice, or your own words. You can correct or " +
                "delete anything. It is all stored on this phone.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Profile
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Your learner profile", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Level: ${profile?.englishLevel ?: "Intermediate"}",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = goalsText,
                    onValueChange = { goalsText = it },
                    label = { Text("My learning goals") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = interestsText,
                    onValueChange = { interestsText = it },
                    label = { Text("Topics I enjoy") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        onUpdateProfile(
                            (profile ?: CompanionProfileEntity()).copy(
                                goals = goalsText.trim(),
                                interests = interestsText.trim()
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Save profile") }
            }
        }

        // Add a memory
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Teach your companion something", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        CompanionMemoryLogic.KIND_GOAL to "Goal",
                        CompanionMemoryLogic.KIND_INTEREST to "Interest",
                        CompanionMemoryLogic.KIND_NOTE to "Note"
                    ).forEach { (kind, label) ->
                        FilterChip(
                            selected = newKind == kind,
                            onClick = { newKind = kind },
                            label = { Text(label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = newContent,
                    onValueChange = { newContent = it },
                    label = { Text("e.g. I want to speak confidently at work") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        if (newContent.isNotBlank()) {
                            onAddMemory(newKind, newContent)
                            newContent = ""
                        }
                    },
                    enabled = newContent.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Remember this") }
            }
        }

        // Memory list
        Text(
            "Memories (${memories.size})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        if (memories.isEmpty()) {
            Text(
                "Nothing remembered yet. Add a goal above, and your companion will keep it here.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        memories.forEach { memory ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(memory.content, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "${memory.kind.lowercase().replaceFirstChar { it.uppercase() }} · " +
                                if (memory.userConfirmed) "confirmed by you"
                                else "from your ${memory.sourceRef.replace('_', ' ')}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { editing = memory; editText = memory.content }) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Correct memory")
                    }
                    IconButton(onClick = { onDeleteMemory(memory.id) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Delete memory")
                    }
                }
            }
        }

        if (memories.isNotEmpty()) {
            OutlinedButton(
                onClick = { confirmDeleteAll = true },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Delete all memories") }
        }
    }

    editing?.let { memory ->
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Correct this memory") },
            text = {
                OutlinedTextField(
                    value = editText,
                    onValueChange = { editText = it },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (editText.isNotBlank()) onCorrectMemory(memory, editText)
                        editing = null
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editing = null }) { Text("Cancel") }
            }
        )
    }

    if (confirmDeleteAll) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAll = false },
            title = { Text("Delete all memories?") },
            text = { Text("Your companion will forget everything listed here. Your words and review history are not deleted.") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteAllMemories()
                    confirmDeleteAll = false
                }) { Text("Delete all") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteAll = false }) { Text("Cancel") }
            }
        )
    }
}
