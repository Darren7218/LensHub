package com.lenshub.ui.screens.dialogs

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lenshub.domain.model.LensAppDescriptor
import com.lenshub.domain.model.ReleaseSourceType

@Composable
fun EditSourceDialog(
    app: LensAppDescriptor,
    onSave: (
        displayName: String,
        sourceType: ReleaseSourceType,
        sourceHost: String,
        owner: String,
        repo: String,
        fallbackGithubRepo: String,
        assetFilterRegex: String
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember(app.id) { mutableStateOf(app.displayName) }
    var sourceType by remember(app.id) { mutableStateOf(app.sourceType) }
    var host by remember(app.id) { mutableStateOf(app.sourceHost.ifBlank { "gitlab.com" }) }
    var owner by remember(app.id) { mutableStateOf(app.githubOwner) }
    var repo by remember(app.id) { mutableStateOf(app.githubRepo) }
    var fallback by remember(app.id) { mutableStateOf(app.fallbackGithubRepo) }
    var regex by remember(app.id) { mutableStateOf(app.assetFilterRegex) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Source · ${app.displayName}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Display name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Release source type", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ReleaseSourceType.entries.forEach { t ->
                        FilterChip(
                            selected = sourceType == t,
                            onClick = { sourceType = t },
                            label = { Text(t.label) }
                        )
                    }
                }
                when (sourceType) {
                    ReleaseSourceType.GITHUB_RELEASE -> {
                        OutlinedTextField(owner, { owner = it }, label = { Text("GitHub owner") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(repo, { repo = it }, label = { Text("GitHub repo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    ReleaseSourceType.GITLAB_RELEASE -> {
                        OutlinedTextField(host, { host = it }, label = { Text("GitLab host (e.g. gitlab.com)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(owner, { owner = it }, label = { Text("GitLab group/user") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(repo, { repo = it }, label = { Text("GitLab project") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(fallback, { fallback = it }, label = { Text("Fallback GitHub mirror (owner/repo)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    ReleaseSourceType.DIRECT_APK_URL -> {
                        OutlinedTextField(host, { host = it }, label = { Text("Direct HTTPS .apk URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    ReleaseSourceType.LOCAL_ONLY -> {
                        Text("Managed via local APK import only.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (sourceType != ReleaseSourceType.LOCAL_ONLY) {
                    OutlinedTextField(
                        value = regex,
                        onValueChange = { regex = it },
                        label = { Text("Asset filter regex (optional)") },
                        placeholder = { Text("^DroidDeck-[0-9.]+\\.apk$") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(name, sourceType, host, owner, repo, fallback, regex); onDismiss() }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
