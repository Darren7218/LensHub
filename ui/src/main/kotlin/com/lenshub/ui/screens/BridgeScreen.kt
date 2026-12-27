package com.lenshub.ui.screens

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lenshub.domain.model.BridgedExpense
import com.lenshub.domain.model.ExpenseSendStatus
import com.lenshub.ui.components.EmptyStateCard
import com.lenshub.ui.components.SectionHeader
import com.lenshub.ui.components.StatusPill
import com.lenshub.ui.state.LensHubUiState

private val bridgeCategories = listOf("Shopping", "Groceries", "Fuel", "Maintenance", "Food", "Bills", "General")

@Composable
fun BridgeScreen(
    state: LensHubUiState,
    onImportFile: () -> Unit,
    onPastePayload: (String) -> Unit,
    onSendToMoneyLens: (BridgedExpense) -> Unit,
    onSendAllPending: () -> Unit,
    onExportPendingCsv: () -> Unit,
    onUpdateCategory: (String, String) -> Unit,
    onDeleteExpense: (String) -> Unit,
    onClearSent: () -> Unit
) {
    var showPasteDialog by remember { mutableStateOf(false) }
    var categoryTarget by remember { mutableStateOf<BridgedExpense?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var sourceFilter by remember { mutableStateOf("ALL") }

    if (showPasteDialog) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPasteDialog = false },
            title = { Text("Paste Expense JSON / CSV / Text") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("MoneyLensExpenseExport JSON or receipt text") },
                    minLines = 5,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPasteDialog = false
                        onPastePayload(text)
                    },
                    enabled = text.isNotBlank()
                ) {
                    Text("Import")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPasteDialog = false }) { Text("Cancel") }
            }
        )
    }

    categoryTarget?.let { expense ->
        AlertDialog(
            onDismissRequest = { categoryTarget = null },
            title = { Text("Category for ${expense.title}") },
            text = {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    bridgeCategories.forEach { cat ->
                        FilterChip(
                            selected = expense.category.equals(cat, ignoreCase = true),
                            onClick = {
                                onUpdateCategory(expense.id, cat)
                                categoryTarget = null
                            },
                            label = { Text(cat) }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { categoryTarget = null }) { Text("Close") }
            }
        )
    }

    val filteredAll = state.expenses.filter { e ->
        val matchesSource = sourceFilter == "ALL" || e.sourceApp.contains(sourceFilter, ignoreCase = true)
        val q = searchQuery.trim()
        val matchesQuery = q.isEmpty() ||
            e.title.contains(q, ignoreCase = true) ||
            e.notes.contains(q, ignoreCase = true) ||
            e.category.contains(q, ignoreCase = true)
        matchesSource && matchesQuery
    }
    val pending = filteredAll.filter { it.status == ExpenseSendStatus.PENDING }
    val sent = filteredAll.filter { it.status == ExpenseSendStatus.SENT }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Cross-App Expense Bridge",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        "Share DealLens JSON/CSV exports (or future CarLens fuel/service exports) straight to LensHub. Duplicates are automatically skipped before handing off to MoneyLens.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onImportFile, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Import File", maxLines = 1)
                        }
                        OutlinedButton(onClick = { showPasteDialog = true }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Paste", maxLines = 1)
                        }
                    }
                    if (pending.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onSendAllPending,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Send All (${pending.size})", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onExportPendingCsv,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("CSV", maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("Search merchant, category, note") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("ALL" to "All", "CarLens" to "CarLens", "DealLens" to "DealLens", "CSV" to "CSV").forEach { (k, label) ->
                        FilterChip(selected = sourceFilter == k, onClick = { sourceFilter = k }, label = { Text(label) })
                    }
                }
            }
        }

        item {
            SectionHeader(title = "Pending Queue", trailing = "${pending.size} ready")
        }

        if (pending.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.AutoMirrored.Filled.ReceiptLong,
                    title = "Queue is Empty",
                    body = "Import a DealLens MoneyLensExpenseExport JSON/CSV or share a receipt directly into LensHub."
                )
            }
        } else {
            items(pending, key = { it.id }) { expense ->
                ExpenseQueueCard(
                    expense = expense,
                    onSend = { onSendToMoneyLens(expense) },
                    onEditCategory = { categoryTarget = expense },
                    onDelete = { onDeleteExpense(expense.id) }
                )
            }
        }

        if (sent.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionHeader(title = "Sent to MoneyLens (${sent.size})", modifier = Modifier.weight(1f))
                    TextButton(onClick = onClearSent) { Text("Clear Sent") }
                }
            }
            items(sent, key = { "sent_${it.id}" }) { expense ->
                ExpenseQueueCard(
                    expense = expense,
                    onSend = { onSendToMoneyLens(expense) },
                    onEditCategory = { categoryTarget = expense },
                    onDelete = { onDeleteExpense(expense.id) },
                    isSent = true
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun ExpenseQueueCard(
    expense: BridgedExpense,
    onSend: () -> Unit,
    onEditCategory: () -> Unit,
    onDelete: () -> Unit,
    isSent: Boolean = false
) {
    val currencyPrefix = if (expense.currency == "MYR") "RM" else expense.currency
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        expense.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${expense.timestampIso.take(10)} · ${expense.sourceApp}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "$currencyPrefix ${expense.decimalAmountString}",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (expense.notes.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    expense.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = false,
                    onClick = onEditCategory,
                    label = { Text(expense.category) }
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isSent) {
                        StatusPill(
                            text = "Sent",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Remove expense",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = onSend,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isSent) "Resend" else "Send")
                    }
                }
            }
        }
    }
}
