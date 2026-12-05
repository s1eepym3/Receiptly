package id.receiptly.app.domain

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.security.MessageDigest
import java.util.Locale

object ReconciliationLogic {
    const val STATUS_ACTIVE = "ACTIVE"
    const val STATUS_STALE = "STALE"
    const val STATUS_UNDONE = "UNDONE"

    const val SOURCE_CURRENT = "CURRENT"
    const val SOURCE_MODIFIED = "MODIFIED"
    const val SOURCE_DELETED = "DELETED"

    const val ALLOC_MATCHED = "MATCHED"
    const val ALLOC_ADDITIONAL = "ADDITIONAL"

    enum class FulfillmentState {
        UNFULFILLED,
        PARTIAL,
        FULFILLED,
        NEEDS_REVIEW
    }

    enum class ExclusionReason {
        UNVERIFIED,
        INVALID_QUANTITY,
        MISSING_NAME,
        MISSING_UNIT,
        INVALID_AMOUNT
    }

    enum class DecisionKind {
        UNRESOLVED,
        MATCHED,
        ADDITIONAL
    }

    data class PlannedItemSource(
        val id: String,
        val basketId: String,
        val name: String,
        val quantityMilli: Long,
        val unit: String,
        val estimateUnitPrice: Long?,
        val estimateSource: String,
        val checked: Boolean
    )

    data class ReceiptSource(
        val id: String,
        val owner: String,
        val merchant: String,
        val date: String,
        val total: Long,
        val created: Long
    )

    data class ReceiptLineSource(
        val id: String,
        val receiptId: String,
        val name: String,
        val quantityMilli: Long,
        val unit: String,
        val amount: Long,
        val verified: Boolean
    )

    data class LedgerReconciliation(
        val id: String,
        val owner: String,
        val basketId: String,
        val receiptId: String,
        val status: String,
        val sourceState: String,
        val sourceRevision: String,
        val merchantSnapshot: String,
        val receiptDateSnapshot: String,
        val receiptTotalSnapshot: Long,
        val confirmedAt: Long
    )

    data class LedgerAllocation(
        val id: String,
        val reconciliationId: String,
        val basketId: String,
        val basketItemId: String?,
        val receiptId: String,
        val receiptItemId: String,
        val allocationType: String,
        val unitSnapshot: String,
        val matchedQtyMilli: Long,
        val matchedAmount: Long,
        val additionalQtyMilli: Long,
        val additionalAmount: Long,
        val plannedUnitPriceSnapshot: Long?,
        val comparableEstimateAmount: Long?
    )

    data class LegacyMatchEntry(
        val receiptId: String,
        val merchant: String,
        val count: Int,
        val actual: Long,
        val summary: String
    )

    data class LegacyMatchesInfo(
        val entries: List<LegacyMatchEntry>,
        val reservedReceiptIds: Set<String>,
        val hasLegacyHistory: Boolean,
        val isMalformed: Boolean
    )

    data class SourceLineInspection(
        val line: ReceiptLineSource,
        val eligible: Boolean,
        val exclusionReason: ExclusionReason?
    )

    data class PlannedItemProgress(
        val item: PlannedItemSource,
        val activeMatchedQtyMilli: Long,
        val staleReservedQtyMilli: Long,
        val remainingQtyMilli: Long,
        val availableForNewAllocationMilli: Long,
        val activeActualAmount: Long,
        val comparableActualAmount: Long,
        val comparableEstimateAmount: Long,
        val comparableCount: Int,
        val state: FulfillmentState
    ) {
        val isProtected: Boolean get() = activeMatchedQtyMilli > 0L || staleReservedQtyMilli > 0L
    }

    data class BasketFulfillmentSummary(
        val itemProgress: List<PlannedItemProgress>,
        val totalPlannedItems: Int,
        val fulfilledItemCount: Int,
        val partialItemCount: Int,
        val unfulfilledItemCount: Int,
        val needsReviewItemCount: Int,
        val hasStaleReconciliations: Boolean,
        val totalMatchedActual: Long,
        val totalAdditionalActual: Long,
        val totalComparableActual: Long,
        val totalComparableEstimate: Long,
        val totalComparableAllocations: Int,
        val overflowed: Boolean
    )

    data class LineDecisionInput(
        val receiptItemId: String,
        val decisionKind: DecisionKind,
        val targetBasketItemId: String?,
        val matchedQtyMilli: Long
    )

    data class CandidateSuggestion(
        val basketItemId: String?,
        val confidenceScore: Int,
        val suggestedQtyMilli: Long
    )

    data class ValidatedAllocation(
        val receiptItem: ReceiptLineSource,
        val allocationType: String,
        val basketItem: PlannedItemSource?,
        val matchedQtyMilli: Long,
        val matchedAmount: Long,
        val additionalQtyMilli: Long,
        val additionalAmount: Long,
        val comparableEstimateAmount: Long?,
        val position: Int
    )

    data class ValidatedReconciliationPlan(
        val owner: String,
        val basketId: String,
        val receipt: ReceiptSource,
        val sourceRevision: String,
        val planRevision: String,
        val allocations: List<ValidatedAllocation>,
        val excludedLines: List<SourceLineInspection>,
        val unmatchedPlannedSnapshots: List<PlannedItemProgress>,
        val matchedCount: Int,
        val matchedActualTotal: Long,
        val additionalActualTotal: Long,
        val comparableActualTotal: Long,
        val comparableEstimateTotal: Long,
        val comparableCount: Int
    )

    sealed class ValidationResult {
        data class Valid(val plan: ValidatedReconciliationPlan) : ValidationResult()
        data class Invalid(val code: ValidationErrorCode, val detail: String = "") : ValidationResult()
    }

    enum class ValidationErrorCode {
        OWNER_MISMATCH,
        BASKET_ARCHIVED,
        BASKET_EMPTY,
        LEGACY_BASKET_UNSUPPORTED,
        LEGACY_HISTORY_UNCERTAIN,
        RECEIPT_ALREADY_RECONCILED,
        NO_ELIGIBLE_RECEIPT_ITEMS,
        STALE_SOURCE_REVISION,
        STALE_PLAN_REVISION,
        UNRESOLVED_LINE,
        DUPLICATE_RECEIPT_LINE,
        LINE_ALREADY_ALLOCATED,
        INVALID_RECEIPT_LINE,
        INVALID_TARGET_ITEM,
        UNIT_INCOMPATIBLE,
        PACKAGE_SIZE_INCOMPATIBLE,
        INVALID_QUANTITY,
        OVER_ALLOCATION,
        ARITHMETIC_OVERFLOW
    }

    private val SIZE_TOKEN_REGEX = Regex(
        "\\b(\\d+(?:[.,]\\d+)?)\\s*(kg|gr|g|mg|ml|ltr|liter|l|pcs|pc|pack|pak|btl|sachet|sct|tab|dus|box|ons)\\b",
        RegexOption.IGNORE_CASE
    )

    fun parseLegacyMatches(raw: String?): LegacyMatchesInfo {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed == "[]") {
            return LegacyMatchesInfo(emptyList(), emptySet(), hasLegacyHistory = false, isMalformed = false)
        }
        val parsed = runCatching { MiniJsonParser(trimmed).parseRootArray() }.getOrNull()
            ?: return LegacyMatchesInfo(emptyList(), emptySet(), hasLegacyHistory = true, isMalformed = true)

        if (parsed.isEmpty()) {
            return LegacyMatchesInfo(emptyList(), emptySet(), hasLegacyHistory = false, isMalformed = false)
        }

        val entries = mutableListOf<LegacyMatchEntry>()
        val reserved = linkedSetOf<String>()
        var malformed = false

        for (item in parsed) {
            val obj = item as? Map<*, *>
            if (obj == null) {
                malformed = true
                continue
            }
            val receiptId = (obj["receipt"] as? String)?.trim().orEmpty()
            if (receiptId.isEmpty()) {
                malformed = true
                continue
            }
            reserved.add(receiptId)
            entries.add(
                LegacyMatchEntry(
                    receiptId = receiptId,
                    merchant = (obj["merchant"] as? String)?.trim().orEmpty(),
                    count = (obj["count"] as? Number)?.toInt() ?: 0,
                    actual = (obj["actual"] as? Number)?.toLong() ?: 0L,
                    summary = (obj["summary"] as? String).orEmpty()
                )
            )
        }

        return LegacyMatchesInfo(
            entries = entries,
            reservedReceiptIds = reserved,
            hasLegacyHistory = true,
            isMalformed = malformed
        )
    }

    private class MiniJsonParser(private val src: String) {
        private var pos = 0

        fun parseRootArray(): List<Any?> {
            skipWs()
            val arr = parseArray()
            skipWs()
            require(pos == src.length)
            return arr
        }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun parseValue(): Any? {
            skipWs()
            require(pos < src.length)
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> {
                    require(src.startsWith("true", pos))
                    pos += 4
                    true
                }
                'f' -> {
                    require(src.startsWith("false", pos))
                    pos += 5
                    false
                }
                'n' -> {
                    require(src.startsWith("null", pos))
                    pos += 4
                    null
                }
                else -> parseNumber()
            }
        }

        private fun parseArray(): List<Any?> {
            require(src[pos] == '[')
            pos++
            skipWs()
            val list = mutableListOf<Any?>()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWs()
                require(pos < src.length)
                when (src[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']'")
                }
            }
        }

        private fun parseObject(): Map<String, Any?> {
            require(src[pos] == '{')
            pos++
            skipWs()
            val map = linkedMapOf<String, Any?>()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWs()
                val key = parseString()
                skipWs()
                require(pos < src.length && src[pos] == ':')
                pos++
                map[key] = parseValue()
                skipWs()
                require(pos < src.length)
                when (src[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}'")
                }
            }
        }

        private fun parseString(): String {
            require(pos < src.length && src[pos] == '"')
            pos++
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(pos < src.length)
                        when (val esc = src[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                require(pos + 4 <= src.length)
                                sb.append(src.substring(pos, pos + 4).toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("Bad escape")
                        }
                    }
                    else -> {
                        require(ch.code >= 0x20)
                        sb.append(ch)
                    }
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (src[pos] == '-') pos++
            while (pos < src.length && src[pos].isDigit()) pos++
            var isFloat = false
            if (pos < src.length && src[pos] == '.') {
                isFloat = true
                pos++
                while (pos < src.length && src[pos].isDigit()) pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                while (pos < src.length && src[pos].isDigit()) pos++
            }
            val token = src.substring(start, pos)
            return if (isFloat) token.toDouble() else token.toLong()
        }
    }

    fun inspectReceiptLine(line: ReceiptLineSource): SourceLineInspection {
        val reason = when {
            !line.verified -> ExclusionReason.UNVERIFIED
            line.name.isBlank() -> ExclusionReason.MISSING_NAME
            line.unit.isBlank() -> ExclusionReason.MISSING_UNIT
            line.quantityMilli !in 1L..ShoppingLogic.MAX_QUANTITY_MILLI -> ExclusionReason.INVALID_QUANTITY
            line.amount !in 0L..ReceiptLogic.MAX_MONEY -> ExclusionReason.INVALID_AMOUNT
            else -> null
        }
        return SourceLineInspection(line, eligible = reason == null, exclusionReason = reason)
    }

    fun computeReceiptFingerprint(receipt: ReceiptSource, items: List<ReceiptLineSource>): String {
        val sb = StringBuilder()
        sb.append(receipt.id).append('|')
            .append(receipt.merchant.trim()).append('|')
            .append(receipt.date.trim()).append('|')
            .append(receipt.total).append('|')
            .append(items.size)
        for (item in items) {
            sb.append('\n')
                .append(item.name.trim()).append('|')
                .append(item.quantityMilli).append('|')
                .append(item.unit.trim().lowercase(Locale.ROOT)).append('|')
                .append(item.amount).append('|')
                .append(if (item.verified) '1' else '0')
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(sb.toString().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    /**
     * Deterministic shopping-plan fingerprint covering planned item IDs, identities, units,
     * quantities, estimate values, estimate attribution, and active/stale reservation state.
     * Excludes checklist-only state (BasketItem.checked) and unrelated cosmetic list metadata.
     */
    fun computeShoppingPlanFingerprint(
        basketArchived: Boolean,
        legacyInfo: LegacyMatchesInfo,
        plannedItems: List<PlannedItemSource>,
        reconciliations: List<LedgerReconciliation>,
        allocations: List<LedgerAllocation>
    ): String {
        val sb = StringBuilder()
        sb.append(if (basketArchived) '1' else '0').append('|')
            .append(if (legacyInfo.hasLegacyHistory) '1' else '0').append('|')
            .append(if (legacyInfo.isMalformed) '1' else '0').append('|')
            .append(legacyInfo.reservedReceiptIds.sorted().joinToString(",")).append('|')
            .append(plannedItems.size)
        for (item in plannedItems.sortedBy { it.id }) {
            sb.append('\n')
                .append("P|")
                .append(item.id).append('|')
                .append(item.name.trim()).append('|')
                .append(item.quantityMilli).append('|')
                .append(item.unit.trim().lowercase(Locale.ROOT)).append('|')
                .append(item.estimateUnitPrice?.toString() ?: "null").append('|')
                .append(item.estimateSource.trim())
        }
        val relevantRecs = reconciliations
            .filter { it.status == STATUS_ACTIVE || it.status == STATUS_STALE }
            .sortedBy { it.id }
        val relevantRecIds = relevantRecs.mapTo(mutableSetOf()) { it.id }
        sb.append('\n').append("R|").append(relevantRecs.size)
        for (rec in relevantRecs) {
            sb.append('\n')
                .append("REC|")
                .append(rec.id).append('|')
                .append(rec.receiptId).append('|')
                .append(rec.status).append('|')
                .append(rec.sourceState).append('|')
                .append(rec.sourceRevision)
        }
        val relevantAllocs = allocations
            .filter { it.reconciliationId in relevantRecIds }
            .sortedBy { it.id }
        sb.append('\n').append("A|").append(relevantAllocs.size)
        for (alloc in relevantAllocs) {
            sb.append('\n')
                .append("ALC|")
                .append(alloc.id).append('|')
                .append(alloc.reconciliationId).append('|')
                .append(alloc.basketItemId.orEmpty()).append('|')
                .append(alloc.receiptItemId).append('|')
                .append(alloc.allocationType).append('|')
                .append(alloc.matchedQtyMilli).append('|')
                .append(alloc.matchedAmount).append('|')
                .append(alloc.comparableEstimateAmount?.toString() ?: "null")
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(sb.toString().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    /**
     * Deterministic HALF_UP allocation of line amount proportional to matchedQtyMilli / receiptQtyMilli.
     * Residual belongs to the additional portion so matchedAmount + additionalAmount == receiptAmount.
     */
    fun allocateProportionalAmount(
        receiptAmount: Long,
        receiptQtyMilli: Long,
        matchedQtyMilli: Long
    ): Long? {
        if (receiptAmount !in 0L..ReceiptLogic.MAX_MONEY) return null
        if (receiptQtyMilli !in 1L..ShoppingLogic.MAX_QUANTITY_MILLI) return null
        if (matchedQtyMilli !in 0L..receiptQtyMilli) return null
        if (matchedQtyMilli == 0L) return 0L
        if (matchedQtyMilli == receiptQtyMilli) return receiptAmount
        return runCatching {
            BigDecimal.valueOf(receiptAmount)
                .multiply(BigDecimal.valueOf(matchedQtyMilli))
                .divide(BigDecimal.valueOf(receiptQtyMilli), 0, RoundingMode.HALF_UP)
                .longValueExact()
                .coerceIn(0L, receiptAmount)
        }.getOrNull()
    }

    fun computeBasketFulfillment(
        plannedItems: List<PlannedItemSource>,
        reconciliations: List<LedgerReconciliation>,
        allocations: List<LedgerAllocation>
    ): BasketFulfillmentSummary {
        val recById = reconciliations.associateBy { it.id }
        val activeRecIds = reconciliations.filter { it.status == STATUS_ACTIVE }.mapTo(mutableSetOf()) { it.id }
        val staleRecIds = reconciliations.filter { it.status == STATUS_STALE }.mapTo(mutableSetOf()) { it.id }

        val activeMatchedByItem = mutableMapOf<String, BigInteger>()
        val staleReservedByItem = mutableMapOf<String, BigInteger>()
        val activeActualByItem = mutableMapOf<String, BigInteger>()
        val comparableActualByItem = mutableMapOf<String, BigInteger>()
        val comparableEstimateByItem = mutableMapOf<String, BigInteger>()
        val comparableCountByItem = mutableMapOf<String, Int>()

        var totalMatchedActual = BigInteger.ZERO
        var totalAdditionalActual = BigInteger.ZERO
        var totalComparableActual = BigInteger.ZERO
        var totalComparableEstimate = BigInteger.ZERO
        var totalComparableCount = 0
        var overflowed = false

        for (alloc in allocations) {
            val parent = recById[alloc.reconciliationId] ?: continue
            val isActive = parent.id in activeRecIds
            val isStale = parent.id in staleRecIds
            if (!isActive && !isStale) continue

            if (isActive) {
                if (alloc.allocationType == ALLOC_MATCHED) {
                    totalMatchedActual = totalMatchedActual.add(BigInteger.valueOf(alloc.matchedAmount))
                }
                totalAdditionalActual = totalAdditionalActual.add(BigInteger.valueOf(alloc.additionalAmount))
            }

            val itemId = alloc.basketItemId ?: continue
            if (alloc.allocationType != ALLOC_MATCHED || alloc.matchedQtyMilli <= 0L) continue

            if (isActive) {
                activeMatchedByItem[itemId] = (activeMatchedByItem[itemId] ?: BigInteger.ZERO)
                    .add(BigInteger.valueOf(alloc.matchedQtyMilli))
                activeActualByItem[itemId] = (activeActualByItem[itemId] ?: BigInteger.ZERO)
                    .add(BigInteger.valueOf(alloc.matchedAmount))
                if (alloc.plannedUnitPriceSnapshot != null && alloc.comparableEstimateAmount != null) {
                    comparableActualByItem[itemId] = (comparableActualByItem[itemId] ?: BigInteger.ZERO)
                        .add(BigInteger.valueOf(alloc.matchedAmount))
                    comparableEstimateByItem[itemId] = (comparableEstimateByItem[itemId] ?: BigInteger.ZERO)
                        .add(BigInteger.valueOf(alloc.comparableEstimateAmount))
                    comparableCountByItem[itemId] = (comparableCountByItem[itemId] ?: 0) + 1
                    totalComparableActual = totalComparableActual.add(BigInteger.valueOf(alloc.matchedAmount))
                    totalComparableEstimate = totalComparableEstimate.add(BigInteger.valueOf(alloc.comparableEstimateAmount))
                    totalComparableCount++
                }
            } else if (isStale) {
                staleReservedByItem[itemId] = (staleReservedByItem[itemId] ?: BigInteger.ZERO)
                    .add(BigInteger.valueOf(alloc.matchedQtyMilli))
            }
        }

        val maxMoney = BigInteger.valueOf(ReceiptLogic.MAX_MONEY)
        if (totalMatchedActual > maxMoney || totalAdditionalActual > maxMoney ||
            totalComparableActual > maxMoney || totalComparableEstimate > maxMoney
        ) {
            overflowed = true
        }

        val itemProgress = plannedItems.map { item ->
            val activeQtyBig = activeMatchedByItem[item.id] ?: BigInteger.ZERO
            val staleQtyBig = staleReservedByItem[item.id] ?: BigInteger.ZERO
            val activeQty = activeQtyBig.min(BigInteger.valueOf(Long.MAX_VALUE)).longValueExact()
            val staleQty = staleQtyBig.min(BigInteger.valueOf(Long.MAX_VALUE)).longValueExact()
            val remaining = (item.quantityMilli - activeQty).coerceAtLeast(0L)
            val available = (item.quantityMilli - activeQty - staleQty).coerceAtLeast(0L)

            val activeActualBig = activeActualByItem[item.id] ?: BigInteger.ZERO
            val compActualBig = comparableActualByItem[item.id] ?: BigInteger.ZERO
            val compEstBig = comparableEstimateByItem[item.id] ?: BigInteger.ZERO
            if (activeActualBig > maxMoney || compActualBig > maxMoney || compEstBig > maxMoney) {
                overflowed = true
            }

            val state = when {
                staleQty > 0L -> FulfillmentState.NEEDS_REVIEW
                activeQty <= 0L -> FulfillmentState.UNFULFILLED
                activeQty < item.quantityMilli -> FulfillmentState.PARTIAL
                else -> FulfillmentState.FULFILLED
            }

            PlannedItemProgress(
                item = item,
                activeMatchedQtyMilli = activeQty,
                staleReservedQtyMilli = staleQty,
                remainingQtyMilli = remaining,
                availableForNewAllocationMilli = available,
                activeActualAmount = activeActualBig.min(maxMoney).longValueExact(),
                comparableActualAmount = compActualBig.min(maxMoney).longValueExact(),
                comparableEstimateAmount = compEstBig.min(maxMoney).longValueExact(),
                comparableCount = comparableCountByItem[item.id] ?: 0,
                state = state
            )
        }

        return BasketFulfillmentSummary(
            itemProgress = itemProgress,
            totalPlannedItems = plannedItems.size,
            fulfilledItemCount = itemProgress.count { it.state == FulfillmentState.FULFILLED },
            partialItemCount = itemProgress.count { it.state == FulfillmentState.PARTIAL },
            unfulfilledItemCount = itemProgress.count { it.state == FulfillmentState.UNFULFILLED },
            needsReviewItemCount = itemProgress.count { it.state == FulfillmentState.NEEDS_REVIEW },
            hasStaleReconciliations = staleRecIds.isNotEmpty(),
            totalMatchedActual = totalMatchedActual.min(maxMoney).longValueExact(),
            totalAdditionalActual = totalAdditionalActual.min(maxMoney).longValueExact(),
            totalComparableActual = totalComparableActual.min(maxMoney).longValueExact(),
            totalComparableEstimate = totalComparableEstimate.min(maxMoney).longValueExact(),
            totalComparableAllocations = totalComparableCount,
            overflowed = overflowed
        )
    }

    fun extractSizeTokens(name: String): Set<String> {
        return SIZE_TOKEN_REGEX.findAll(name.lowercase(Locale.ROOT))
            .map { match ->
                val rawNum = match.groupValues[1].replace(',', '.')
                val normalizedNum = runCatching {
                    BigDecimal(rawNum).stripTrailingZeros().toPlainString()
                }.getOrDefault(rawNum)
                val unit = when (val u = match.groupValues[2].lowercase(Locale.ROOT)) {
                    "gr" -> "g"
                    "ltr", "liter" -> "l"
                    "pc" -> "pcs"
                    "pak" -> "pack"
                    "sct" -> "sachet"
                    else -> u
                }
                "$normalizedNum$unit"
            }
            .toSet()
    }

    fun extractWordTokens(name: String): Set<String> {
        val withoutSizes = SIZE_TOKEN_REGEX.replace(name.lowercase(Locale.ROOT), " ")
        return ReceiptLogic.normalize(withoutSizes)
            .split(' ')
            .map { it.trim() }
            .filter { it.length >= 2 }
            .toSet()
    }

    fun unitsCompatible(unitA: String, unitB: String): Boolean {
        val a = unitA.trim()
        val b = unitB.trim()
        return a.isNotEmpty() && b.isNotEmpty() && a.equals(b, ignoreCase = true)
    }

    fun packageSizesCompatible(nameA: String, nameB: String): Boolean {
        val sizesA = extractSizeTokens(nameA)
        val sizesB = extractSizeTokens(nameB)
        return sizesA.isEmpty() || sizesB.isEmpty() || sizesA == sizesB
    }

    fun suggestCandidateForLine(
        line: ReceiptLineSource,
        plannedProgress: List<PlannedItemProgress>,
        reservedPlannedRemainingMilli: Map<String, Long>
    ): CandidateSuggestion {
        val inspection = inspectReceiptLine(line)
        if (!inspection.eligible) return CandidateSuggestion(null, 0, 0L)

        val lineSizes = extractSizeTokens(line.name)
        val lineWords = extractWordTokens(line.name)
        val lineNorm = ReceiptLogic.normalize(line.name)

        val scored = mutableListOf<Triple<PlannedItemProgress, Int, Long>>()

        for (p in plannedProgress) {
            val remaining = reservedPlannedRemainingMilli[p.item.id] ?: p.availableForNewAllocationMilli
            if (remaining <= 0L) continue
            if (!unitsCompatible(p.item.unit, line.unit)) continue
            if (!packageSizesCompatible(p.item.name, line.name)) continue

            val plannedSizes = extractSizeTokens(p.item.name)

            val plannedNorm = ReceiptLogic.normalize(p.item.name)
            val plannedWords = extractWordTokens(p.item.name)

            val score = when {
                lineNorm.isNotEmpty() && lineNorm == plannedNorm -> 100
                lineWords.isNotEmpty() && plannedWords.isNotEmpty() && lineWords == plannedWords && lineSizes == plannedSizes -> 95
                lineWords.isNotEmpty() && plannedWords.isNotEmpty() -> {
                    val intersection = lineWords.intersect(plannedWords)
                    if (intersection.isEmpty()) {
                        0
                    } else {
                        val unionSize = lineWords.union(plannedWords).size
                        val minSize = minOf(lineWords.size, plannedWords.size)
                        val jaccard = intersection.size.toDouble() / unionSize.toDouble()
                        val containment = intersection.size.toDouble() / minSize.toDouble()
                        when {
                            containment >= 1.0 && jaccard >= 0.5 && (lineSizes.isEmpty() || plannedSizes.isEmpty() || lineSizes == plannedSizes) -> 80
                            jaccard >= 0.65 -> 72
                            else -> 0
                        }
                    }
                }
                else -> 0
            }

            if (score >= 70) {
                scored.add(Triple(p, score, minOf(line.quantityMilli, remaining)))
            }
        }

        if (scored.isEmpty()) return CandidateSuggestion(null, 0, 0L)
        val sorted = scored.sortedByDescending { it.second }
        if (sorted.size >= 2 && sorted[0].second == sorted[1].second) {
            // Ambiguous tie -> do not auto-suggest
            return CandidateSuggestion(null, 0, 0L)
        }
        val best = sorted.first()
        return CandidateSuggestion(best.first.item.id, best.second, best.third)
    }

    fun buildValidatedReconciliationPlan(
        owner: String,
        basketId: String,
        basketArchived: Boolean,
        legacyInfo: LegacyMatchesInfo,
        receipt: ReceiptSource,
        receiptItems: List<ReceiptLineSource>,
        plannedItems: List<PlannedItemSource>,
        existingReconciliations: List<LedgerReconciliation>,
        existingAllocations: List<LedgerAllocation>,
        reservedReceiptIds: Set<String>,
        activeLineIds: Set<String>,
        expectedSourceRevision: String,
        expectedPlanRevision: String,
        decisions: List<LineDecisionInput>,
        hasUncertainLegacyReservations: Boolean = false
    ): ValidationResult {
        if (owner.isBlank() || receipt.owner != owner) {
            return ValidationResult.Invalid(ValidationErrorCode.OWNER_MISMATCH)
        }
        if (basketArchived) {
            return ValidationResult.Invalid(ValidationErrorCode.BASKET_ARCHIVED)
        }
        if (plannedItems.isEmpty()) {
            return ValidationResult.Invalid(ValidationErrorCode.BASKET_EMPTY)
        }
        if (legacyInfo.hasLegacyHistory || legacyInfo.isMalformed) {
            return ValidationResult.Invalid(ValidationErrorCode.LEGACY_BASKET_UNSUPPORTED)
        }
        if (hasUncertainLegacyReservations) {
            return ValidationResult.Invalid(ValidationErrorCode.LEGACY_HISTORY_UNCERTAIN)
        }
        if (receipt.id in reservedReceiptIds) {
            return ValidationResult.Invalid(ValidationErrorCode.RECEIPT_ALREADY_RECONCILED)
        }

        val currentRevision = computeReceiptFingerprint(receipt, receiptItems)
        if (currentRevision != expectedSourceRevision) {
            return ValidationResult.Invalid(ValidationErrorCode.STALE_SOURCE_REVISION)
        }

        val currentPlanRevision = computeShoppingPlanFingerprint(
            basketArchived = basketArchived,
            legacyInfo = legacyInfo,
            plannedItems = plannedItems,
            reconciliations = existingReconciliations,
            allocations = existingAllocations
        )
        if (currentPlanRevision != expectedPlanRevision) {
            return ValidationResult.Invalid(ValidationErrorCode.STALE_PLAN_REVISION)
        }

        val inspected = receiptItems.map(::inspectReceiptLine)
        val eligibleLines = inspected.filter { it.eligible }.map { it.line }
        val excludedLines = inspected.filter { !it.eligible }

        if (eligibleLines.isEmpty()) {
            return ValidationResult.Invalid(ValidationErrorCode.NO_ELIGIBLE_RECEIPT_ITEMS)
        }

        val eligibleById = eligibleLines.associateBy { it.id }
        val plannedById = plannedItems.associateBy { it.id }
        val currentSummary = computeBasketFulfillment(plannedItems, existingReconciliations, existingAllocations)
        val runningRemaining = currentSummary.itemProgress.associate {
            it.item.id to it.availableForNewAllocationMilli
        }.toMutableMap()

        val seenLineIds = mutableSetOf<String>()
        val decisionsByLine = mutableMapOf<String, LineDecisionInput>()
        for (d in decisions) {
            if (!seenLineIds.add(d.receiptItemId)) {
                return ValidationResult.Invalid(ValidationErrorCode.DUPLICATE_RECEIPT_LINE, d.receiptItemId)
            }
            if (d.receiptItemId in activeLineIds) {
                return ValidationResult.Invalid(ValidationErrorCode.LINE_ALREADY_ALLOCATED, d.receiptItemId)
            }
            if (d.receiptItemId !in eligibleById) {
                return ValidationResult.Invalid(ValidationErrorCode.INVALID_RECEIPT_LINE, d.receiptItemId)
            }
            decisionsByLine[d.receiptItemId] = d
        }

        for (line in eligibleLines) {
            val d = decisionsByLine[line.id]
            if (d == null || d.decisionKind == DecisionKind.UNRESOLVED) {
                return ValidationResult.Invalid(ValidationErrorCode.UNRESOLVED_LINE, line.name)
            }
        }

        val validatedAllocations = mutableListOf<ValidatedAllocation>()
        var matchedActualSum = BigInteger.ZERO
        var additionalActualSum = BigInteger.ZERO
        var comparableActualSum = BigInteger.ZERO
        var comparableEstimateSum = BigInteger.ZERO
        var comparableCount = 0
        var matchedCount = 0
        val maxMoney = BigInteger.valueOf(ReceiptLogic.MAX_MONEY)

        eligibleLines.forEachIndexed { pos, line ->
            val d = decisionsByLine[line.id]!!
            if (d.decisionKind == DecisionKind.ADDITIONAL) {
                additionalActualSum = additionalActualSum.add(BigInteger.valueOf(line.amount))
                validatedAllocations.add(
                    ValidatedAllocation(
                        receiptItem = line,
                        allocationType = ALLOC_ADDITIONAL,
                        basketItem = null,
                        matchedQtyMilli = 0L,
                        matchedAmount = 0L,
                        additionalQtyMilli = line.quantityMilli,
                        additionalAmount = line.amount,
                        comparableEstimateAmount = null,
                        position = pos
                    )
                )
            } else {
                val targetId = d.targetBasketItemId
                    ?: return ValidationResult.Invalid(ValidationErrorCode.INVALID_TARGET_ITEM, line.name)
                val target = plannedById[targetId]
                    ?: return ValidationResult.Invalid(ValidationErrorCode.INVALID_TARGET_ITEM, targetId)
                if (!unitsCompatible(target.unit, line.unit)) {
                    return ValidationResult.Invalid(ValidationErrorCode.UNIT_INCOMPATIBLE, line.name)
                }
                if (!packageSizesCompatible(target.name, line.name)) {
                    return ValidationResult.Invalid(ValidationErrorCode.PACKAGE_SIZE_INCOMPATIBLE, line.name)
                }
                if (d.matchedQtyMilli !in 1L..line.quantityMilli) {
                    return ValidationResult.Invalid(ValidationErrorCode.INVALID_QUANTITY, line.name)
                }
                val available = runningRemaining[target.id] ?: 0L
                if (d.matchedQtyMilli > available) {
                    return ValidationResult.Invalid(ValidationErrorCode.OVER_ALLOCATION, target.name)
                }

                val matchedAmount = allocateProportionalAmount(line.amount, line.quantityMilli, d.matchedQtyMilli)
                    ?: return ValidationResult.Invalid(ValidationErrorCode.ARITHMETIC_OVERFLOW, line.name)
                val additionalQty = line.quantityMilli - d.matchedQtyMilli
                val additionalAmount = line.amount - matchedAmount

                val comparableEstimate = if (target.estimateUnitPrice != null) {
                    ShoppingLogic.calculateLineEstimate(d.matchedQtyMilli, target.estimateUnitPrice)
                        ?: return ValidationResult.Invalid(ValidationErrorCode.ARITHMETIC_OVERFLOW, target.name)
                } else {
                    null
                }

                runningRemaining[target.id] = available - d.matchedQtyMilli
                matchedCount++
                matchedActualSum = matchedActualSum.add(BigInteger.valueOf(matchedAmount))
                additionalActualSum = additionalActualSum.add(BigInteger.valueOf(additionalAmount))
                if (comparableEstimate != null) {
                    comparableCount++
                    comparableActualSum = comparableActualSum.add(BigInteger.valueOf(matchedAmount))
                    comparableEstimateSum = comparableEstimateSum.add(BigInteger.valueOf(comparableEstimate))
                }

                validatedAllocations.add(
                    ValidatedAllocation(
                        receiptItem = line,
                        allocationType = ALLOC_MATCHED,
                        basketItem = target,
                        matchedQtyMilli = d.matchedQtyMilli,
                        matchedAmount = matchedAmount,
                        additionalQtyMilli = additionalQty,
                        additionalAmount = additionalAmount,
                        comparableEstimateAmount = comparableEstimate,
                        position = pos
                    )
                )
            }
        }

        if (matchedActualSum > maxMoney || additionalActualSum > maxMoney ||
            comparableActualSum > maxMoney || comparableEstimateSum > maxMoney
        ) {
            return ValidationResult.Invalid(ValidationErrorCode.ARITHMETIC_OVERFLOW)
        }

        val unmatchedPlanned = currentSummary.itemProgress.mapNotNull { prog ->
            val remainingAfter = runningRemaining[prog.item.id] ?: prog.availableForNewAllocationMilli
            if (remainingAfter > 0L) prog.copy(remainingQtyMilli = remainingAfter) else null
        }

        return ValidationResult.Valid(
            ValidatedReconciliationPlan(
                owner = owner,
                basketId = basketId,
                receipt = receipt,
                sourceRevision = currentRevision,
                planRevision = currentPlanRevision,
                allocations = validatedAllocations,
                excludedLines = excludedLines,
                unmatchedPlannedSnapshots = unmatchedPlanned,
                matchedCount = matchedCount,
                matchedActualTotal = matchedActualSum.longValueExact(),
                additionalActualTotal = additionalActualSum.longValueExact(),
                comparableActualTotal = comparableActualSum.longValueExact(),
                comparableEstimateTotal = comparableEstimateSum.longValueExact(),
                comparableCount = comparableCount
            )
        )
    }

    private fun StringBuilder.appendJsonString(value: String): StringBuilder {
        append('"')
        for (ch in value) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) {
                    append("\\u%04x".format(ch.code))
                } else {
                    append(ch)
                }
            }
        }
        append('"')
        return this
    }

    fun buildSnapshotPayloadJson(plan: ValidatedReconciliationPlan): String {
        val sb = StringBuilder(512)
        sb.append('{')
        sb.append("\"version\":1")
        sb.append(",\"roundingPolicy\":\"ALLOCATION_HALF_UP\"")
        sb.append(",\"receiptId\":").appendJsonString(plan.receipt.id)
        sb.append(",\"merchant\":").appendJsonString(plan.receipt.merchant)
        sb.append(",\"date\":").appendJsonString(plan.receipt.date)
        sb.append(",\"receiptTotal\":").append(plan.receipt.total)
        sb.append(",\"sourceRevision\":").appendJsonString(plan.sourceRevision)
        sb.append(",\"matchedCount\":").append(plan.matchedCount)
        sb.append(",\"matchedActualTotal\":").append(plan.matchedActualTotal)
        sb.append(",\"additionalActualTotal\":").append(plan.additionalActualTotal)
        sb.append(",\"comparableActualTotal\":").append(plan.comparableActualTotal)
        sb.append(",\"comparableEstimateTotal\":").append(plan.comparableEstimateTotal)
        sb.append(",\"comparableCount\":").append(plan.comparableCount)
        sb.append(",\"excludedLines\":[")
        plan.excludedLines.forEachIndexed { idx, ex ->
            if (idx > 0) sb.append(',')
            sb.append('{')
            sb.append("\"receiptItemId\":").appendJsonString(ex.line.id)
            sb.append(",\"name\":").appendJsonString(ex.line.name)
            sb.append(",\"quantityMilli\":").append(ex.line.quantityMilli)
            sb.append(",\"unit\":").appendJsonString(ex.line.unit)
            sb.append(",\"amount\":").append(ex.line.amount)
            sb.append(",\"reason\":").appendJsonString(ex.exclusionReason?.name.orEmpty())
            sb.append('}')
        }
        sb.append("],\"unmatchedPlanned\":[")
        plan.unmatchedPlannedSnapshots.forEachIndexed { idx, rem ->
            if (idx > 0) sb.append(',')
            sb.append('{')
            sb.append("\"basketItemId\":").appendJsonString(rem.item.id)
            sb.append(",\"name\":").appendJsonString(rem.item.name)
            sb.append(",\"remainingQtyMilli\":").append(rem.remainingQtyMilli)
            sb.append(",\"plannedQtyMilli\":").append(rem.item.quantityMilli)
            sb.append(",\"unit\":").appendJsonString(rem.item.unit)
            if (rem.item.estimateUnitPrice != null) {
                sb.append(",\"estimateUnitPrice\":").append(rem.item.estimateUnitPrice)
            }
            sb.append('}')
        }
        sb.append("]}")
        return sb.toString()
    }
}
