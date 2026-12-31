package com.example.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.ui.graphics.vector.ImageVector

object Routes {
    const val HOME = "home" // Today
    const val READ = "read"
    const val LIBRARY = "library"
    const val VOCABULARY = "vocabulary" // Words
    const val SPEAK = "speak"
    const val REVIEW = "review"
    const val PROGRESS = "progress"
    const val SETTINGS = "settings"
    const val COMPANION_MEMORY = "companion_memory"

    const val READER = "reader/{materialId}"
    const val VIDEO_PLAYER = "video_player/{materialId}"
    const val VOCAB_DETAIL = "vocab_detail/{vocabId}"

    fun reader(materialId: Long) = "reader/$materialId"
    fun videoPlayer(materialId: Long) = "video_player/$materialId"
    fun vocabDetail(vocabId: Long) = "vocab_detail/$vocabId"
}

data class TopLevelDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

// Vocabulary-first navigation: Today, Read, Words, Speak, Library.
// Review and Progress still exist as destinations (opened from Today/Words),
// they are just no longer separate tabs competing for attention.
val primaryBottomDestinations = listOf(
    TopLevelDestination(Routes.HOME, "Today", Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
    TopLevelDestination(Routes.READ, "Read", Icons.AutoMirrored.Rounded.Article, Icons.AutoMirrored.Outlined.Article, "nav_read"),
    TopLevelDestination(Routes.VOCABULARY, "Words", Icons.Rounded.Translate, Icons.Outlined.Translate, "nav_vocabulary"),
    TopLevelDestination(Routes.SPEAK, "Speak", Icons.Rounded.RecordVoiceOver, Icons.Outlined.RecordVoiceOver, "nav_speak"),
    TopLevelDestination(Routes.LIBRARY, "Library", Icons.Rounded.AutoStories, Icons.Outlined.AutoStories, "nav_library")
)

val allRailDestinations = primaryBottomDestinations + TopLevelDestination(
    Routes.SETTINGS, "Settings", Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings"
)
