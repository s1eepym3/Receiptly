package id.receiptly.app

import id.receiptly.app.domain.ReceiptLogic
import id.receiptly.app.domain.ShoppingLogic
import id.receiptly.app.domain.ShoppingLogic.ParsedOptionalPrice
import id.receiptly.app.domain.ShoppingLogic.ShoppingEstimateItem
import org.junit.Assert.*
import org.junit.Test

class ShoppingLogicTest {

    @Test
    fun knownZeroPriceDistinctFromUnknownPrice() {
        assertEquals(ParsedOptionalPrice.Unknown, ShoppingLogic.parseOptionalPrice(""))
        assertEquals(ParsedOptionalPrice.Unknown, ShoppingLogic.parseOptionalPrice("   "))

        assertEquals(ParsedOptionalPrice.Known(0L), ShoppingLogic.parseOptionalPrice("0"))
        assertEquals(ParsedOptionalPrice.Known(0L), ShoppingLogic.parseOptionalPrice("Rp 0"))
        assertEquals(ParsedOptionalPrice.Known(0L), ShoppingLogic.parseOptionalPrice("0,00"))

        val unknownOnly = ShoppingLogic.summarize(
            listOf(ShoppingEstimateItem(1000L, null, false))
        )
        assertEquals(1, unknownOnly.totalItems)
        assertEquals(0, unknownOnly.knownEstimateCount)
        assertEquals(1, unknownOnly.unknownPriceCount)
        assertFalse(unknownOnly.hasKnownEstimates)
        assertNull(unknownOnly.knownSubtotal)

        val knownZeroOnly = ShoppingLogic.summarize(
            listOf(ShoppingEstimateItem(2000L, 0L, false))
        )
        assertEquals(1, knownZeroOnly.totalItems)
        assertEquals(1, knownZeroOnly.knownEstimateCount)
        assertEquals(0, knownZeroOnly.unknownPriceCount)
        assertTrue(knownZeroOnly.hasKnownEstimates)
        assertTrue(knownZeroOnly.isFullEstimate)
        assertEquals(0L, knownZeroOnly.knownSubtotal)
    }

    @Test
    fun decimalQuantityEstimateAndFormatting() {
        val q = ReceiptLogic.quantity("1.25")
        assertEquals(1250L, q)
        assertEquals("1.25", ShoppingLogic.formatQuantity(1250L))
        assertEquals("2", ShoppingLogic.formatQuantity(2000L))
        assertEquals("0.333", ShoppingLogic.formatQuantity(333L))

        assertEquals(15000L, ShoppingLogic.calculateLineEstimate(1250L, 12000L))
        assertEquals(3750L, ShoppingLogic.calculateLineEstimate(250L, 15000L))
    }

    @Test
    fun deterministicHalfUpRounding() {
        // 1.5 * 101 = 151.5 -> 152
        assertEquals(152L, ShoppingLogic.calculateLineEstimate(1500L, 101L))
        // 0.5 * 1 = 0.5 -> 1 (half-up)
        assertEquals(1L, ShoppingLogic.calculateLineEstimate(500L, 1L))
        // 0.499 * 1 = 0.499 -> 0
        assertEquals(0L, ShoppingLogic.calculateLineEstimate(499L, 1L))

        // History unit price: 10000 for 3000 milli (3 pcs) -> 3333.33 -> 3333
        assertEquals(3333L, ShoppingLogic.unitPriceFromHistory(10000L, 3000L))
        // History unit price: 10001 for 2000 milli (2 pcs) -> 5000.5 -> 5001
        assertEquals(5001L, ShoppingLogic.unitPriceFromHistory(10001L, 2000L))
    }

    @Test
    fun partialEstimateCoverageExcludesUnknowns() {
        val summary = ShoppingLogic.summarize(
            listOf(
                ShoppingEstimateItem(2000L, 15000L, false), // 30000
                ShoppingEstimateItem(1500L, 10000L, true),  // 15000
                ShoppingEstimateItem(1000L, null, false),   // unknown
                ShoppingEstimateItem(1000L, 0L, false)      // known zero
            )
        )
        assertEquals(4, summary.totalItems)
        assertEquals(1, summary.checkedCount)
        assertEquals(3, summary.knownEstimateCount)
        assertEquals(1, summary.unknownPriceCount)
        assertTrue(summary.hasKnownEstimates)
        assertTrue(summary.isPartialEstimate)
        assertFalse(summary.isFullEstimate)
        assertFalse(summary.overflowed)
        assertEquals(45000L, summary.knownSubtotal)
    }

    @Test
    fun invalidQuantityAndPriceRejected() {
        assertNull(ReceiptLogic.quantity("0"))
        assertNull(ReceiptLogic.quantity("-1"))
        assertNull(ReceiptLogic.quantity("1.2345"))
        assertNull(ReceiptLogic.quantity("abc"))
        assertNull(ReceiptLogic.quantity("1000001"))

        assertEquals(ParsedOptionalPrice.Invalid, ShoppingLogic.parseOptionalPrice("-500"))
        assertEquals(ParsedOptionalPrice.Invalid, ShoppingLogic.parseOptionalPrice("abc"))
        assertEquals(ParsedOptionalPrice.Invalid, ShoppingLogic.parseOptionalPrice("12.50"))
        assertEquals(
            ParsedOptionalPrice.Invalid,
            ShoppingLogic.parseOptionalPrice((ReceiptLogic.MAX_MONEY + 1L).toString())
        )
    }

    @Test
    fun lineAndAggregateOverflowGuarded() {
        // Single line overflow: 2.0 * MAX_MONEY > MAX_MONEY
        assertNull(ShoppingLogic.calculateLineEstimate(2000L, ReceiptLogic.MAX_MONEY))
        // Exact boundary passes: 1.0 * MAX_MONEY == MAX_MONEY
        assertEquals(ReceiptLogic.MAX_MONEY, ShoppingLogic.calculateLineEstimate(1000L, ReceiptLogic.MAX_MONEY))

        // Aggregate overflow across valid lines
        val aggregateOverflow = ShoppingLogic.summarize(
            listOf(
                ShoppingEstimateItem(1000L, 600_000_000_000L, false),
                ShoppingEstimateItem(1000L, 600_000_000_000L, false)
            )
        )
        assertTrue(aggregateOverflow.overflowed)
        assertNull(aggregateOverflow.knownSubtotal)
        assertEquals(2, aggregateOverflow.knownEstimateCount)

        // Line overflow inside summarize
        val lineOverflowSummary = ShoppingLogic.summarize(
            listOf(
                ShoppingEstimateItem(2000L, ReceiptLogic.MAX_MONEY, false)
            )
        )
        assertTrue(lineOverflowSummary.overflowed)
        assertNull(lineOverflowSummary.knownSubtotal)
    }

    @Test
    fun checklistIndependenceFromPlannedEstimates() {
        val unchecked = ShoppingLogic.summarize(
            listOf(
                ShoppingEstimateItem(2000L, 12500L, false),
                ShoppingEstimateItem(1000L, 5000L, false),
                ShoppingEstimateItem(1000L, null, false)
            )
        )
        val allChecked = ShoppingLogic.summarize(
            listOf(
                ShoppingEstimateItem(2000L, 12500L, true),
                ShoppingEstimateItem(1000L, 5000L, true),
                ShoppingEstimateItem(1000L, null, true)
            )
        )
        assertEquals(0, unchecked.checkedCount)
        assertEquals(3, allChecked.checkedCount)
        assertEquals(unchecked.knownSubtotal, allChecked.knownSubtotal)
        assertEquals(unchecked.knownEstimateCount, allChecked.knownEstimateCount)
        assertEquals(unchecked.unknownPriceCount, allChecked.unknownPriceCount)
    }

    @Test
    fun historicalSourceAttributionClearedOnManualChanges() {
        val histSource = ShoppingLogic.formatHistoricalSource("Minimarket Harapan", "2026-11-12")
        // Preserved when identity, unit, and unit price match
        assertEquals(
            histSource,
            ShoppingLogic.resolveEstimateSource(
                productName = "Beras Pandan",
                unit = "kg",
                parsedPrice = 15000L,
                historySource = histSource,
                historyName = "Beras Pandan",
                historyUnit = "kg",
                historyPrice = 15000L
            )
        )
        // Cleared to manual when price changes
        assertEquals(
            ShoppingLogic.SOURCE_MANUAL,
            ShoppingLogic.resolveEstimateSource(
                productName = "Beras Pandan",
                unit = "kg",
                parsedPrice = 16000L,
                historySource = histSource,
                historyName = "Beras Pandan",
                historyUnit = "kg",
                historyPrice = 15000L
            )
        )
        // Cleared to manual when product identity changes
        assertEquals(
            ShoppingLogic.SOURCE_MANUAL,
            ShoppingLogic.resolveEstimateSource(
                productName = "Beras Merah",
                unit = "kg",
                parsedPrice = 15000L,
                historySource = histSource,
                historyName = "Beras Pandan",
                historyUnit = "kg",
                historyPrice = 15000L
            )
        )
        // Cleared to manual when unit changes
        assertEquals(
            ShoppingLogic.SOURCE_MANUAL,
            ShoppingLogic.resolveEstimateSource(
                productName = "Beras Pandan",
                unit = "sak",
                parsedPrice = 15000L,
                historySource = histSource,
                historyName = "Beras Pandan",
                historyUnit = "kg",
                historyPrice = 15000L
            )
        )
        // Empty when price is unknown (null)
        assertEquals(
            "",
            ShoppingLogic.resolveEstimateSource(
                productName = "Beras Pandan",
                unit = "kg",
                parsedPrice = null,
                historySource = histSource,
                historyName = "Beras Pandan",
                historyUnit = "kg",
                historyPrice = 15000L
            )
        )
    }
}
