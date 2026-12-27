package com.lenshub.data.repository

import android.content.Context
import android.net.Uri
import com.lenshub.data.db.BridgedExpenseDao
import com.lenshub.data.db.BridgedExpenseEntity
import com.lenshub.domain.logic.ExpenseParser
import com.lenshub.domain.model.BridgedExpense
import com.lenshub.domain.model.ExpenseSendStatus
import com.lenshub.domain.repository.ExpenseBridgeRepository
import com.lenshub.domain.repository.ImportExpenseResult
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ExpenseBridgeRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: BridgedExpenseDao
) : ExpenseBridgeRepository {

    override fun observeExpenses(): Flow<List<BridgedExpense>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun importRawPayload(raw: String): Result<ImportExpenseResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val parsed = ExpenseParser.parsePayload(raw)
                if (parsed.isEmpty()) {
                    throw IllegalArgumentException("No valid expense entries found in the shared payload.")
                }
                var added = 0
                var dupes = 0
                for (item in parsed) {
                    val insertedRow = dao.insertIgnore(item.toEntity())
                    if (insertedRow == -1L) dupes++ else added++
                }
                ImportExpenseResult(addedCount = added, duplicateCount = dupes)
            }
        }

    override suspend fun updateCategory(expenseId: String, category: String) {
        dao.updateCategory(expenseId, category.trim().ifBlank { "General" })
    }

    override suspend fun markSent(expenseIds: List<String>) {
        if (expenseIds.isEmpty()) return
        dao.markSent(expenseIds, System.currentTimeMillis())
    }

    override suspend fun deleteExpense(expenseId: String) {
        dao.deleteById(expenseId)
    }

    override suspend fun clearSent() {
        dao.deleteSent()
    }

    override suspend fun exportCsv(expenses: List<BridgedExpense>, destinationUri: String): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(expenses.isNotEmpty()) { "No expenses selected to export." }
                val csv = ExpenseParser.exportToFormulaSafeCsv(expenses)
                val uri = Uri.parse(destinationUri)
                val out = runCatching { context.contentResolver.openOutputStream(uri, "wt") }.getOrNull()
                    ?: runCatching { context.contentResolver.openOutputStream(uri, "w") }.getOrNull()
                    ?: throw IllegalStateException("Cannot open destination CSV file.")
                out.use {
                    it.write(csv.toByteArray(StandardCharsets.UTF_8))
                    it.flush()
                }
                expenses.size
            }
        }

    private fun BridgedExpenseEntity.toDomain() = BridgedExpense(
        id = id,
        dedupHash = dedupHash,
        sourceApp = sourceApp,
        category = category,
        title = title,
        amountMinorUnits = amountMinorUnits,
        currency = currency,
        notes = notes,
        timestampIso = timestampIso,
        importedAtMs = importedAtMs,
        status = runCatching { ExpenseSendStatus.valueOf(status) }.getOrDefault(ExpenseSendStatus.PENDING),
        sentAtMs = sentAtMs
    )

    private fun BridgedExpense.toEntity() = BridgedExpenseEntity(
        id = id,
        dedupHash = dedupHash,
        sourceApp = sourceApp,
        category = category,
        title = title,
        amountMinorUnits = amountMinorUnits,
        currency = currency,
        notes = notes,
        timestampIso = timestampIso,
        importedAtMs = importedAtMs,
        status = status.name,
        sentAtMs = sentAtMs
    )
}
