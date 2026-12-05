package id.receiptly.app.domain

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

object ShoppingLogic {
    const val MAX_LIST_NAME_LENGTH = 100
    const val MAX_ITEM_NAME_LENGTH = 150
    const val MAX_UNIT_LENGTH = 30
    const val MAX_QUANTITY_MILLI = 1_000_000_000L
    const val SOURCE_MANUAL = "Estimasi manual"

    sealed class ParsedOptionalPrice {
        object Unknown : ParsedOptionalPrice()
        data class Known(val amount: Long) : ParsedOptionalPrice()
        object Invalid : ParsedOptionalPrice()
    }

    data class ShoppingEstimateItem(
        val quantityMilli: Long,
        val unitPrice: Long?,
        val checked: Boolean
    )

    data class ShoppingSummary(
        val totalItems: Int,
        val checkedCount: Int,
        val knownEstimateCount: Int,
        val unknownPriceCount: Int,
        val knownSubtotal: Long?,
        val overflowed: Boolean
    ) {
        val hasKnownEstimates: Boolean get() = knownEstimateCount > 0
        val isPartialEstimate: Boolean get() = knownEstimateCount in 1 until totalItems
        val isFullEstimate: Boolean get() = totalItems > 0 && knownEstimateCount == totalItems
    }

    fun parseOptionalPrice(raw: String): ParsedOptionalPrice {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ParsedOptionalPrice.Unknown
        val parsed = ReceiptLogic.money(trimmed) ?: return ParsedOptionalPrice.Invalid
        return ParsedOptionalPrice.Known(parsed)
    }

    fun formatQuantity(quantityMilli: Long): String {
        if (quantityMilli <= 0L) return "0"
        return BigDecimal.valueOf(quantityMilli, 3)
            .stripTrailingZeros()
            .toPlainString()
    }

    /**
     * Deterministic half-up calculation for quantityMilli * unitPrice / 1000.
     * Returns null when inputs are out of bounds or when the resulting rupiah exceeds ReceiptLogic.MAX_MONEY.
     */
    fun calculateLineEstimate(quantityMilli: Long, unitPrice: Long): Long? {
        if (quantityMilli !in 1L..MAX_QUANTITY_MILLI) return null
        if (unitPrice !in 0L..ReceiptLogic.MAX_MONEY) return null
        val derived = BigInteger.valueOf(quantityMilli)
            .multiply(BigInteger.valueOf(unitPrice))
            .add(BigInteger.valueOf(500L))
            .divide(BigInteger.valueOf(1000L))
        if (derived > BigInteger.valueOf(ReceiptLogic.MAX_MONEY)) return null
        return derived.longValueExact()
    }

    fun unitPriceFromHistory(amount: Long, quantityMilli: Long): Long? {
        if (quantityMilli <= 0L || amount !in 0L..ReceiptLogic.MAX_MONEY) return null
        return runCatching {
            BigDecimal.valueOf(amount)
                .multiply(BigDecimal.valueOf(1000L))
                .divide(BigDecimal.valueOf(quantityMilli), 0, RoundingMode.HALF_UP)
                .longValueExact()
        }.getOrNull()?.takeIf { it in 0L..ReceiptLogic.MAX_MONEY }
    }

    /**
     * Aggregates planned known estimates independently from checklist completion.
     * Unknown prices (unitPrice == null) are excluded from the subtotal and never treated as Rp0.
     * Guards against line and aggregate overflow using BigInteger.
     */
    fun summarize(items: List<ShoppingEstimateItem>): ShoppingSummary {
        val totalItems = items.size
        val checkedCount = items.count { it.checked }
        var knownCount = 0
        var sum = BigInteger.ZERO
        var overflowed = false
        val maxMoney = BigInteger.valueOf(ReceiptLogic.MAX_MONEY)

        for (item in items) {
            val price = item.unitPrice ?: continue
            knownCount++
            val line = calculateLineEstimate(item.quantityMilli, price)
            if (line == null) {
                overflowed = true
            } else {
                sum = sum.add(BigInteger.valueOf(line))
                if (sum > maxMoney) {
                    overflowed = true
                }
            }
        }

        val unknownCount = totalItems - knownCount
        val subtotal = when {
            knownCount == 0 -> null
            overflowed -> null
            else -> sum.longValueExact()
        }

        return ShoppingSummary(
            totalItems = totalItems,
            checkedCount = checkedCount,
            knownEstimateCount = knownCount,
            unknownPriceCount = unknownCount,
            knownSubtotal = subtotal,
            overflowed = overflowed
        )
    }

    fun formatHistoricalSource(merchant: String, date: String): String {
        val safeMerchant = merchant.trim().ifBlank { "-" }
        val safeDate = date.trim().ifBlank { "-" }
        return "Historis · $safeMerchant · $safeDate"
    }

    /**
     * Preserves historical source attribution only when product identity, unit, and unit price
     * remain unchanged from the historical or existing baseline.
     */
    fun resolveEstimateSource(
        productName: String,
        unit: String,
        parsedPrice: Long?,
        historySource: String? = null,
        historyName: String? = null,
        historyUnit: String? = null,
        historyPrice: Long? = null,
        existingSource: String? = null,
        existingName: String? = null,
        existingUnit: String? = null,
        existingPrice: Long? = null
    ): String {
        if (parsedPrice == null) return ""
        val cleanName = productName.trim()
        val cleanUnit = unit.trim()

        if (!historySource.isNullOrBlank() &&
            historyPrice != null &&
            parsedPrice == historyPrice &&
            cleanName == historyName?.trim() &&
            cleanUnit == historyUnit?.trim()
        ) {
            return historySource
        }

        if (!existingSource.isNullOrBlank() &&
            existingPrice != null &&
            parsedPrice == existingPrice &&
            cleanName == existingName?.trim() &&
            cleanUnit == existingUnit?.trim()
        ) {
            return existingSource
        }

        return SOURCE_MANUAL
    }
}
