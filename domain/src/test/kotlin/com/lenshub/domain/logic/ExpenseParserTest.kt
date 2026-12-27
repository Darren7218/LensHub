package com.lenshub.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpenseParserTest {

    @Test
    fun parsesDealLensMoneyLensExpenseExportJson() {
        val json = """
            {
              "version": 1,
              "source": "DealLens",
              "exportedAt": "2026-12-20T10:00:00Z",
              "transactions": [
                {
                  "category": "Shopping",
                  "title": "Shopee: Coffee Beans +1 more",
                  "amount": 48.90,
                  "currency": "MYR",
                  "notes": "Discounts saved: MYR 12.00",
                  "timestamp": "2026-12-20T09:30:00Z"
                }
              ]
            }
        """.trimIndent()

        val parsed = ExpenseParser.parsePayload(json)
        assertEquals(1, parsed.size)
        val item = parsed.first()
        assertEquals("DealLens", item.sourceApp)
        assertEquals(4890L, item.amountMinorUnits)
        assertEquals("MYR", item.currency)
        assertEquals("48.90", item.decimalAmountString)

        val shareText = ExpenseParser.formatForMoneyLensShare(item)
        assertTrue(shareText.contains("RM 48.90"))
        assertTrue(shareText.contains("Shopee: Coffee Beans"))
        assertTrue(shareText.length <= 3_900)
    }

    @Test
    fun parsesDealLensCsvAndNeutralizesFormulasOnExport() {
        val csv = """
            Date,Merchant,Description,Amount,Currency,DiscountsSaved,FutureCashback,Notes
            2026-12-19,'=BadMerchant,"Item A, Item B",25.50,MYR,5.00,0.00,Promo
        """.trimIndent()

        val parsed = ExpenseParser.parsePayload(csv)
        assertEquals(1, parsed.size)
        assertEquals(2550L, parsed.first().amountMinorUnits)
        assertTrue(parsed.first().title.startsWith("=BadMerchant"))

        val exported = ExpenseParser.exportToFormulaSafeCsv(parsed)
        assertTrue(exported.contains("'=BadMerchant"))
    }

    @Test
    fun parsesFreeformRmTextAndProducesDeterministicDedupHash() {
        val text = "Shell Petrol\nTotal RM 65.00\nRON95"
        val first = ExpenseParser.parsePayload(text, importedAtMs = 1766000000000L)
        val second = ExpenseParser.parsePayload(text, importedAtMs = 1766000005000L)
        assertEquals(1, first.size)
        assertEquals(6500L, first.first().amountMinorUnits)
        assertEquals("MYR", first.first().currency)
        assertEquals(first.first().dedupHash, second.first().dedupHash)
    }

    @Test
    fun roundTripsStructuredMoneyLensExportJson() {
        val seed = ExpenseParser.parsePayload("Petronas Fuel\nTotal RM 82.40", importedAtMs = 1766000000000L)
        val json = ExpenseParser.toMoneyLensExportJson(seed)
        val reparsed = ExpenseParser.parsePayload(json, importedAtMs = 1766000000000L)
        assertEquals(1, reparsed.size)
        assertEquals(8240L, reparsed.first().amountMinorUnits)
        assertEquals("MYR", reparsed.first().currency)
        assertTrue(json.contains("\"transactions\""))
    }

    @Test
    fun safelySkipsOverflowNegativeAndZeroAmounts() {
        val json = """
            {
              "version": 1,
              "source": "DealLens",
              "transactions": [
                { "title": "Zero", "amount": 0.0, "currency": "MYR" },
                { "title": "Negative", "amount": -12.50, "currency": "MYR" },
                { "title": "Huge", "amount": 1e30, "currency": "MYR" },
                { "title": "Valid", "amount": 15.25, "currency": "MYR" }
              ]
            }
        """.trimIndent()
        val parsed = ExpenseParser.parsePayload(json)
        assertEquals(1, parsed.size)
        assertEquals("Valid", parsed.first().title)
        assertEquals(1525L, parsed.first().amountMinorUnits)

        val csv = """
            Date,Merchant,Amount,Currency
            2026-12-20,Overflow,999999999999999999999.99,MYR
            2026-12-20,Neg,-5.00,MYR
            2026-12-20,Good,9.99,MYR
        """.trimIndent()
        val parsedCsv = ExpenseParser.parsePayload(csv)
        assertEquals(1, parsedCsv.size)
        assertEquals("Good", parsedCsv.first().title)
    }
}
