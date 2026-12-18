package com.plenara.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.plenara.app.PlenaraViewModel

private data class Preset(val label: String, val baseUrl: String, val model: String)

private val presets = listOf(
    Preset("DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
    Preset("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
    Preset("OpenRouter", "https://openrouter.ai/api/v1", "openai/gpt-4o-mini"),
    Preset("Moonshot", "https://api.moonshot.cn/v1", "moonshot-v1-8k"),
    Preset("Custom", "", ""),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(viewModel: PlenaraViewModel, modifier: Modifier = Modifier) {
    val settings by viewModel.settings.collectAsState()

    var baseUrl by remember(settings.baseUrl) { mutableStateOf(settings.baseUrl) }
    var model by remember(settings.model) { mutableStateOf(settings.model) }
    var apiKeyInput by remember { mutableStateOf("") }
    var savedNote by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Text("Your model", style = MaterialTheme.typography.headlineSmall)
        Text(
            "PLENARA is bring-your-own-key: connect any OpenAI-compatible " +
                "provider and use the strongest model you have. Your key is " +
                "encrypted with the Android Keystore, stored only on this " +
                "device, and sent only to the base URL below.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 6.dp),
        )

        Spacer(Modifier.height(16.dp))
        Text("Provider preset", style = MaterialTheme.typography.titleMedium)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 8.dp),
        ) {
            presets.forEach { preset ->
                FilterChip(
                    selected = baseUrl == preset.baseUrl && preset.baseUrl.isNotEmpty(),
                    onClick = {
                        if (preset.baseUrl.isNotEmpty()) {
                            baseUrl = preset.baseUrl
                            model = preset.model
                        }
                        savedNote = null
                    },
                    label = { Text(preset.label) },
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it; savedNote = null },
            label = { Text("Base URL") },
            placeholder = { Text("https://api.example.com/v1") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = model,
            onValueChange = { model = it; savedNote = null },
            label = { Text("Model") },
            placeholder = { Text("model-name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = apiKeyInput,
            onValueChange = { apiKeyInput = it; savedNote = null },
            label = {
                Text(
                    if (settings.apiKey.isNotEmpty()) {
                        "API key (saved — leave blank to keep)"
                    } else {
                        "API key"
                    },
                )
            },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                viewModel.saveSettings(baseUrl, model, apiKeyInput)
                apiKeyInput = ""
                savedNote = "Saved."
            },
            enabled = baseUrl.isNotBlank() && model.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Save") }

        if (settings.apiKey.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    viewModel.clearApiKey()
                    savedNote = "API key removed from this device."
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Remove saved API key") }
        }

        savedNote?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 12.dp),
            )
        }

        Spacer(Modifier.height(24.dp))
        Text("About", style = MaterialTheme.typography.titleMedium)
        Text(
            "PLENARA — Personalized Learning & Exploration Native Adaptive " +
                "Reasoning Agent. One learner. Full model. Real mastery.\n\n" +
                "Sessions and learner memory are stored locally on this device.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
