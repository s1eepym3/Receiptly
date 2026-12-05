package id.receiptly.app

import id.receiptly.app.domain.ReceiptLogic
import id.receiptly.app.domain.ReconciliationLogic
import id.receiptly.app.domain.ReconciliationLogic.DecisionKind
import id.receiptly.app.domain.ReconciliationLogic.ExclusionReason
import id.receiptly.app.domain.ReconciliationLogic.FulfillmentState
import id.receiptly.app.domain.ReconciliationLogic.LineDecisionInput
import id.receiptly.app.domain.ReconciliationLogic.PlannedItemSource
import id.receiptly.app.domain.ReconciliationLogic.ReceiptLineSource
import id.receiptly.app.domain.ReconciliationLogic.ReceiptSource
import id.receiptly.app.domain.ReconciliationLogic.ValidationErrorCode
import id.receiptly.app.domain.ReconciliationLogic.ValidationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconciliationLogicTest {

    private fun sampleReceipt(
        id: String = "rec-1",
        owner: String = "u1",
        merchant: String = "Toko Berkah",
        date: String = "2026-12-01",
        total: Long = 50000L
    ) = ReceiptSource(id, owner, merchant, date, total, 1000L)

    private fun planned(
        id: String,
        name: String,
        qtyMilli: Long,
        unit: String,
        est: Long? = null,
        checked: Boolean = false
    ) = PlannedItemSource(id, "basket-1", name, qtyMilli, unit, est, if (est != null) "Manual" else "", checked)

    private fun receiptLine(
        id: String,
        name: String,
        qtyMilli: Long,
        unit: String,
        amount: Long,
        verified: Boolean = true,
        receiptId: String = "rec-1"
    ) = ReceiptLineSource(id, receiptId, name, qtyMilli, unit, amount, verified)

    @Test
    fun unverifiedAndIncompleteLinesAreExcludedWithClearReasons() {
        val unverified = ReconciliationLogic.inspectReceiptLine(receiptLine("l1", "Beras", 1000L, "kg", 15000L, verified = false))
        assertFalse(unverified.eligible)
        assertEquals(ExclusionReason.UNVERIFIED, unverified.exclusionReason)

        val badQty = ReconciliationLogic.inspectReceiptLine(receiptLine("l2", "Beras", 0L, "kg", 15000L, verified = true))
        assertFalse(badQty.eligible)
        assertEquals(ExclusionReason.INVALID_QUANTITY, badQty.exclusionReason)

        val blankName = ReconciliationLogic.inspectReceiptLine(receiptLine("l3", "  ", 1000L, "kg", 15000L, verified = true))
        assertFalse(blankName.eligible)
        assertEquals(ExclusionReason.MISSING_NAME, blankName.exclusionReason)

        val blankUnit = ReconciliationLogic.inspectReceiptLine(receiptLine("l4", "Beras", 1000L, "", 15000L, verified = true))
        assertFalse(blankUnit.eligible)
        assertEquals(ExclusionReason.MISSING_UNIT, blankUnit.exclusionReason)

        val badAmount = ReconciliationLogic.inspectReceiptLine(receiptLine("l5", "Beras", 1000L, "kg", -1L, verified = true))
        assertFalse(badAmount.eligible)
        assertEquals(ExclusionReason.INVALID_AMOUNT, badAmount.exclusionReason)

        val r = sampleReceipt()
        val lines = listOf(unverified.line, badQty.line)
        val plannedList = listOf(planned("b1", "Beras", 5000L, "kg", 15000L))
        val res = ReconciliationLogic.buildValidatedReconciliationPlan(
            owner = "u1",
            basketId = "basket-1",
            basketArchived = false,
            legacyInfo = ReconciliationLogic.parseLegacyMatches("[]"),
            receipt = r,
            receiptItems = lines,
            plannedItems = plannedList,
            existingReconciliations = emptyList(),
            existingAllocations = emptyList(),
            reservedReceiptIds = emptySet(),
            activeLineIds = emptySet(),
            expectedSourceRevision = ReconciliationLogic.computeReceiptFingerprint(r, lines),
            expectedPlanRevision = ReconciliationLogic.computeShoppingPlanFingerprint(
                false, ReconciliationLogic.parseLegacyMatches("[]"), plannedList, emptyList(), emptyList()
            ),
            decisions = emptyList()
        )
        assertTrue(res is ValidationResult.Invalid)
        assertEquals(ValidationErrorCode.NO_ELIGIBLE_RECEIPT_ITEMS, (res as ValidationResult.Invalid).code)
    }

    @Test
    fun cumulativePartialPurchasesAcrossMultipleReceiptsAndExtraItems() {
        val berasPlan = planned("b1", "Beras", 5000L, "kg", 15000L, checked = false)
        val tisuPlan = planned("b2", "Tisu", 2000L, "pack", null, checked = false)

        val rA = sampleReceipt("rec-A", merchant = "Toko A", date = "2026-12-01", total = 40000L)
        val linesA = listOf(
            receiptLine("a1", "Beras", 2000L, "kg", 28000L, receiptId = "rec-A"),
            receiptLine("a2", "Air Mineral", 1000L, "btl", 5000L, receiptId = "rec-A"),
            receiptLine("a3", "Item Belum Verifikasi", 1000L, "pcs", 7000L, verified = false, receiptId = "rec-A")
        )
        val plannedList = listOf(berasPlan, tisuPlan)
        val planARes = ReconciliationLogic.buildValidatedReconciliationPlan(
            owner = "u1",
            basketId = "basket-1",
            basketArchived = false,
            legacyInfo = ReconciliationLogic.parseLegacyMatches("[]"),
            receipt = rA,
            receiptItems = linesA,
            plannedItems = plannedList,
            existingReconciliations = emptyList(),
            existingAllocations = emptyList(),
            reservedReceiptIds = emptySet(),
            activeLineIds = emptySet(),
            expectedSourceRevision = ReconciliationLogic.computeReceiptFingerprint(rA, linesA),
            expectedPlanRevision = ReconciliationLogic.computeShoppingPlanFingerprint(
                false, ReconciliationLogic.parseLegacyMatches("[]"), plannedList, emptyList(), emptyList()
            ),
            decisions = listOf(
                LineDecisionInput("a1", DecisionKind.MATCHED, "b1", 2000L),
                LineDecisionInput("a2", DecisionKind.ADDITIONAL, null, 0L)
            )
        )
        assertTrue(planARes is ValidationResult.Valid)
        val planA = (planARes as ValidationResult.Valid).plan
        assertEquals(1, planA.matchedCount)
        assertEquals(28000L, planA.matchedActualTotal)
        assertEquals(5000L, planA.additionalActualTotal)
        assertEquals(30000L, planA.comparableEstimateTotal)
        assertEquals(28000L, planA.comparableActualTotal)
        assertEquals(1, planA.comparableCount)
        assertEquals(1, planA.excludedLines.size)

        val recA = ReconciliationLogic.LedgerReconciliation(
            "lr-A", "u1", "basket-1", "rec-A", ReconciliationLogic.STATUS_ACTIVE,
            ReconciliationLogic.SOURCE_CURRENT, planA.sourceRevision, "Toko A", "2026-12-01", 40000L, 1000L
        )
        val allocsA = planA.allocations.mapIndexed { idx, a ->
            ReconciliationLogic.LedgerAllocation(
                "la-$idx", "lr-A", "basket-1", a.basketItem?.id, "rec-A", a.receiptItem.id,
                a.allocationType, a.receiptItem.unit, a.matchedQtyMilli, a.matchedAmount,
                a.additionalQtyMilli, a.additionalAmount, a.basketItem?.estimateUnitPrice, a.comparableEstimateAmount
            )
        }

        val midSummary = ReconciliationLogic.computeBasketFulfillment(
            listOf(berasPlan, tisuPlan),
            listOf(recA),
            allocsA
        )
        assertEquals(FulfillmentState.PARTIAL, midSummary.itemProgress[0].state)
        assertEquals(2000L, midSummary.itemProgress[0].activeMatchedQtyMilli)
        assertEquals(3000L, midSummary.itemProgress[0].remainingQtyMilli)
        assertEquals(FulfillmentState.UNFULFILLED, midSummary.itemProgress[1].state)
        assertEquals(0, midSummary.fulfilledItemCount)
        assertEquals(1, midSummary.partialItemCount)
        assertEquals(1, midSummary.unfulfilledItemCount)
        assertFalse(berasPlan.checked)

        // Second receipt fulfills the remaining 3 kg
        val rB = sampleReceipt("rec-B", merchant = "Toko B", date = "2026-12-02", total = 45000L)
        val linesB = listOf(receiptLine("b1-line", "Beras", 3000L, "kg", 45000L, receiptId = "rec-B"))
        val planBRes = ReconciliationLogic.buildValidatedReconciliationPlan(
            owner = "u1",
            basketId = "basket-1",
            basketArchived = false,
            legacyInfo = ReconciliationLogic.parseLegacyMatches("[]"),
            receipt = rB,
            receiptItems = linesB,
            plannedItems = listOf(berasPlan, tisuPlan),
            existingReconciliations = listOf(recA),
            existingAllocations = allocsA,
            reservedReceiptIds = setOf("rec-A"),
            activeLineIds = setOf("a1", "a2"),
            expectedSourceRevision = ReconciliationLogic.computeReceiptFingerprint(rB, linesB),
            expectedPlanRevision = ReconciliationLogic.computeShoppingPlanFingerprint(
                false, ReconciliationLogic.parseLegacyMatches("[]"), listOf(berasPlan, tisuPlan), listOf(recA), allocsA
            ),
            decisions = listOf(LineDecisionInput("b1-line", DecisionKind.MATCHED, "b1", 3000L))
        )
        assertTrue(planBRes is ValidationResult.Valid)
        val planB = (planBRes as ValidationResult.Valid).plan

        val recB = ReconciliationLogic.LedgerReconciliation(
            "lr-B", "u1", "basket-1", "rec-B", ReconciliationLogic.STATUS_ACTIVE,
            ReconciliationLogic.SOURCE_CURRENT, planB.sourceRevision, "Toko B", "2026-12-02", 45000L, 2000L
        )
        val allocsB = planB.allocations.mapIndexed { idx, a ->
            ReconciliationLogic.LedgerAllocation(
                "lb-$idx", "lr-B", "basket-1", a.basketItem?.id, "rec-B", a.receiptItem.id,
                a.allocationType, a.receiptItem.unit, a.matchedQtyMilli, a.matchedAmount,
                a.additionalQtyMilli, a.additionalAmount, a.basketItem?.estimateUnitPrice, a.comparableEstimateAmount
            )
        }

        val finalSummary = ReconciliationLogic.computeBasketFulfillment(
            listOf(berasPlan, tisuPlan),
            listOf(recA, recB),
            allocsA + allocsB
        )
        assertEquals(FulfillmentState.FULFILLED, finalSummary.itemProgress[0].state)
        assertEquals(5000L, finalSummary.itemProgress[0].activeMatchedQtyMilli)
        assertEquals(0L, finalSummary.itemProgress[0].remainingQtyMilli)
        assertEquals(FulfillmentState.UNFULFILLED, finalSummary.itemProgress[1].state)
        assertEquals(75000L, finalSummary.totalComparableEstimate)
        assertEquals(73000L, finalSummary.totalComparableActual)
    }

    @Test
    fun partialLineAllocationUsesHalfUpAndConservesExactAmount() {
        val matchedAmt = ReconciliationLogic.allocateProportionalAmount(10000L, 3000L, 2000L)
        assertEquals(6667L, matchedAmt)
        val additionalAmt = 10000L - matchedAmt!!
        assertEquals(3333L, additionalAmt)
        assertEquals(10000L, matchedAmt + additionalAmt)

        val r = sampleReceipt(total = 10000L)
        val lines = listOf(receiptLine("l1", "Sabun", 3000L, "pcs", 10000L))
        val plan1 = listOf(planned("b1", "Sabun", 2000L, "pcs", 3500L))
        val planRes = ReconciliationLogic.buildValidatedReconciliationPlan(
            owner = "u1",
            basketId = "basket-1",
            basketArchived = false,
            legacyInfo = ReconciliationLogic.parseLegacyMatches("[]"),
            receipt = r,
            receiptItems = lines,
            plannedItems = plan1,
            existingReconciliations = emptyList(),
            existingAllocations = emptyList(),
            reservedReceiptIds = emptySet(),
            activeLineIds = emptySet(),
            expectedSourceRevision = ReconciliationLogic.computeReceiptFingerprint(r, lines),
            expectedPlanRevision = ReconciliationLogic.computeShoppingPlanFingerprint(
                false, ReconciliationLogic.parseLegacyMatches("[]"), plan1, emptyList(), emptyList()
            ),
            decisions = listOf(LineDecisionInput("l1", DecisionKind.MATCHED, "b1", 2000L))
        )
        assertTrue(planRes is ValidationResult.Valid)
        val plan = (planRes as ValidationResult.Valid).plan
        assertEquals(6667L, plan.matchedActualTotal)
        assertEquals(3333L, plan.additionalActualTotal)
        assertEquals(7000L, plan.comparableEstimateTotal)
    }

    @Test
    fun multipleLinesCanFulfillSinglePlannedItem() {
        val r = sampleReceipt(total = 30000L)
        val lines = listOf(
            receiptLine("l1", "Beras A", 2000L, "kg", 15000L),
            receiptLine("l2", "Beras B", 2000L, "kg", 15000L)
        )
        val planItems = listOf(planned("b1", "Beras", 4000L, "kg", 8000L))
        val res = ReconciliationLogic.buildValidatedReconciliationPlan(
            owner = "u1",
            basketId = "basket-1",
            basketArchived = false,
            legacyInfo = ReconciliationLogic.parseLegacyMatches("[]"),
            receipt = r,
            receiptItems = lines,
            plannedItems = planItems,
            existingReconciliations = emptyList(),
            existingAllocations = emptyList(),
            reservedReceiptIds = emptySet(),
            activeLineIds = emptySet(),
            expectedSourceRevision = ReconciliationLogic.computeReceiptFingerprint(r, lines),
            expectedPlanRevision = ReconciliationLogic.computeShoppingPlanFingerprint(
                false, ReconciliationLogic.parseLegacyMatches("[]"), planItems, emptyList(), emptyList()
            ),
            decisions = listOf(
                LineDecisionInput("l1", DecisionKind.MATCHED, "b1", 2000L),
                LineDecisionInput("l2", DecisionKind.MATCHED, "b1", 2000L)
            )
        )
        assertTrue(res is ValidationResult.Valid)
        val plan = (res as ValidationResult.Valid).plan
        assertEquals(2, plan.matchedCount)
        assertEquals(30000L, plan.matchedActualTotal)
        assertEquals(32000L, plan.comparableEstimateTotal)
    }

    @Test
    fun rejectsUnresolvedOverAllocationIncompatibleUnitsAndReuse() {
        val r = sampleReceipt()
        val lines = listOf(receiptLine("l1", "Gula", 3000L, "kg", 30000L))
        val rev = ReconciliationLogic.computeReceiptFingerprint(r, lines)
        val planItemKg = planned("b1", "Gula", 2000L, "kg", 12000L)
        val planItemGram = planned("b2", "Gula", 2000L, "g", 12000L)
        val planRevKg = ReconciliationLogic.computeShoppingPlanFingerprint(
            false, ReconciliationLogic.parseLegacyMatches("[]"), listOf(planItemKg), emptyList(), emptyList()
        )
        val planRevGram = ReconciliationLogic.computeShoppingPlanFingerprint(
            false, ReconciliationLogic.parseLegacyMatches("[]"), listOf(planItemGram), emptyList(), emptyList()
        )

        // Unresolved
        val unresolved = ReconciliationLogic.buildValidatedReconciliationPlan(
            "u1", "basket-1", false, ReconciliationLogic.parseLegacyMatches("[]"),
            r, lines, listOf(planItemKg), emptyList(), emptyList(), emptySet(), emptySet(), rev, planRevKg,
            listOf(LineDecisionInput("l1", DecisionKind.UNRESOLVED, null, 0L))
        )
        assertEquals(ValidationErrorCode.UNRESOLVED_LINE, (unresolved as ValidationResult.Invalid).code)

        // Incompatible unit (no kg -> g auto-conversion)
        val unitMismatch = ReconciliationLogic.buildValidatedReconciliationPlan(
            "u1", "basket-1", false, ReconciliationLogic.parseLegacyMatches("[]"),
            r, lines, listOf(planItemGram), emptyList(), emptyList(), emptySet(), emptySet(), rev, planRevGram,
            listOf(LineDecisionInput("l1", DecisionKind.MATCHED, "b2", 2000L))
        )
        assertEquals(ValidationErrorCode.UNIT_INCOMPATIBLE, (unitMismatch as ValidationResult.Invalid).code)

        // Over-allocation (3 kg > 2 kg plan)
        val overAlloc = ReconciliationLogic.buildValidatedReconciliationPlan(
            "u1", "basket-1", false, ReconciliationLogic.parseLegacyMatches("[]"),
            r, lines, listOf(planItemKg), emptyList(), emptyList(), emptySet(), emptySet(), rev, planRevKg,
            listOf(LineDecisionInput("l1", DecisionKind.MATCHED, "b1", 3000L))
        )
        assertEquals(ValidationErrorCode.OVER_ALLOCATION, (overAlloc as ValidationResult.Invalid).code)

        // Already reconciled receipt
        val reusedReceipt = ReconciliationLogic.buildValidatedReconciliationPlan(
            "u1", "basket-1", false, ReconciliationLogic.parseLegacyMatches("[]"),
            r, lines, listOf(planItemKg), emptyList(), emptyList(), setOf("rec-1"), emptySet(), rev, planRevKg,
            listOf(LineDecisionInput("l1", DecisionKind.MATCHED, "b1", 2000L))
        )
        assertEquals(ValidationErrorCode.RECEIPT_ALREADY_RECONCILED, (reusedReceipt as ValidationResult.Invalid).code)

        // Stale source revision
        val staleRev = ReconciliationLogic.buildValidatedReconciliationPlan(
            "u1", "basket-1", false, ReconciliationLogic.parseLegacyMatches("[]"),
            r, lines, listOf(planItemKg), emptyList(), emptyList(), emptySet(), emptySet(), "old-rev", planRevKg,
            listOf(LineDecisionInput("l1", DecisionKind.MATCHED, "b1", 2000L))
        )
        assertEquals(ValidationErrorCode.STALE_SOURCE_REVISION, (staleRev as ValidationResult.Invalid).code)

        // Stale plan revision
        val stalePlan = ReconciliationLogic.buildValidatedReconciliationPlan(
            "u1", "basket-1", false, ReconciliationLogic.parseLegacyMatches("[]"),
            r, lines, listOf(planItemKg), emptyList(), emptyList(), emptySet(), emptySet(), rev, "old-plan-rev",
            listOf(LineDecisionInput("l1", DecisionKind.MATCHED, "b1", 2000L))
        )
        assertEquals(ValidationErrorCode.STALE_PLAN_REVISION, (stalePlan as ValidationResult.Invalid).code)
    }

    @Test
    fun unknownEstimateExcludedWhileExplicitZeroEstimateIncluded() {
        val r = sampleReceipt(total = 20000L)
        val lines = listOf(
            receiptLine("l1", "Barang Gratis", 1000L, "pcs", 0L),
            receiptLine("l2", "Barang Tanpa Est", 1000L, "pcs", 20000L)
        )
        val planItems = listOf(
            planned("b1", "Barang Gratis", 1000L, "pcs", 0L),
            planned("b2", "Barang Tanpa Est", 1000L, "pcs", null)
        )
        val planRes = ReconciliationLogic.buildValidatedReconciliationPlan(
            owner = "u1",
            basketId = "basket-1",
            basketArchived = false,
            legacyInfo = ReconciliationLogic.parseLegacyMatches("[]"),
            receipt = r,
            receiptItems = lines,
            plannedItems = planItems,
            existingReconciliations = emptyList(),
            existingAllocations = emptyList(),
            reservedReceiptIds = emptySet(),
            activeLineIds = emptySet(),
            expectedSourceRevision = ReconciliationLogic.computeReceiptFingerprint(r, lines),
            expectedPlanRevision = ReconciliationLogic.computeShoppingPlanFingerprint(
                false, ReconciliationLogic.parseLegacyMatches("[]"), planItems, emptyList(), emptyList()
            ),
            decisions = listOf(
                LineDecisionInput("l1", DecisionKind.MATCHED, "b1", 1000L),
                LineDecisionInput("l2", DecisionKind.MATCHED, "b2", 1000L)
            )
        )
        assertTrue(planRes is ValidationResult.Valid)
        val plan = (planRes as ValidationResult.Valid).plan
        assertEquals(20000L, plan.matchedActualTotal)
        assertEquals(1, plan.comparableCount)
        assertEquals(0L, plan.comparableEstimateTotal)
        assertEquals(0L, plan.comparableActualTotal)
        assertEquals(0L, plan.allocations[0].comparableEstimateAmount)
        assertNull(plan.allocations[1].comparableEstimateAmount)
    }

    @Test
    fun conservativeSuggestionRefusesConflictingSizesAndTies() {
        val line500ml = receiptLine("l1", "Susu UHT 500ml", 1000L, "btl", 12000L)
        val p1 = planned("b1", "Susu UHT 1L", 1000L, "btl", 20000L)
        val summary = ReconciliationLogic.computeBasketFulfillment(listOf(p1), emptyList(), emptyList())
        val noCrossSize = ReconciliationLogic.suggestCandidateForLine(
            line500ml,
            summary.itemProgress,
            mapOf("b1" to 1000L)
        )
        assertNull(noCrossSize.basketItemId)

        // Ambiguous tie
        val pTie1 = planned("t1", "Susu UHT", 1000L, "pcs", 10000L)
        val pTie2 = planned("t2", "Susu UHT", 1000L, "pcs", 10000L)
        val tieSummary = ReconciliationLogic.computeBasketFulfillment(listOf(pTie1, pTie2), emptyList(), emptyList())
        val tieSuggestion = ReconciliationLogic.suggestCandidateForLine(
            receiptLine("l2", "Susu UHT", 1000L, "pcs", 10000L),
            tieSummary.itemProgress,
            mapOf("t1" to 1000L, "t2" to 1000L)
        )
        assertNull(tieSuggestion.basketItemId)
    }

    @Test
    fun legacyMatchesParsedConservativelyAndMalformedBlocked() {
        val validLegacy = ReconciliationLogic.parseLegacyMatches(
            """[{"receipt":"rec-old","merchant":"Toko Lama","count":2,"actual":25000,"summary":"ok"}]"""
        )
        assertTrue(validLegacy.hasLegacyHistory)
        assertFalse(validLegacy.isMalformed)
        assertTrue("rec-old" in validLegacy.reservedReceiptIds)

        val malformed = ReconciliationLogic.parseLegacyMatches("{bad json")
        assertTrue(malformed.hasLegacyHistory)
        assertTrue(malformed.isMalformed)

        val r = sampleReceipt()
        val lines = listOf(receiptLine("l1", "Beras", 1000L, "kg", 15000L))
        val planItems = listOf(planned("b1", "Beras", 1000L, "kg", 15000L))
        val blocked = ReconciliationLogic.buildValidatedReconciliationPlan(
            "u1", "basket-1", false, validLegacy,
            r, lines, planItems,
            emptyList(), emptyList(), emptySet(), emptySet(),
            ReconciliationLogic.computeReceiptFingerprint(r, lines),
            ReconciliationLogic.computeShoppingPlanFingerprint(false, validLegacy, planItems, emptyList(), emptyList()),
            listOf(LineDecisionInput("l1", DecisionKind.MATCHED, "b1", 1000L))
        )
        assertEquals(ValidationErrorCode.LEGACY_BASKET_UNSUPPORTED, (blocked as ValidationResult.Invalid).code)

        val cleanLegacy = ReconciliationLogic.parseLegacyMatches("[]")
        val blockedUncertainOther = ReconciliationLogic.buildValidatedReconciliationPlan(
            "u1", "basket-1", false, cleanLegacy,
            r, lines, planItems,
            emptyList(), emptyList(), emptySet(), emptySet(),
            ReconciliationLogic.computeReceiptFingerprint(r, lines),
            ReconciliationLogic.computeShoppingPlanFingerprint(false, cleanLegacy, planItems, emptyList(), emptyList()),
            listOf(LineDecisionInput("l1", DecisionKind.MATCHED, "b1", 1000L)),
            hasUncertainLegacyReservations = true
        )
        assertEquals(ValidationErrorCode.LEGACY_HISTORY_UNCERTAIN, (blockedUncertainOther as ValidationResult.Invalid).code)
    }

    @Test
    fun fingerprintChangesWhenReceiptEditedAndOverflowGuarded() {
        val r = sampleReceipt()
        val l1 = listOf(receiptLine("id-a", "Beras", 2000L, "kg", 30000L))
        val l2 = listOf(receiptLine("id-b", "Beras", 2000L, "kg", 30000L))
        val lEdited = listOf(receiptLine("id-b", "Beras", 2000L, "kg", 32000L))

        // Same content with new generated line ID -> same fingerprint
        assertEquals(
            ReconciliationLogic.computeReceiptFingerprint(r, l1),
            ReconciliationLogic.computeReceiptFingerprint(r, l2)
        )
        // Modified price -> different fingerprint
        assertNotEquals(
            ReconciliationLogic.computeReceiptFingerprint(r, l1),
            ReconciliationLogic.computeReceiptFingerprint(r, lEdited)
        )

        // Overflow guard
        val overflowLine = receiptLine("ov", "Barang Mahal", 2000L, "pcs", ReceiptLogic.MAX_MONEY)
        val overflowPlan = planned("bo", "Barang Mahal", 2000L, "pcs", ReceiptLogic.MAX_MONEY)
        val ovRes = ReconciliationLogic.buildValidatedReconciliationPlan(
            "u1", "basket-1", false, ReconciliationLogic.parseLegacyMatches("[]"),
            r, listOf(overflowLine), listOf(overflowPlan), emptyList(), emptyList(), emptySet(), emptySet(),
            ReconciliationLogic.computeReceiptFingerprint(r, listOf(overflowLine)),
            ReconciliationLogic.computeShoppingPlanFingerprint(
                false, ReconciliationLogic.parseLegacyMatches("[]"), listOf(overflowPlan), emptyList(), emptyList()
            ),
            listOf(LineDecisionInput("ov", DecisionKind.MATCHED, "bo", 2000L))
        )
        assertEquals(ValidationErrorCode.ARITHMETIC_OVERFLOW, (ovRes as ValidationResult.Invalid).code)
    }

    @Test
    fun shoppingPlanFingerprintIgnoresChecklistToggleAndDetectsPlanChanges() {
        val noLegacy = ReconciliationLogic.parseLegacyMatches("[]")
        val base = planned("b1", "Beras", 3000L, "kg", 15000L, checked = false)
        val baseFp = ReconciliationLogic.computeShoppingPlanFingerprint(false, noLegacy, listOf(base), emptyList(), emptyList())

        // Checklist-only change -> identical fingerprint
        val checkedCopy = base.copy(checked = true)
        assertEquals(
            baseFp,
            ReconciliationLogic.computeShoppingPlanFingerprint(false, noLegacy, listOf(checkedCopy), emptyList(), emptyList())
        )

        // Estimate null vs 0 vs changed -> different fingerprint
        assertNotEquals(
            baseFp,
            ReconciliationLogic.computeShoppingPlanFingerprint(false, noLegacy, listOf(base.copy(estimateUnitPrice = 0L)), emptyList(), emptyList())
        )
        assertNotEquals(
            baseFp,
            ReconciliationLogic.computeShoppingPlanFingerprint(false, noLegacy, listOf(base.copy(estimateUnitPrice = null)), emptyList(), emptyList())
        )
        assertNotEquals(
            baseFp,
            ReconciliationLogic.computeShoppingPlanFingerprint(false, noLegacy, listOf(base.copy(estimateSource = "Historis")), emptyList(), emptyList())
        )
        // Quantity / identity / unit -> different fingerprint
        assertNotEquals(
            baseFp,
            ReconciliationLogic.computeShoppingPlanFingerprint(false, noLegacy, listOf(base.copy(quantityMilli = 4000L)), emptyList(), emptyList())
        )
        assertNotEquals(
            baseFp,
            ReconciliationLogic.computeShoppingPlanFingerprint(false, noLegacy, listOf(base.copy(name = "Gula")), emptyList(), emptyList())
        )
        assertNotEquals(
            baseFp,
            ReconciliationLogic.computeShoppingPlanFingerprint(false, noLegacy, listOf(base.copy(unit = "pcs")), emptyList(), emptyList())
        )

        // Active / stale reservation state -> different fingerprint
        val activeRec = ReconciliationLogic.LedgerReconciliation(
            "lr1", "u1", "basket-1", "rec-0", ReconciliationLogic.STATUS_ACTIVE,
            ReconciliationLogic.SOURCE_CURRENT, "rev0", "Toko", "2026-12-01", 15000L, 1000L
        )
        val activeAlloc = ReconciliationLogic.LedgerAllocation(
            "la1", "lr1", "basket-1", "b1", "rec-0", "ri0",
            ReconciliationLogic.ALLOC_MATCHED, "kg", 1000L, 15000L, 0L, 0L, 15000L, 15000L
        )
        assertNotEquals(
            baseFp,
            ReconciliationLogic.computeShoppingPlanFingerprint(false, noLegacy, listOf(base), listOf(activeRec), listOf(activeAlloc))
        )
    }

    @Test
    fun staleAndUndoneStatesUpdateFulfillmentAndAvailability() {
        val item = planned("b1", "Beras", 5000L, "kg", 15000L)
        val staleRec = ReconciliationLogic.LedgerReconciliation(
            "lr-s", "u1", "basket-1", "rec-1", ReconciliationLogic.STATUS_STALE,
            ReconciliationLogic.SOURCE_DELETED, "rev", "Toko", "2026-12-01", 30000L, 1000L
        )
        val staleAlloc = ReconciliationLogic.LedgerAllocation(
            "la-s", "lr-s", "basket-1", "b1", "rec-1", "ri-1",
            ReconciliationLogic.ALLOC_MATCHED, "kg", 2000L, 30000L, 0L, 0L, 15000L, 30000L
        )
        val staleSummary = ReconciliationLogic.computeBasketFulfillment(listOf(item), listOf(staleRec), listOf(staleAlloc))
        assertTrue(staleSummary.hasStaleReconciliations)
        assertEquals(FulfillmentState.NEEDS_REVIEW, staleSummary.itemProgress[0].state)
        assertEquals(0L, staleSummary.itemProgress[0].activeMatchedQtyMilli)
        assertEquals(2000L, staleSummary.itemProgress[0].staleReservedQtyMilli)
        assertEquals(3000L, staleSummary.itemProgress[0].availableForNewAllocationMilli)

        val undoneRec = staleRec.copy(status = ReconciliationLogic.STATUS_UNDONE)
        val undoneSummary = ReconciliationLogic.computeBasketFulfillment(listOf(item), listOf(undoneRec), listOf(staleAlloc))
        assertFalse(undoneSummary.hasStaleReconciliations)
        assertEquals(FulfillmentState.UNFULFILLED, undoneSummary.itemProgress[0].state)
        assertEquals(5000L, undoneSummary.itemProgress[0].availableForNewAllocationMilli)
    }

    @Test
    fun manualSelectionRejectsIncompatiblePackageSizesWithSamePcsUnitAndAllowsUnspecifiedSize() {
        val r = sampleReceipt(total = 36000L)
        val line1L = receiptLine("l1", "Susu UHT 1L", 1000L, "pcs", 18000L)
        val lineGeneric = receiptLine("l2", "Susu UHT", 1000L, "pcs", 18000L)
        val plan250ml = planned("b1", "Susu UHT 250ml", 1000L, "pcs", 6000L)
        val plan1L = planned("b2", "Susu UHT 1L", 1000L, "pcs", 18000L)
        val noLegacy = ReconciliationLogic.parseLegacyMatches("[]")

        val receiptLines = listOf(line1L, lineGeneric)
        val rev = ReconciliationLogic.computeReceiptFingerprint(r, receiptLines)

        // Both units are "pcs", but 1L != 250ml -> must be rejected manually too
        val planListConflict = listOf(plan250ml)
        val planRevConflict = ReconciliationLogic.computeShoppingPlanFingerprint(false, noLegacy, planListConflict, emptyList(), emptyList())
        val mismatchRes = ReconciliationLogic.buildValidatedReconciliationPlan(
            "u1", "basket-1", false, noLegacy,
            r, listOf(line1L), planListConflict, emptyList(), emptyList(), emptySet(), emptySet(),
            ReconciliationLogic.computeReceiptFingerprint(r, listOf(line1L)), planRevConflict,
            listOf(LineDecisionInput("l1", DecisionKind.MATCHED, "b1", 1000L))
        )
        assertTrue(mismatchRes is ValidationResult.Invalid)
        assertEquals(ValidationErrorCode.PACKAGE_SIZE_INCOMPATIBLE, (mismatchRes as ValidationResult.Invalid).code)

        // Unspecified size on one side ("Susu UHT" pcs -> "Susu UHT 1L" pcs) remains manually selectable
        val planListMatch = listOf(plan1L)
        val planRevMatch = ReconciliationLogic.computeShoppingPlanFingerprint(false, noLegacy, planListMatch, emptyList(), emptyList())
        val validRes = ReconciliationLogic.buildValidatedReconciliationPlan(
            "u1", "basket-1", false, noLegacy,
            r, receiptLines, planListMatch, emptyList(), emptyList(), emptySet(), emptySet(),
            rev, planRevMatch,
            listOf(
                LineDecisionInput("l1", DecisionKind.ADDITIONAL, null, 0L),
                LineDecisionInput("l2", DecisionKind.MATCHED, "b2", 1000L)
            )
        )
        assertTrue(validRes is ValidationResult.Valid)
    }
}
