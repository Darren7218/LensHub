package com.lenshub.domain.logic

import com.lenshub.domain.model.BridgedExpense
import com.lenshub.domain.model.ExpenseSendStatus
import com.lenshub.domain.model.MoneyLensExpenseExportPayload
import com.lenshub.domain.model.MoneyLensExpenseTransactionPayload
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest
import java.time.Instant
import java.util.Locale
import java.util.UUID

@Serializable
private data class MoneyLensExpenseTransactionDto(
    val category: String = "Shopping",
    val title: String,
    val amount: Double,
    val currency: String = "MYR",
    val notes: String = "",
    val timestamp: String = ""
)

@Serializable
private data class MoneyLensExpenseExportDto(
    val version: Int = 1,
    val source: String = "External",
    val exportedAt: String = "",
    val transactions: List<MoneyLensExpenseTransactionDto> = emptyList()
)

/**
 * Parses DealLens MoneyLensExpenseExport JSON, DealLens/generic CSV exports, and plain text
 * shares, computes duplicate-detection hashes, and formats handoff payloads for MoneyLens.
 */
object ExpenseParser {

    private val json = Json { ignoreUnknownKeys = true }
    private val currencyAmountRegex = Regex(
        """(?i)(RM|MYR|USD|SGD|EUR|GBP|JPY)\s*([0-9]+(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)"""
    )
    private const val MONEYLENS_MAX_SHARE_CHARS = 3_900
    private val MAX_AMOUNT = BigDecimal("1000000000.00")

    private fun toMinorUnitsSafe(amount: Double): Long? {
        if (!amount.isFinite() || amount <= 0.0) return null
        val bd = runCatching { BigDecimal.valueOf(amount) }.getOrNull() ?: return null
        return toMinorUnitsSafe(bd)
    }

    private fun toMinorUnitsSafe(amount: BigDecimal): Long? {
        if (amount.signum() <= 0 || amount.compareTo(MAX_AMOUNT) > 0) return null
        return runCatching {
            amount.multiply(BigDecimal(100)).setScale(0, RoundingMode.HALF_UP).longValueExact()
        }.getOrNull()
    }

    fun parsePayload(raw: String, importedAtMs: Long = System.currentTimeMillis()): List<BridgedExpense> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()

        if (trimmed.startsWith("{")) {
            parseMoneyLensExportJson(trimmed, importedAtMs)?.let { return it }
        }

        if (looksLikeCsv(trimmed)) {
            val csvItems = parseCsv(trimmed, importedAtMs)
            if (csvItems.isNotEmpty()) return csvItems
        }

        return listOfNotNull(parseFreeformText(trimmed, importedAtMs))
    }

    fun parseMoneyLensExportJson(rawJson: String, importedAtMs: Long): List<BridgedExpense>? {
        val dto = runCatching { json.decodeFromString<MoneyLensExpenseExportDto>(rawJson) }.getOrNull()
            ?: return null
        if (dto.transactions.isEmpty()) return emptyList()

        return dto.transactions.mapNotNull { tx ->
            val currency = tx.currency.trim().uppercase(Locale.ROOT).ifBlank { "MYR" }
            val minorUnits = toMinorUnitsSafe(tx.amount) ?: return@mapNotNull null
            val timestamp = tx.timestamp.ifBlank { dto.exportedAt }.ifBlank { Instant.ofEpochMilli(importedAtMs).toString() }
            val source = dto.source.ifBlank { "DealLens" }
            val title = tx.title.trim().ifBlank { "$source Expense" }
            val category = tx.category.trim().ifBlank { "Shopping" }
            val notes = tx.notes.trim()
            val hash = computeDedupHash(source, timestamp, currency, minorUnits, title)
            BridgedExpense(
                id = UUID.randomUUID().toString(),
                dedupHash = hash,
                sourceApp = source,
                category = category,
                title = title,
                amountMinorUnits = minorUnits,
                currency = currency,
                notes = notes,
                timestampIso = timestamp,
                importedAtMs = importedAtMs,
                status = ExpenseSendStatus.PENDING
            )
        }
    }

    fun parseCsv(rawCsv: String, importedAtMs: Long): List<BridgedExpense> {
        val rows = rawCsv.lineSequence()
            .filter { it.isNotBlank() }
            .map { parseCsvLine(it) }
            .toList()
        if (rows.size < 2) return emptyList()

        val header = rows.first().map { it.trim().lowercase(Locale.ROOT) }
        val dateIdx = header.indexOfFirst { it == "date" || it == "timestamp" }
        val merchantIdx = header.indexOfFirst { it == "merchant" || it == "seller" || it == "title" }
        val descIdx = header.indexOfFirst { it == "description" || it == "items" }
        val amountIdx = header.indexOfFirst { it == "amount" || it == "total" }
        val currencyIdx = header.indexOfFirst { it == "currency" }
        val categoryIdx = header.indexOfFirst { it == "category" }
        val discountIdx = header.indexOfFirst { it.contains("discount") }
        val notesIdx = header.indexOfFirst { it == "notes" || it == "note" }

        if (amountIdx < 0) return emptyList()

        return rows.drop(1).mapNotNull { cols ->
            val rawAmount = cols.getOrNull(amountIdx)?.trim()?.replace(",", "") ?: return@mapNotNull null
            val decimal = runCatching { BigDecimal(rawAmount) }.getOrNull() ?: return@mapNotNull null
            val minorUnits = toMinorUnitsSafe(decimal) ?: return@mapNotNull null
            val currency = cols.getOrNull(currencyIdx)?.trim()?.uppercase(Locale.ROOT)?.ifBlank { "MYR" } ?: "MYR"
            val merchant = unescapeFormulaPrefix(cols.getOrNull(merchantIdx).orEmpty()).trim()
            val desc = unescapeFormulaPrefix(cols.getOrNull(descIdx).orEmpty()).trim()
            val dateStr = cols.getOrNull(dateIdx)?.trim().orEmpty()
                .ifBlank { Instant.ofEpochMilli(importedAtMs).toString().take(10) }
            val timestamp = if (dateStr.contains("T")) dateStr else "${dateStr}T12:00:00Z"
            val category = unescapeFormulaPrefix(cols.getOrNull(categoryIdx).orEmpty()).trim()
                .ifBlank { "Shopping" }
            val discount = cols.getOrNull(discountIdx)?.trim().orEmpty()
            val note = unescapeFormulaPrefix(cols.getOrNull(notesIdx).orEmpty()).trim()

            val title = buildString {
                if (merchant.isNotBlank()) append(merchant)
                if (merchant.isNotBlank() && desc.isNotBlank() && desc != "Purchase") append(": ")
                if (desc.isNotBlank() && (merchant.isBlank() || desc != "Purchase")) append(desc)
            }.ifBlank { "Imported CSV Expense" }

            val notesCombined = buildList {
                if (desc.isNotBlank() && merchant.isNotBlank()) add("Items: $desc")
                if (discount.isNotBlank() && discount != "0" && discount != "0.00") add("Discounts saved: $currency $discount")
                if (note.isNotBlank()) add(note)
            }.joinToString("\n")

            val source = if (discountIdx >= 0) "DealLens" else "CSV"
            BridgedExpense(
                id = UUID.randomUUID().toString(),
                dedupHash = computeDedupHash(source, timestamp, currency, minorUnits, title),
                sourceApp = source,
                category = category,
                title = title,
                amountMinorUnits = minorUnits,
                currency = currency,
                notes = notesCombined,
                timestampIso = timestamp,
                importedAtMs = importedAtMs,
                status = ExpenseSendStatus.PENDING
            )
        }
    }

    private fun parseFreeformText(text: String, importedAtMs: Long): BridgedExpense? {
        val match = currencyAmountRegex.find(text) ?: return null
        val rawCurr = match.groupValues[1].uppercase(Locale.ROOT)
        val currency = if (rawCurr == "RM") "MYR" else rawCurr
        val rawNum = match.groupValues[2].replace(",", "")
        val decimal = runCatching { BigDecimal(rawNum) }.getOrNull() ?: return null
        val minorUnits = toMinorUnitsSafe(decimal) ?: return null
        val firstLine = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(80) ?: "Shared Expense"
        val ts = Instant.ofEpochMilli(importedAtMs).toString()
        return BridgedExpense(
            id = UUID.randomUUID().toString(),
            dedupHash = computeDedupHash("Shared", ts.take(10), currency, minorUnits, firstLine),
            sourceApp = "Shared",
            category = "General",
            title = firstLine,
            amountMinorUnits = minorUnits,
            currency = currency,
            notes = text.take(1000),
            timestampIso = ts,
            importedAtMs = importedAtMs,
            status = ExpenseSendStatus.PENDING
        )
    }

    /**
     * Formats an expense as a clean receipt-like text snippet (<= 3,900 chars) compatible with
     * MoneyLens's existing ACTION_SEND text/plain PaymentParser/ReceiptParser handler.
     */
    fun formatForMoneyLensShare(expense: BridgedExpense): String {
        val currencyPrefix = if (expense.currency.equals("MYR", ignoreCase = true)) "RM" else expense.currency
        val dateOnly = expense.timestampIso.take(10)
        val body = buildString {
            appendLine(expense.title)
            appendLine("Total: $currencyPrefix ${expense.decimalAmountString}")
            appendLine("Date: $dateOnly")
            appendLine("Category: ${expense.category}")
            appendLine("Source: ${expense.sourceApp} via LensHub")
            if (expense.notes.isNotBlank()) {
                appendLine()
                appendLine(expense.notes)
            }
        }.trim()
        return if (body.length <= MONEYLENS_MAX_SHARE_CHARS) body else body.take(MONEYLENS_MAX_SHARE_CHARS)
    }

    /**
     * Builds a structured `MoneyLensExpenseExport` v1 JSON payload for Phase 2
     * `com.lenshub.action.IMPORT_EXPENSE` direct IPC handoff.
     */
    fun toMoneyLensExportJson(expenses: List<BridgedExpense>): String {
        val payload = MoneyLensExpenseExportPayload(
            version = 1,
            source = expenses.firstOrNull()?.sourceApp?.ifBlank { "LensHub" } ?: "LensHub",
            exportedAt = Instant.now().toString(),
            transactions = expenses.map { e ->
                val decimalAmt = BigDecimal.valueOf(e.amountMinorUnits, 2).toDouble()
                MoneyLensExpenseTransactionPayload(
                    category = e.category,
                    title = e.title,
                    amount = decimalAmt,
                    currency = e.currency,
                    notes = e.notes,
                    timestamp = e.timestampIso
                )
            }
        )
        return json.encodeToString(payload)
    }

    fun exportToFormulaSafeCsv(expenses: List<BridgedExpense>): String {
        val sb = StringBuilder()
        sb.appendLine("Date,Merchant,Category,Amount,Currency,Source,Notes")
        for (e in expenses) {
            val date = e.timestampIso.take(10)
            val merchant = escapeCsvCell(e.title)
            val category = escapeCsvCell(e.category)
            val amount = e.decimalAmountString
            val currency = e.currency
            val source = escapeCsvCell(e.sourceApp)
            val notes = escapeCsvCell(e.notes)
            sb.appendLine("$date,$merchant,$category,$amount,$currency,$source,$notes")
        }
        return sb.toString().trim()
    }

    fun computeDedupHash(
        source: String,
        timestampIso: String,
        currency: String,
        amountMinorUnits: Long,
        title: String
    ): String {
        val dateBucket = timestampIso.take(10)
        val normalized = listOf(
            source.trim().lowercase(Locale.ROOT),
            dateBucket,
            currency.trim().uppercase(Locale.ROOT),
            amountMinorUnits.toString(),
            title.trim().lowercase(Locale.ROOT).replace(Regex("""\s+"""), " ")
        ).joinToString("|")
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(normalized.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    private fun looksLikeCsv(text: String): Boolean {
        val lines = text.lines()
        if (lines.size < 2) return false
        val first = lines.first().lowercase(Locale.ROOT)
        return first.contains(',') && (first.contains("amount") || first.contains("total"))
    }

    internal fun parseCsvLine(line: String): List<String> {
        val fields = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> {
                    current.append('"')
                    i++
                }
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> {
                    fields.add(current.toString())
                    current.setLength(0)
                }
                else -> current.append(ch)
            }
            i++
        }
        fields.add(current.toString())
        return fields
    }

    private fun unescapeFormulaPrefix(raw: String): String {
        return if (raw.length >= 2 && raw[0] == '\'' && raw[1] in charArrayOf('=', '+', '-', '@')) {
            raw.substring(1)
        } else {
            raw
        }
    }

    internal fun escapeCsvCell(raw: String): String {
        val cleaned = raw.replace("\r", " ").replace("\n", " ").trim()
        val formulaSafe = if (cleaned.isNotEmpty() && cleaned[0] in charArrayOf('=', '+', '-', '@')) {
            "'$cleaned"
        } else {
            cleaned
        }
        return if (formulaSafe.contains(',') || formulaSafe.contains('"')) {
            "\"${formulaSafe.replace("\"", "\"\"")}\""
        } else {
            formulaSafe
        }
    }
}
