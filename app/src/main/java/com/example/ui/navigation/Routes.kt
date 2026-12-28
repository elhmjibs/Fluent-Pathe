package com.example.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.ui.graphics.vector.ImageVector

object Routes {
    const val HOME = "home"
    const val LIBRARY = "library"
    const val VOCABULARY = "vocabulary"
    const val REVIEW = "review"
    const val PROGRESS = "progress"
    const val SETTINGS = "settings"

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

val primaryBottomDestinations = listOf(
    TopLevelDestination(Routes.HOME, "Home", Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
    TopLevelDestination(Routes.LIBRARY, "Library", Icons.Rounded.AutoStories, Icons.Outlined.AutoStories, "nav_library"),
    TopLevelDestination(Routes.VOCABULARY, "Vocabulary", Icons.Rounded.Translate, Icons.Outlined.Translate, "nav_vocabulary"),
    TopLevelDestination(Routes.REVIEW, "Review", Icons.Rounded.Psychology, Icons.Outlined.Psychology, "nav_review"),
    TopLevelDestination(Routes.PROGRESS, "Progress", Icons.Rounded.BarChart, Icons.Outlined.BarChart, "nav_progress")
)

val allRailDestinations = primaryBottomDestinations + TopLevelDestination(
    Routes.SETTINGS, "Settings", Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings"
)
