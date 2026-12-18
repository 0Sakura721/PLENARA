package com.plenara.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.plenara.app.PlenaraViewModel
import com.plenara.app.data.ConceptEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ReviewScreen(viewModel: PlenaraViewModel, modifier: Modifier = Modifier) {
    val concepts by viewModel.concepts.collectAsState()
    val now = remember(concepts) { System.currentTimeMillis() }
    val due = concepts.filter { it.nextReviewAt in 1..now }
    val upcoming = concepts.filter { it !in due }

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column {
                Text("Review", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Concepts PLENARA is tracking for you, from evidence in your sessions. " +
                        "Mark what you still remember; the schedule adapts.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        if (concepts.isEmpty()) {
            item {
                Text(
                    "Nothing tracked yet. Start a session and learn something — " +
                        "concepts will appear here as PLENARA gathers evidence.",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        if (due.isNotEmpty()) {
            item { Text("Due now", style = MaterialTheme.typography.titleMedium) }
            items(due, key = { "due-" + it.name }) { concept ->
                ConceptCard(
                    concept = concept,
                    showReviewActions = true,
                    onRemembered = { viewModel.reviewConcept(concept, remembered = true) },
                    onForgot = { viewModel.reviewConcept(concept, remembered = false) },
                    onDelete = { viewModel.deleteConcept(concept) },
                )
            }
        }
        if (upcoming.isNotEmpty()) {
            item { Text("All tracked concepts", style = MaterialTheme.typography.titleMedium) }
            items(upcoming, key = { "all-" + it.name }) { concept ->
                ConceptCard(
                    concept = concept,
                    showReviewActions = false,
                    onRemembered = {},
                    onForgot = {},
                    onDelete = { viewModel.deleteConcept(concept) },
                )
            }
        }
    }
}

@Composable
private fun ConceptCard(
    concept: ConceptEntity,
    showReviewActions: Boolean,
    onRemembered: () -> Unit,
    onForgot: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    concept.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text("${(concept.mastery * 100).toInt()}%", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { concept.mastery.toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
            concept.misconception?.takeIf { it.isNotBlank() }?.let { misconception ->
                Text(
                    "Watch out: $misconception",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (concept.nextReviewAt > 0) {
                val formatted = remember(concept.nextReviewAt) {
                    SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
                        .format(Date(concept.nextReviewAt))
                }
                Text(
                    "Next review: $formatted",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Row(modifier = Modifier.padding(top = 8.dp)) {
                if (showReviewActions) {
                    OutlinedButton(onClick = onForgot) { Text("Forgot") }
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    OutlinedButton(onClick = onRemembered) { Text("Remembered") }
                    Spacer(Modifier.weight(1f))
                } else {
                    Spacer(Modifier.weight(1f))
                }
                TextButton(onClick = onDelete) { Text("Remove") }
            }
        }
    }
}
