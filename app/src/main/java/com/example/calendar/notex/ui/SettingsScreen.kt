@file:OptIn(ExperimentalLayoutApi::class)

package com.example.calendar.notex.ui

// FORK of NoteX app.notex (branch cursor/notex-task-ux-67b7, 2026-12-11).
// Embedded in Calendar for the tasks UX, vault, S3, and archive export.


import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.calendar.notex.NoteViewModel
import com.example.calendar.notex.sync.S3Check
import com.example.calendar.notex.sync.S3Config
import com.example.calendar.notex.sync.S3Mode
import com.example.calendar.notex.sync.S3Paths
import com.example.calendar.notex.sync.S3Prefs
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal const val S3_STATUS_TAG = "Статус S3"

private val OkGreen = Color(0xFF2E7D32)

@Composable
fun NotexArchiveSettings(model: NoteViewModel) {
    val archive by model.archiveExport.collectAsState()
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    SettingsCard {
        Text("Экспорт архива", fontWeight = FontWeight.SemiBold)
        Text(
            "Полный zip: Notes, Tasks, Trash и вложения. Без выбора содержимого.",
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        Button(
            onClick = { model.exportArchive(context) },
            enabled = !archive.busy,
        ) {
            Text(if (archive.busy) "Собираю…" else "Экспортировать всё")
        }
        archive.message?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        archive.error?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun NotexS3Settings(model: NoteViewModel) {
    val state by model.s3Status.collectAsState()
    var endpoint by remember { mutableStateOf(state.config.endpoint) }
    var region by remember { mutableStateOf(state.config.region.ifBlank { S3Prefs.DEFAULT_REGION }) }
    var bucket by remember { mutableStateOf(state.config.bucket) }
    var accessKey by remember { mutableStateOf(state.config.accessKey) }
    var secretKey by remember { mutableStateOf(state.config.secretKey) }
    var prefix by remember { mutableStateOf(state.config.prefix) }
    var pathStyle by remember { mutableStateOf(state.config.pathStyle) }
    var mode by remember { mutableStateOf(state.config.mode) }
    var syncDeletions by remember { mutableStateOf(state.config.syncDeletions) }
    fun current() = S3Config(
        endpoint = endpoint,
        region = region,
        bucket = bucket,
        accessKey = accessKey,
        secretKey = secretKey,
        pathStyle = pathStyle,
        prefix = prefix,
        mode = mode,
        syncDeletions = syncDeletions,
    )
    val verifiedNow = S3Check.isVerified(current(), state.verifiedFingerprint)
    val colors = MaterialTheme.colorScheme
    SettingsCard {
        Text("Синхронизация S3", fontWeight = FontWeight.SemiBold)
        val status = when {
            state.checking -> "Проверяю подключение…"
            verifiedNow -> "Подключение проверено ${stamp(state.verifiedAt)}"
            state.verifiedFingerprint.isNotBlank() -> "Настройки изменились — проверьте подключение снова"
            else -> "Не проверено. Синхронизация включится после проверки."
        }
        Text(
            status,
            color = if (verifiedNow) OkGreen else colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { contentDescription = S3_STATUS_TAG },
        )
        Text(
            "Бакет — архив заметок в бакете или в префиксе внутри него. Папка — как Remotely Save: правки и удаления только в выбранной папке бакета.",
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip("Бакет", mode == S3Mode.ARCHIVE) { mode = S3Mode.ARCHIVE }
            ChoiceChip("Папка в бакете", mode == S3Mode.VAULT_FOLDER) { mode = S3Mode.VAULT_FOLDER }
        }
        S3Field(endpoint, { endpoint = it }, "Адрес", S3Prefs.DEFAULT_ENDPOINT)
        S3Field(region, { region = it }, "Регион", S3Prefs.DEFAULT_REGION)
        S3Field(bucket, { bucket = it }, "Бакет", S3Prefs.DEFAULT_BUCKET)
        S3Field(accessKey, { accessKey = it }, "Access key")
        S3Field(secretKey, { secretKey = it }, "Secret key", secret = true)
        S3Field(
            prefix,
            { prefix = it },
            if (mode == S3Mode.VAULT_FOLDER) "Папка в бакете" else "Префикс (необязательно)",
            S3Prefs.DEFAULT_PREFIX,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Path-style (MinIO)", modifier = Modifier.weight(1f))
            Switch(checked = pathStyle, onCheckedChange = { pathStyle = it })
        }
        if (mode == S3Mode.VAULT_FOLDER) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Переносить удаления", modifier = Modifier.weight(1f))
                Switch(checked = syncDeletions, onCheckedChange = { syncDeletions = it })
            }
        }
        state.check?.takeIf { !state.checking }?.steps?.forEach { step ->
            val detail = step.detail.removePrefix("${step.label}:").trim()
            Text(
                (if (step.ok) "✓ " else "✗ ") + step.label + if (detail.isNotBlank() && !step.ok) " — $detail" else "",
                color = if (step.ok) OkGreen else colors.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { model.checkS3(current()) },
                enabled = !state.checking && !state.busy,
            ) { Text(if (state.checking) "Проверяю…" else "Проверить подключение") }
            OutlinedButton(
                onClick = {
                    model.saveS3(current())
                    model.syncS3()
                },
                enabled = verifiedNow && !state.busy && !state.checking,
            ) { Text(if (state.busy) "Синхронизирую…" else "Синхронизировать") }
        }
        if (state.config.accessKey.isNotBlank()) {
            TextButton(onClick = {
                model.clearS3Secrets()
                accessKey = ""
                secretKey = ""
            }) { Text("Забыть ключи") }
        }
        val message = state.message
        if (!message.isNullOrBlank()) {
            Text(message, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        if (state.lastSync > 0) {
            Text("Последняя синхронизация ${stamp(state.lastSync)}", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        val error = state.error
        if (!error.isNullOrBlank()) {
            Text(error, color = colors.error, style = MaterialTheme.typography.bodySmall)
        }
        if (mode == S3Mode.VAULT_FOLDER) {
            Text(
                if (S3Paths.isTasksFolderPrefix(prefix)) {
                    "Папка задач NoteX: markdown здесь — задачи; корзина — Trash/ внутри."
                } else {
                    "Задачи и корзина в этой папке: Tasks/ и Trash/"
                },
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun S3Field(
    value: String,
    onValue: (String) -> Unit,
    label: String,
    placeholder: String? = null,
    secret: Boolean = false,
) {
    OutlinedTextField(
        value,
        onValue,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            content()
        }
    }
}

private fun stamp(millis: Long): String =
    DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale("ru"))
        .format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))
