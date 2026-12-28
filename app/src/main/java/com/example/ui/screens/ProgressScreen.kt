package com.example.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.LearningAnalytics
import com.example.ui.components.ActivityBarChart
import com.example.ui.components.MasteryDonutChart
import com.example.ui.components.MetricTile
import com.example.ui.components.TrendLineChart
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.StatusMastered

@Composable
fun ProgressScreen(
    analytics: LearningAnalytics,
    onOpenVocabDetail: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val weekLabels = analytics.weeklyActivity.map { it.label }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column {
                Text("Progress & Insights", style = MaterialTheme.typography.displayMedium)
                Text(
                    "Computed strictly from your local review history.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricTile(
                    label = "Streak",
                    value = "${analytics.streakDays}d",
                    icon = Icons.Rounded.LocalFireDepartment,
                    accent = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Sessions",
                    value = "${analytics.totalSessions}",
                    icon = Icons.Rounded.Psychology,
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Accuracy",
                    value = "${analytics.overallAccuracyPercent}%",
                    icon = Icons.Rounded.CheckCircle,
                    accent = StatusMastered,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Weekly Activity
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Daily Review Activity (7 Days)", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(12.dp))
                    ActivityBarChart(points = analytics.weeklyActivity)
                }
            }
        }

        // Mastery Distribution
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Mastery Distribution", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(12.dp))
                    MasteryDonutChart(distribution = analytics.masteryDistribution)
                }
            }
        }

        // Vocabulary Growth
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Vocabulary Growth", style = MaterialTheme.typography.titleMedium)
                        Text("${analytics.totalWords} total", style = MaterialTheme.typography.labelSmall, fontFamily = MonoFontFamily)
                    }
                    Spacer(Modifier.height(10.dp))
                    TrendLineChart(
                        values = analytics.growthPoints,
                        labels = weekLabels,
                        lineColor = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Accuracy Retention Trend
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Daily Accuracy Trend (%)", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    TrendLineChart(
                        values = analytics.weeklyActivity.map { it.accuracyPercent },
                        labels = weekLabels,
                        lineColor = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
        }

        // Difficult Vocabulary
        if (analytics.difficultVocabulary.isNotEmpty()) {
            item { Text("Most Difficult Words", style = MaterialTheme.typography.titleLarge) }
            items(analytics.difficultVocabulary) { word ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .clickable { onOpenVocabDetail(word.id) }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(word.term, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${word.lapses} lapses · Difficulty %.1f/10".format(word.difficulty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text("Practice", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // Strongest Vocabulary
        if (analytics.strongestVocabulary.isNotEmpty()) {
            item { Text("Strongest Vocabulary", style = MaterialTheme.typography.titleLarge) }
            items(analytics.strongestVocabulary) { word ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .clickable { onOpenVocabDetail(word.id) }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(word.term, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Stability %.1f days · ${word.successfulRecalls} recalls".format(word.stability),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text("${word.masteryScore}%", color = StatusMastered, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
