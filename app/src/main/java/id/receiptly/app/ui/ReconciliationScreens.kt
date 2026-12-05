package id.receiptly.app.ui

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import id.receiptly.app.R
import id.receiptly.app.data.Basket
import id.receiptly.app.data.BasketItem
import id.receiptly.app.data.Receipt
import id.receiptly.app.data.ReceiptItem
import id.receiptly.app.data.ReconciliationConflictException
import id.receiptly.app.data.Workspace
import id.receiptly.app.data.toDomain
import id.receiptly.app.data.toPlannedSource
import id.receiptly.app.domain.ReceiptLogic
import id.receiptly.app.domain.ReconciliationLogic
import id.receiptly.app.domain.ShoppingLogic
import id.receiptly.app.ui.ReceiptlyUi.addTo
import id.receiptly.app.ui.ReceiptlyUi.color
import id.receiptly.app.ui.ReceiptlyUi.column
import id.receiptly.app.ui.ReceiptlyUi.dividerLine
import id.receiptly.app.ui.ReceiptlyUi.dp
import id.receiptly.app.ui.ReceiptlyUi.eyebrowText
import id.receiptly.app.ui.ReceiptlyUi.formField
import id.receiptly.app.ui.ReceiptlyUi.horizontal
import id.receiptly.app.ui.ReceiptlyUi.labelText
import id.receiptly.app.ui.ReceiptlyUi.outlinedButton
import id.receiptly.app.ui.ReceiptlyUi.pillBadge
import id.receiptly.app.ui.ReceiptlyUi.primaryButton
import id.receiptly.app.ui.ReceiptlyUi.secondaryButton
import id.receiptly.app.ui.ReceiptlyUi.sectionHeading
import id.receiptly.app.ui.ReceiptlyUi.statusBanner
import id.receiptly.app.ui.ReceiptlyUi.surfaceCard
import id.receiptly.app.ui.ReceiptlyUi.tappableCard
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger

data class MatchLineDraft(
    val receiptItemId: String,
    var decisionKind: ReconciliationLogic.DecisionKind,
    var targetBasketItemId: String?,
    var qtyText: String,
    var isSuggested: Boolean
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("receiptItemId", receiptItemId)
        put("decisionKind", decisionKind.name)
        put("targetBasketItemId", targetBasketItemId.orEmpty())
        put("qtyText", qtyText)
        put("isSuggested", isSuggested)
    }

    companion object {
        fun fromJson(obj: JSONObject?): MatchLineDraft? {
            if (obj == null) return null
            val itemId = obj.optString("receiptItemId")
            if (itemId.isBlank()) return null
            val kind = runCatching {
                ReconciliationLogic.DecisionKind.valueOf(obj.optString("decisionKind"))
            }.getOrDefault(ReconciliationLogic.DecisionKind.UNRESOLVED)
            return MatchLineDraft(
                receiptItemId = itemId,
                decisionKind = kind,
                targetBasketItemId = obj.optString("targetBasketItemId").takeIf { it.isNotBlank() },
                qtyText = obj.optString("qtyText"),
                isSuggested = obj.optBoolean("isSuggested", false)
            )
        }
    }
}

class ReconciliationCoordinator(
    private val activity: AppCompatActivity,
    private val dataProvider: () -> Workspace.Data?,
    private val ownerProvider: () -> String?,
    private val isBusy: () -> Boolean,
    private val frameProvider: (title: String, subtitle: String, subpage: Boolean, onBack: (() -> Unit)?) -> LinearLayout,
    private val workAction: (action: (Workspace) -> Any, onSuccess: () -> Unit, onFailure: (Throwable) -> Unit) -> Unit,
    private val setPage: (String) -> Unit,
    private val openBasketDetail: (String) -> Unit,
    private val openReceiptDetail: (String) -> Unit,
    private val openReactivateBasket: (Basket) -> Unit,
    private val formatMoney: (Long) -> String,
    private val showMessage: (String) -> Unit
) {
    private var activeBasketId: String? = null
    private var activeReceiptId: String? = null
    private var origin: String = "basket"
    private var expectedSourceRevision: String = ""
    private var expectedPlanRevision: String = ""
    private var dirty: Boolean = false
    private val lineDrafts: MutableMap<String, MatchLineDraft> = linkedMapOf()
    private var flushCurrentInputs: (() -> Unit)? = null

    fun clearDraft() {
        activeBasketId = null
        activeReceiptId = null
        origin = "basket"
        expectedSourceRevision = ""
        expectedPlanRevision = ""
        dirty = false
        lineDrafts.clear()
        flushCurrentInputs = null
    }

    fun saveInstanceState(out: Bundle, currentPage: String) {
        val owner = ownerProvider() ?: return
        if (currentPage != "match") return
        val basketId = activeBasketId ?: return
        val receiptId = activeReceiptId ?: return
        flushCurrentInputs?.invoke()
        val json = JSONObject().apply {
            put("owner", owner)
            put("basketId", basketId)
            put("receiptId", receiptId)
            put("origin", origin)
            put("expectedSourceRevision", expectedSourceRevision)
            put("expectedPlanRevision", expectedPlanRevision)
            put("dirty", dirty)
            put("lines", JSONArray().apply {
                lineDrafts.values.forEach { put(it.toJson()) }
            })
        }.toString()
        out.putString("matchStateJson", json)
    }

    fun restoreState(rawJson: String): Boolean {
        val owner = ownerProvider() ?: return false
        val d = dataProvider() ?: return false
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return false
        if (obj.optString("owner") != owner) return false
        val basketId = obj.optString("basketId").takeIf { it.isNotBlank() } ?: return false
        val receiptId = obj.optString("receiptId").takeIf { it.isNotBlank() } ?: return false
        if (d.baskets.none { it.id == basketId } || d.receipts.none { it.id == receiptId }) return false

        activeBasketId = basketId
        activeReceiptId = receiptId
        origin = obj.optString("origin", "basket")
        expectedSourceRevision = obj.optString("expectedSourceRevision")
        expectedPlanRevision = obj.optString("expectedPlanRevision")
        dirty = obj.optBoolean("dirty", false)
        lineDrafts.clear()
        val arr = obj.optJSONArray("lines") ?: JSONArray()
        for (i in 0 until arr.length()) {
            MatchLineDraft.fromJson(arr.optJSONObject(i))?.let { lineDrafts[it.receiptItemId] = it }
        }
        renderMatchScreen()
        return true
    }

    private fun reservedReceiptIds(d: Workspace.Data): Set<String> {
        val reserved = mutableSetOf<String>()
        d.baskets.forEach { b ->
            reserved.addAll(ReconciliationLogic.parseLegacyMatches(b.matches).reservedReceiptIds)
        }
        d.reconciliations.filter {
            it.status == ReconciliationLogic.STATUS_ACTIVE || it.status == ReconciliationLogic.STATUS_STALE
        }.forEach { reserved.add(it.receiptId) }
        return reserved
    }

    private fun hasUncertainLegacyReservations(d: Workspace.Data, excludeBasketId: String? = null): Boolean {
        return d.baskets.any { b ->
            b.id != excludeBasketId && ReconciliationLogic.parseLegacyMatches(b.matches).isMalformed
        }
    }

    private fun eligibleLineCountForReceipt(d: Workspace.Data, receiptId: String): Int {
        return d.items[receiptId].orEmpty().count { item ->
            ReconciliationLogic.inspectReceiptLine(item.toLineSource()).eligible
        }
    }

    fun openReceiptPickerForBasket(basket: Basket) {
        val d = dataProvider() ?: return
        val items = d.basketItems[basket.id].orEmpty()
        if (basket.archived) {
            MaterialAlertDialogBuilder(activity)
                .setTitle(activity.getString(R.string.shopping_status_archived))
                .setMessage(activity.getString(R.string.shopping_archived_reactivate_needed))
                .setNegativeButton(activity.getString(R.string.ui_text_183), null)
                .setPositiveButton(activity.getString(R.string.shopping_item_reactivate_btn)) { _, _ ->
                    openReactivateBasket(basket)
                }
                .show()
            return
        }
        if (items.isEmpty()) {
            showMessage(activity.getString(R.string.ui_text_63))
            return
        }
        val legacyInfo = ReconciliationLogic.parseLegacyMatches(basket.matches)
        if (legacyInfo.hasLegacyHistory || legacyInfo.isMalformed) {
            showMessage(activity.getString(R.string.match_err_legacy_basket))
            return
        }
        if (hasUncertainLegacyReservations(d, basket.id)) {
            showMessage(activity.getString(R.string.match_err_legacy_uncertain))
            return
        }
        if (d.receipts.isEmpty()) {
            showMessage(activity.getString(R.string.ui_text_91))
            return
        }

        val reserved = reservedReceiptIds(d)
        val sortedReceipts = d.receipts.sortedWith(compareByDescending<Receipt> { it.date }.thenByDescending { it.created })
        val eligibleFlags = sortedReceipts.map { r ->
            val count = eligibleLineCountForReceipt(d, r.id)
            val isUsed = r.id in reserved
            Triple(r, !isUsed && count > 0, count)
        }
        if (eligibleFlags.none { it.second }) {
            showMessage(activity.getString(R.string.match_pick_receipt_empty_eligible))
            return
        }

        val labels = eligibleFlags.map { (r, ok, count) ->
            when {
                ok -> activity.getString(
                    R.string.match_pick_receipt_row_eligible,
                    r.merchant,
                    r.date,
                    formatMoney(r.total),
                    count
                )
                r.id in reserved -> activity.getString(R.string.match_pick_receipt_row_used, r.merchant, r.date)
                else -> activity.getString(R.string.match_pick_receipt_row_unverified, r.merchant, r.date)
            }
        }.toTypedArray()

        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.ui_text_90))
            .setItems(labels) { _, idx ->
                val (receipt, ok, _) = eligibleFlags[idx]
                when {
                    ok -> startMatch(basket.id, receipt.id, origin = "basket")
                    receipt.id in reserved -> showMessage(activity.getString(R.string.match_err_already_reconciled))
                    else -> showMessage(activity.getString(R.string.match_err_no_eligible_receipt))
                }
            }
            .setNegativeButton(activity.getString(R.string.ui_text_183), null)
            .show()
    }

    fun openBasketPickerForReceipt(receipt: Receipt) {
        val d = dataProvider() ?: return
        val reserved = reservedReceiptIds(d)
        if (receipt.id in reserved) {
            showMessage(activity.getString(R.string.match_err_already_reconciled))
            return
        }
        val eligibleCount = eligibleLineCountForReceipt(d, receipt.id)
        if (eligibleCount == 0) {
            showMessage(activity.getString(R.string.match_err_no_eligible_receipt))
            return
        }
        if (d.baskets.isEmpty()) {
            showMessage(activity.getString(R.string.ui_text_65))
            return
        }

        val entries = d.baskets.map { b ->
            val items = d.basketItems[b.id].orEmpty()
            val legacy = ReconciliationLogic.parseLegacyMatches(b.matches)
            val eligible = !b.archived && items.isNotEmpty() && !legacy.hasLegacyHistory && !legacy.isMalformed
            Pair(b, eligible)
        }
        if (entries.none { it.second }) {
            showMessage(activity.getString(R.string.match_pick_basket_unavailable))
            return
        }

        val labels = entries.map { (b, ok) ->
            val items = d.basketItems[b.id].orEmpty()
            val legacy = ReconciliationLogic.parseLegacyMatches(b.matches)
            when {
                ok -> activity.getString(R.string.match_pick_basket_row_eligible, b.name, items.size)
                b.archived -> activity.getString(R.string.match_pick_basket_row_archived, b.name)
                legacy.hasLegacyHistory || legacy.isMalformed -> activity.getString(R.string.match_pick_basket_row_legacy, b.name)
                else -> activity.getString(R.string.match_pick_basket_row_empty, b.name)
            }
        }.toTypedArray()

        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.ui_text_64))
            .setItems(labels) { _, idx ->
                val (b, ok) = entries[idx]
                val items = d.basketItems[b.id].orEmpty()
                val legacy = ReconciliationLogic.parseLegacyMatches(b.matches)
                when {
                    ok -> startMatch(b.id, receipt.id, origin = "receipt")
                    b.archived -> showMessage(activity.getString(R.string.match_err_archived_basket))
                    legacy.hasLegacyHistory || legacy.isMalformed -> showMessage(activity.getString(R.string.match_err_legacy_basket))
                    items.isEmpty() -> showMessage(activity.getString(R.string.ui_text_63))
                }
            }
            .setNegativeButton(activity.getString(R.string.ui_text_183), null)
            .show()
    }

    fun startMatch(basketId: String, receiptId: String, origin: String) {
        val d = dataProvider() ?: return
        val basket = d.baskets.find { it.id == basketId } ?: return
        val receipt = d.receipts.find { it.id == receiptId } ?: return
        val planned = d.basketItems[basket.id].orEmpty()
        val receiptItems = d.items[receipt.id].orEmpty()
        val reserved = reservedReceiptIds(d)

        if (basket.archived) {
            showMessage(activity.getString(R.string.match_err_archived_basket))
            return
        }
        val legacyInfo = ReconciliationLogic.parseLegacyMatches(basket.matches)
        if (legacyInfo.hasLegacyHistory || legacyInfo.isMalformed) {
            showMessage(activity.getString(R.string.match_err_legacy_basket))
            return
        }
        if (hasUncertainLegacyReservations(d, basket.id)) {
            showMessage(activity.getString(R.string.match_err_legacy_uncertain))
            return
        }
        if (planned.isEmpty()) {
            showMessage(activity.getString(R.string.ui_text_63))
            return
        }
        if (receipt.id in reserved) {
            showMessage(activity.getString(R.string.match_err_already_reconciled))
            return
        }

        val inspected = receiptItems.map { ReconciliationLogic.inspectReceiptLine(it.toLineSource()) }
        val eligibleLines = inspected.filter { it.eligible }.map { it.line }
        if (eligibleLines.isEmpty()) {
            showMessage(activity.getString(R.string.match_err_no_eligible_receipt))
            return
        }

        val basketRecs = d.reconciliations.filter { it.basketId == basket.id }.map { it.toDomain() }
        val basketAllocs = d.reconciliationAllocations.filter { it.basketId == basket.id }.map { it.toDomain() }
        val fulfillment = ReconciliationLogic.computeBasketFulfillment(
            planned.map { it.toPlannedSource() },
            basketRecs,
            basketAllocs
        )

        val runningRemaining = fulfillment.itemProgress.associate {
            it.item.id to it.availableForNewAllocationMilli
        }.toMutableMap()

        activeBasketId = basket.id
        activeReceiptId = receipt.id
        this.origin = origin
        expectedSourceRevision = ReconciliationLogic.computeReceiptFingerprint(
            receipt.toReceiptSource(),
            receiptItems.map { it.toLineSource() }
        )
        expectedPlanRevision = ReconciliationLogic.computeShoppingPlanFingerprint(
            basketArchived = basket.archived,
            legacyInfo = legacyInfo,
            plannedItems = planned.map { it.toPlannedSource() },
            reconciliations = basketRecs,
            allocations = basketAllocs
        )
        dirty = false
        lineDrafts.clear()

        for (line in eligibleLines) {
            val suggestion = ReconciliationLogic.suggestCandidateForLine(
                line = line,
                plannedProgress = fulfillment.itemProgress,
                reservedPlannedRemainingMilli = runningRemaining
            )
            if (suggestion.basketItemId != null && suggestion.suggestedQtyMilli > 0L) {
                runningRemaining[suggestion.basketItemId] =
                    (runningRemaining[suggestion.basketItemId] ?: 0L) - suggestion.suggestedQtyMilli
                lineDrafts[line.id] = MatchLineDraft(
                    receiptItemId = line.id,
                    decisionKind = ReconciliationLogic.DecisionKind.MATCHED,
                    targetBasketItemId = suggestion.basketItemId,
                    qtyText = ShoppingLogic.formatQuantity(suggestion.suggestedQtyMilli),
                    isSuggested = true
                )
            } else {
                lineDrafts[line.id] = MatchLineDraft(
                    receiptItemId = line.id,
                    decisionKind = ReconciliationLogic.DecisionKind.UNRESOLVED,
                    targetBasketItemId = null,
                    qtyText = "",
                    isSuggested = false
                )
            }
        }
        renderMatchScreen()
    }

    fun handleBack() {
        flushCurrentInputs?.invoke()
        val exit: () -> Unit = {
            val bId = activeBasketId
            val rId = activeReceiptId
            val backOrigin = origin
            clearDraft()
            if (backOrigin == "receipt" && rId != null && dataProvider()?.receipts?.any { it.id == rId } == true) {
                openReceiptDetail(rId)
            } else if (bId != null && dataProvider()?.baskets?.any { it.id == bId } == true) {
                openBasketDetail(bId)
            }
        }
        if (!dirty) {
            exit()
        } else {
            MaterialAlertDialogBuilder(activity)
                .setTitle(activity.getString(R.string.ui_text_181))
                .setMessage(activity.getString(R.string.ui_text_180))
                .setNegativeButton(activity.getString(R.string.ui_text_179), null)
                .setPositiveButton(activity.getString(R.string.ui_text_178)) { _, _ -> exit() }
                .show()
        }
    }

    private fun renderMatchScreen() {
        val d = dataProvider() ?: return
        val basket = activeBasketId?.let { id -> d.baskets.find { it.id == id } } ?: return
        val receipt = activeReceiptId?.let { id -> d.receipts.find { it.id == id } } ?: return
        val planned = d.basketItems[basket.id].orEmpty()
        val receiptItems = d.items[receipt.id].orEmpty()
        val reserved = reservedReceiptIds(d)

        val legacyInfo = ReconciliationLogic.parseLegacyMatches(basket.matches)
        val basketRecs = d.reconciliations.filter { it.basketId == basket.id }.map { it.toDomain() }
        val basketAllocs = d.reconciliationAllocations.filter { it.basketId == basket.id }.map { it.toDomain() }

        val currentFingerprint = ReconciliationLogic.computeReceiptFingerprint(
            receipt.toReceiptSource(),
            receiptItems.map { it.toLineSource() }
        )
        val currentPlanFingerprint = ReconciliationLogic.computeShoppingPlanFingerprint(
            basketArchived = basket.archived,
            legacyInfo = legacyInfo,
            plannedItems = planned.map { it.toPlannedSource() },
            reconciliations = basketRecs,
            allocations = basketAllocs
        )
        val isStaleSource = currentFingerprint != expectedSourceRevision
        val isStalePlan = currentPlanFingerprint != expectedPlanRevision
        val isAlreadyUsed = receipt.id in reserved
        val isArchived = basket.archived
        val hasUncertainLegacy = hasUncertainLegacyReservations(d, basket.id)

        val inspected = receiptItems.map { ReconciliationLogic.inspectReceiptLine(it.toLineSource()) }
        val eligibleLines = inspected.filter { it.eligible }.map { it.line }
        val excludedLines = inspected.filter { !it.eligible }

        val fulfillment = ReconciliationLogic.computeBasketFulfillment(
            planned.map { it.toPlannedSource() },
            basketRecs,
            basketAllocs
        )
        val progressById = fulfillment.itemProgress.associateBy { it.item.id }

        // Ensure lineDrafts covers all current eligible lines cleanly (on restore)
        eligibleLines.forEach { line ->
            if (line.id !in lineDrafts) {
                lineDrafts[line.id] = MatchLineDraft(
                    receiptItemId = line.id,
                    decisionKind = ReconciliationLogic.DecisionKind.UNRESOLVED,
                    targetBasketItemId = null,
                    qtyText = "",
                    isSuggested = false
                )
            } else {
                val existingDraft = lineDrafts[line.id]!!
                if (existingDraft.targetBasketItemId != null && existingDraft.targetBasketItemId !in progressById) {
                    existingDraft.decisionKind = ReconciliationLogic.DecisionKind.UNRESOLVED
                    existingDraft.targetBasketItemId = null
                    existingDraft.qtyText = ""
                    existingDraft.isSuggested = false
                }
            }
        }

        setPage("match")
        val b = frameProvider(
            activity.getString(R.string.match_title),
            activity.getString(R.string.match_subtitle, basket.name),
            true
        ) {
            handleBack()
        }

        if (isStaleSource) {
            activity.statusBanner(
                b,
                R.drawable.ic_warning,
                R.color.accent_coral,
                R.color.coral,
                activity.getString(R.string.shopping_fulfillment_stale_banner_title),
                activity.getString(R.string.match_err_stale_source),
                10
            )
            activity.addTo(
                b,
                activity.outlinedButton(
                    activity.getString(R.string.match_reload_latest_btn),
                    R.color.accent_mint,
                    R.color.accent_mint
                ) {
                    if (!isBusy()) startMatch(basket.id, receipt.id, origin)
                },
                12
            )
        } else if (isStalePlan) {
            activity.statusBanner(
                b,
                R.drawable.ic_warning,
                R.color.accent_coral,
                R.color.coral,
                activity.getString(R.string.shopping_fulfillment_stale_banner_title),
                activity.getString(R.string.match_err_stale_plan),
                10
            )
            activity.addTo(
                b,
                activity.outlinedButton(
                    activity.getString(R.string.match_reload_latest_btn),
                    R.color.accent_mint,
                    R.color.accent_mint
                ) {
                    if (!isBusy()) startMatch(basket.id, receipt.id, origin)
                },
                12
            )
        } else if (hasUncertainLegacy) {
            activity.statusBanner(
                b,
                R.drawable.ic_warning,
                R.color.accent_coral,
                R.color.coral,
                activity.getString(R.string.shopping_legacy_banner_title),
                activity.getString(R.string.match_err_legacy_uncertain),
                12
            )
        } else if (isAlreadyUsed) {
            activity.statusBanner(
                b,
                R.drawable.ic_warning,
                R.color.accent_coral,
                R.color.coral,
                activity.getString(R.string.match_title),
                activity.getString(R.string.match_err_already_reconciled),
                12
            )
        } else if (isArchived) {
            activity.statusBanner(
                b,
                R.drawable.ic_warning,
                R.color.accent_coral,
                R.color.coral,
                activity.getString(R.string.shopping_status_archived),
                activity.getString(R.string.match_err_archived_basket),
                12
            )
        }

        // Source receipt hero card
        activity.surfaceCard(b, R.color.mint, null, 20, 16, 14, 12) { hero ->
            activity.addTo(hero, activity.eyebrowText(activity.getString(R.string.match_context_eyebrow), R.color.ink).apply { alpha = 0.72f }, 2)
            activity.addTo(hero, activity.labelText(receipt.merchant, 20, true, R.color.ink), 2)
            activity.addTo(
                hero,
                activity.labelText(
                    activity.getString(R.string.match_context_meta, receipt.date, formatMoney(receipt.total)),
                    13,
                    false,
                    R.color.ink
                ).apply { alpha = 0.86f },
                4
            )
            hero.addView(
                activity.labelText(
                    activity.getString(R.string.match_context_counts, eligibleLines.size, excludedLines.size),
                    12,
                    true,
                    R.color.ink
                ).apply { alpha = 0.86f }
            )
        }

        // Planned items remaining overview
        activity.surfaceCard(b, R.color.surface, R.color.outline, 18, 14, 12, 12) { planCard ->
            activity.addTo(planCard, activity.labelText(activity.getString(R.string.match_planned_overview_title), 14, true), 6)
            fulfillment.itemProgress.forEach { prog ->
                val estStr = prog.item.estimateUnitPrice?.let {
                    activity.getString(R.string.match_planned_est_fmt, formatMoney(it), prog.item.unit)
                } ?: activity.getString(R.string.match_planned_est_unknown)
                val lineText = if (prog.availableForNewAllocationMilli <= 0L) {
                    activity.getString(
                        R.string.match_planned_row_fulfilled,
                        prog.item.name,
                        ShoppingLogic.formatQuantity(prog.item.quantityMilli),
                        prog.item.unit
                    )
                } else {
                    activity.getString(
                        R.string.match_planned_row_remaining,
                        prog.item.name,
                        ShoppingLogic.formatQuantity(prog.availableForNewAllocationMilli),
                        prog.item.unit,
                        ShoppingLogic.formatQuantity(prog.item.quantityMilli),
                        estStr
                    )
                }
                val colorRes = if (prog.availableForNewAllocationMilli <= 0L) R.color.accent_mint else R.color.muted
                activity.addTo(planCard, activity.labelText(lineText, 12, false, colorRes), 2)
            }
        }

        // Excluded unverified lines banner
        if (excludedLines.isNotEmpty()) {
            val reasonText = excludedLines.joinToString("\n") { ex ->
                val reasonLabel = when (ex.exclusionReason) {
                    ReconciliationLogic.ExclusionReason.UNVERIFIED -> activity.getString(R.string.match_excluded_reason_unverified)
                    ReconciliationLogic.ExclusionReason.INVALID_QUANTITY -> activity.getString(R.string.match_excluded_reason_qty)
                    ReconciliationLogic.ExclusionReason.MISSING_NAME -> activity.getString(R.string.match_excluded_reason_name)
                    ReconciliationLogic.ExclusionReason.MISSING_UNIT -> activity.getString(R.string.match_excluded_reason_unit)
                    ReconciliationLogic.ExclusionReason.INVALID_AMOUNT -> activity.getString(R.string.match_excluded_reason_amount)
                    null -> ""
                }
                activity.getString(
                    R.string.match_excluded_row_fmt,
                    ex.line.name.ifBlank { activity.getString(R.string.display_name_missing) },
                    formatMoney(ex.line.amount),
                    reasonLabel
                )
            }
            activity.statusBanner(
                b,
                R.drawable.ic_info,
                R.color.accent_gold,
                R.color.gold,
                activity.getString(R.string.match_excluded_title, excludedLines.size),
                activity.getString(R.string.match_excluded_summary, activity.getString(R.string.match_excluded_desc), reasonText),
                12
            )
        }

        activity.addTo(b, activity.sectionHeading(activity.getString(R.string.match_lines_section)), 8)

        data class LineUiRefs(
            val line: ReconciliationLogic.ReceiptLineSource,
            val statusBadge: TextView,
            val targetLabel: TextView,
            val qtyBox: LinearLayout,
            val qtyField: ReceiptlyUi.FormField,
            val qtyHelper: TextView,
            val fillRemainingBtn: MaterialButton,
            val fillLineBtn: MaterialButton,
            val splitPreviewTv: TextView,
            val estPreviewTv: TextView
        )

        val lineRefs = mutableListOf<LineUiRefs>()
        val summaryCardBox = activity.column()
        lateinit var confirmBtn: MaterialButton

        fun refreshLiveSummaryAndRowStates() {
            // Track cumulative allocations across the draft in display order
            val draftUsedByPlanned = mutableMapOf<String, Long>()
            var unresolvedCount = 0
            var hasRowError = false
            var matchedCount = 0
            var matchedActualSum = BigInteger.ZERO
            var additionalActualSum = BigInteger.ZERO
            var comparableActualSum = BigInteger.ZERO
            var comparableEstimateSum = BigInteger.ZERO
            var comparableCount = 0

            for (ref in lineRefs) {
                val line = ref.line
                val draft = lineDrafts[line.id]!!
                val badgeText: String
                val badgeFg: Int
                val badgeBg: Int

                when (draft.decisionKind) {
                    ReconciliationLogic.DecisionKind.UNRESOLVED -> {
                        unresolvedCount++
                        badgeText = activity.getString(R.string.match_status_unresolved)
                        badgeFg = R.color.accent_gold
                        badgeBg = R.color.gold
                        ref.targetLabel.text = activity.getString(R.string.match_target_pick_hint)
                        ref.targetLabel.setTextColor(activity.color(R.color.accent_gold))
                        ref.qtyBox.visibility = View.GONE
                        ref.splitPreviewTv.visibility = View.GONE
                        ref.estPreviewTv.visibility = View.GONE
                    }
                    ReconciliationLogic.DecisionKind.ADDITIONAL -> {
                        additionalActualSum = additionalActualSum.add(BigInteger.valueOf(line.amount))
                        badgeText = activity.getString(R.string.match_status_additional)
                        badgeFg = R.color.muted
                        badgeBg = R.color.outline
                        ref.targetLabel.text = activity.getString(R.string.match_target_additional_title)
                        ref.targetLabel.setTextColor(activity.color(R.color.text))
                        ref.qtyBox.visibility = View.GONE
                        ref.splitPreviewTv.visibility = View.GONE
                        ref.estPreviewTv.visibility = View.GONE
                    }
                    ReconciliationLogic.DecisionKind.MATCHED -> {
                        val prog = draft.targetBasketItemId?.let { progressById[it] }
                        if (prog == null) {
                            unresolvedCount++
                            badgeText = activity.getString(R.string.match_status_unresolved)
                            badgeFg = R.color.accent_gold
                            badgeBg = R.color.gold
                            ref.targetLabel.text = activity.getString(R.string.match_target_pick_hint)
                            ref.targetLabel.setTextColor(activity.color(R.color.accent_gold))
                            ref.qtyBox.visibility = View.GONE
                            ref.splitPreviewTv.visibility = View.GONE
                            ref.estPreviewTv.visibility = View.GONE
                            continue
                        }

                        if (draft.isSuggested) {
                            badgeText = activity.getString(R.string.match_status_suggested)
                            badgeFg = R.color.accent_mint
                            badgeBg = R.color.mint
                        } else {
                            badgeText = activity.getString(R.string.match_status_matched)
                            badgeFg = R.color.accent_mint
                            badgeBg = R.color.mint
                        }
                        ref.targetLabel.text = activity.getString(R.string.match_target_matched_title, prog.item.name)
                        ref.targetLabel.setTextColor(activity.color(R.color.accent_mint))
                        ref.qtyBox.visibility = View.VISIBLE

                        val alreadyAllocatedInDraft = draftUsedByPlanned[prog.item.id] ?: 0L
                        val remainingForThisRow = (prog.availableForNewAllocationMilli - alreadyAllocatedInDraft).coerceAtLeast(0L)
                        val maxAllowedForRow = minOf(line.quantityMilli, remainingForThisRow)

                        ref.qtyHelper.text = activity.getString(
                            R.string.match_qty_helper,
                            ShoppingLogic.formatQuantity(maxAllowedForRow),
                            line.unit,
                            ShoppingLogic.formatQuantity(remainingForThisRow)
                        )
                        ref.fillRemainingBtn.isEnabled = remainingForThisRow > 0L
                        ref.fillLineBtn.isEnabled = line.quantityMilli <= remainingForThisRow

                        val parsedQty = ReceiptLogic.quantity(draft.qtyText)
                        when {
                            parsedQty == null || parsedQty <= 0L -> {
                                hasRowError = true
                                ref.qtyField.setError(
                                    activity.getString(
                                        R.string.match_qty_err_invalid,
                                        ShoppingLogic.formatQuantity(maxAllowedForRow),
                                        line.unit
                                    )
                                )
                                ref.splitPreviewTv.visibility = View.GONE
                                ref.estPreviewTv.visibility = View.GONE
                            }
                            parsedQty > line.quantityMilli -> {
                                hasRowError = true
                                ref.qtyField.setError(
                                    activity.getString(
                                        R.string.match_qty_err_exceeds_line,
                                        ShoppingLogic.formatQuantity(line.quantityMilli),
                                        line.unit
                                    )
                                )
                                ref.splitPreviewTv.visibility = View.GONE
                                ref.estPreviewTv.visibility = View.GONE
                            }
                            parsedQty > remainingForThisRow -> {
                                hasRowError = true
                                ref.qtyField.setError(
                                    activity.getString(
                                        R.string.match_qty_err_exceeds_plan,
                                        ShoppingLogic.formatQuantity(remainingForThisRow),
                                        line.unit
                                    )
                                )
                                ref.splitPreviewTv.visibility = View.GONE
                                ref.estPreviewTv.visibility = View.GONE
                            }
                            else -> {
                                ref.qtyField.setError(null)
                                draftUsedByPlanned[prog.item.id] = alreadyAllocatedInDraft + parsedQty
                                val matchedAmount = ReconciliationLogic.allocateProportionalAmount(
                                    line.amount,
                                    line.quantityMilli,
                                    parsedQty
                                ) ?: 0L
                                val addQty = line.quantityMilli - parsedQty
                                val addAmount = line.amount - matchedAmount

                                matchedCount++
                                matchedActualSum = matchedActualSum.add(BigInteger.valueOf(matchedAmount))
                                additionalActualSum = additionalActualSum.add(BigInteger.valueOf(addAmount))

                                ref.splitPreviewTv.visibility = View.VISIBLE
                                ref.splitPreviewTv.text = if (addQty > 0L) {
                                    activity.getString(
                                        R.string.match_line_split_preview,
                                        ShoppingLogic.formatQuantity(parsedQty),
                                        line.unit,
                                        formatMoney(matchedAmount),
                                        ShoppingLogic.formatQuantity(addQty),
                                        formatMoney(addAmount)
                                    )
                                } else {
                                    activity.getString(
                                        R.string.match_line_full_preview,
                                        ShoppingLogic.formatQuantity(parsedQty),
                                        line.unit,
                                        formatMoney(matchedAmount)
                                    )
                                }

                                ref.estPreviewTv.visibility = View.VISIBLE
                                val estPrice = prog.item.estimateUnitPrice
                                if (estPrice != null) {
                                    val compEst = ShoppingLogic.calculateLineEstimate(parsedQty, estPrice)
                                    if (compEst != null) {
                                        comparableCount++
                                        comparableActualSum = comparableActualSum.add(BigInteger.valueOf(matchedAmount))
                                        comparableEstimateSum = comparableEstimateSum.add(BigInteger.valueOf(compEst))
                                        ref.estPreviewTv.text = activity.getString(
                                            R.string.match_line_est_compare,
                                            formatMoney(compEst),
                                            formatMoney(matchedAmount)
                                        )
                                        ref.estPreviewTv.setTextColor(activity.color(R.color.accent_mint))
                                    } else {
                                        hasRowError = true
                                        ref.estPreviewTv.text = activity.getString(R.string.shopping_item_err_overflow)
                                        ref.estPreviewTv.setTextColor(activity.color(R.color.accent_coral))
                                    }
                                } else {
                                    ref.estPreviewTv.text = activity.getString(R.string.match_line_est_unknown)
                                    ref.estPreviewTv.setTextColor(activity.color(R.color.muted))
                                }
                            }
                        }
                    }
                }

                ref.statusBadge.text = badgeText
                ref.statusBadge.setTextColor(activity.color(badgeFg))
                (ref.statusBadge.background as? android.graphics.drawable.GradientDrawable)
                    ?.setColor(activity.color(badgeBg).let { androidx.core.graphics.ColorUtils.setAlphaComponent(it, 36) })
            }

            // Render summary card
            summaryCardBox.removeAllViews()
            activity.surfaceCard(summaryCardBox, R.color.surface, R.color.outline, 20, 16, 14, 12) { sCard ->
                activity.addTo(sCard, activity.labelText(activity.getString(R.string.match_summary_title), 16, true), 8)

                fun summaryRow(label: String, value: String, valueColorRes: Int = R.color.text) {
                    val row = activity.horizontal()
                    row.addView(
                        activity.labelText(label, 13, false, R.color.muted),
                        LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(8) }
                    )
                    row.addView(activity.labelText(value, 13, true, valueColorRes))
                    activity.addTo(sCard, row, 4)
                }

                val matchedActualLong = matchedActualSum.min(BigInteger.valueOf(ReceiptLogic.MAX_MONEY)).longValueExact()
                val additionalActualLong = additionalActualSum.min(BigInteger.valueOf(ReceiptLogic.MAX_MONEY)).longValueExact()

                summaryRow(activity.getString(R.string.match_summary_receipt_total), formatMoney(receipt.total))
                summaryRow(
                    activity.getString(R.string.match_summary_matched_actual, matchedCount),
                    formatMoney(matchedActualLong),
                    R.color.accent_mint
                )
                summaryRow(
                    activity.getString(R.string.match_summary_additional_actual),
                    formatMoney(additionalActualLong)
                )
                summaryRow(
                    activity.getString(R.string.match_summary_excluded_count),
                    activity.getString(R.string.match_summary_excluded_val, excludedLines.size),
                    if (excludedLines.isNotEmpty()) R.color.accent_gold else R.color.muted
                )

                activity.dividerLine(sCard, 10)

                if (comparableCount > 0) {
                    val compEstLong = comparableEstimateSum.min(BigInteger.valueOf(ReceiptLogic.MAX_MONEY)).longValueExact()
                    val compActLong = comparableActualSum.min(BigInteger.valueOf(ReceiptLogic.MAX_MONEY)).longValueExact()
                    val diff = compActLong - compEstLong
                    summaryRow(
                        activity.getString(R.string.match_summary_compare_coverage),
                        activity.getString(R.string.match_summary_compare_coverage_val, comparableCount, matchedCount)
                    )
                    summaryRow(activity.getString(R.string.match_summary_est_comparable), formatMoney(compEstLong))
                    summaryRow(activity.getString(R.string.match_summary_act_comparable), formatMoney(compActLong))
                    val (diffText, diffColor) = when {
                        diff > 0L -> activity.getString(R.string.match_summary_diff_over, formatMoney(diff)) to R.color.accent_coral
                        diff < 0L -> activity.getString(R.string.match_summary_diff_under, formatMoney(-diff)) to R.color.accent_mint
                        else -> activity.getString(R.string.match_summary_diff_exact) to R.color.text
                    }
                    summaryRow(activity.getString(R.string.match_summary_diff_label), diffText, diffColor)
                } else {
                    activity.addTo(sCard, activity.labelText(activity.getString(R.string.match_summary_compare_none), 12, false, R.color.muted), 4)
                }

                val remainingItemsCount = fulfillment.itemProgress.count { prog ->
                    val afterDraft = prog.availableForNewAllocationMilli - (draftUsedByPlanned[prog.item.id] ?: 0L)
                    afterDraft > 0L
                }
                activity.addTo(
                    sCard,
                    activity.labelText(
                        activity.getString(R.string.match_summary_remaining_items, remainingItemsCount),
                        12,
                        true,
                        R.color.muted
                    ),
                    4
                )
                sCard.addView(activity.labelText(activity.getString(R.string.match_summary_note), 11, false, R.color.muted))
            }

            confirmBtn.isEnabled = !isStaleSource && !isStalePlan && !hasUncertainLegacy && !isAlreadyUsed && !isArchived && !hasRowError
        }

        // Render each eligible receipt line card
        eligibleLines.forEach { line ->
            val draft = lineDrafts[line.id]!!
            val unitPrice = ShoppingLogic.unitPriceFromHistory(line.amount, line.quantityMilli) ?: 0L

            activity.surfaceCard(b, R.color.surface, R.color.outline, 18, 14, 12, 10) { cardBox ->
                val headRow = activity.horizontal()
                headRow.addView(
                    activity.labelText(line.name, 15, true),
                    LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(8) }
                )
                val statusBadge = activity.pillBadge(
                    activity.getString(R.string.match_status_unresolved),
                    R.color.accent_gold,
                    R.color.gold
                )
                headRow.addView(statusBadge)
                activity.addTo(cardBox, headRow, 2)

                activity.addTo(
                    cardBox,
                    activity.labelText(
                        activity.getString(
                            R.string.match_line_meta_fmt,
                            ShoppingLogic.formatQuantity(line.quantityMilli),
                            line.unit,
                            formatMoney(line.amount),
                            formatMoney(unitPrice)
                        ),
                        12,
                        false,
                        R.color.muted
                    ),
                    8
                )

                val selectorCard = activity.tappableCard(14, R.color.card, R.color.outline, 1) {}
                val selectorRow = activity.horizontal().apply {
                    setPadding(activity.dp(12), activity.dp(10), activity.dp(12), activity.dp(10))
                    minimumHeight = activity.dp(48)
                }
                val selectorCol = activity.column()
                selectorCol.addView(activity.labelText(activity.getString(R.string.match_target_label), 11, true, R.color.muted).apply {
                    setPadding(0, 0, 0, activity.dp(1))
                })
                val targetLabel = activity.labelText("", 13, true).apply {
                    setPadding(0, 0, 0, 0)
                }
                selectorCol.addView(targetLabel)
                selectorRow.addView(selectorCol, LinearLayout.LayoutParams(0, -2, 1f))
                selectorRow.addView(
                    ImageView(activity).apply {
                        setImageResource(R.drawable.ic_chevron_right)
                        imageTintList = ColorStateList.valueOf(activity.color(R.color.muted))
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    },
                    LinearLayout.LayoutParams(activity.dp(18), activity.dp(18))
                )
                selectorCard.addView(selectorRow, FrameLayout.LayoutParams(-1, -2))
                activity.addTo(cardBox, selectorCard, 6)

                val qtyBox = activity.column()
                val qtyField = activity.formField(
                    qtyBox,
                    activity.getString(R.string.match_qty_label, line.unit),
                    draft.qtyText,
                    InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
                    imeOptions = EditorInfo.IME_ACTION_DONE,
                    boxBgColorRes = R.color.card,
                    gapDp = 4
                )
                val qtyHelper = activity.labelText("", 11, false, R.color.muted)
                activity.addTo(qtyBox, qtyHelper, 6)

                val quickBtnRow = activity.horizontal()
                val fillRemainingBtn = activity.outlinedButton(
                    activity.getString(R.string.match_qty_fill_remaining),
                    R.color.accent_mint,
                    R.color.accent_mint
                ) {
                    val targetId = draft.targetBasketItemId ?: return@outlinedButton
                    val prog = progressById[targetId] ?: return@outlinedButton
                    val otherUsed = lineDrafts.values
                        .filter { it.receiptItemId != line.id && it.decisionKind == ReconciliationLogic.DecisionKind.MATCHED && it.targetBasketItemId == targetId }
                        .sumOf { ReceiptLogic.quantity(it.qtyText) ?: 0L }
                    val rem = (prog.availableForNewAllocationMilli - otherUsed).coerceAtLeast(0L)
                    val chosen = minOf(line.quantityMilli, rem)
                    if (chosen > 0L) {
                        dirty = true
                        draft.isSuggested = false
                        qtyField.edit.setText(ShoppingLogic.formatQuantity(chosen))
                    }
                }.apply {
                    minimumHeight = activity.dp(40)
                    minHeight = activity.dp(40)
                    textSize = 12f
                }
                val fillLineBtn = activity.secondaryButton(activity.getString(R.string.match_qty_fill_line)) {
                    dirty = true
                    draft.isSuggested = false
                    qtyField.edit.setText(ShoppingLogic.formatQuantity(line.quantityMilli))
                }.apply {
                    minimumHeight = activity.dp(40)
                    minHeight = activity.dp(40)
                    textSize = 12f
                }
                quickBtnRow.addView(fillRemainingBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(6) })
                quickBtnRow.addView(fillLineBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = activity.dp(6) })
                activity.addTo(qtyBox, quickBtnRow, 6)
                cardBox.addView(qtyBox)

                val splitPreviewTv = activity.labelText("", 12, true, R.color.text)
                activity.addTo(cardBox, splitPreviewTv, 2)
                val estPreviewTv = activity.labelText("", 12, false, R.color.muted)
                cardBox.addView(estPreviewTv)

                val refs = LineUiRefs(
                    line = line,
                    statusBadge = statusBadge,
                    targetLabel = targetLabel,
                    qtyBox = qtyBox,
                    qtyField = qtyField,
                    qtyHelper = qtyHelper,
                    fillRemainingBtn = fillRemainingBtn,
                    fillLineBtn = fillLineBtn,
                    splitPreviewTv = splitPreviewTv,
                    estPreviewTv = estPreviewTv
                )
                lineRefs.add(refs)

                qtyField.edit.addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        val txt = s?.toString()?.trim().orEmpty()
                        if (draft.qtyText != txt) {
                            draft.qtyText = txt
                            draft.isSuggested = false
                            dirty = true
                        }
                        refreshLiveSummaryAndRowStates()
                    }
                    override fun afterTextChanged(s: Editable?) {}
                })

                selectorCard.setOnClickListener {
                    // Build picker options: Additional + compatible planned items + disabled incompatible explanations
                    data class OptionEntry(
                        val label: String,
                        val kind: ReconciliationLogic.DecisionKind?,
                        val plannedItemId: String?,
                        val disabledMessage: String? = null
                    )

                    val otherUsedByPlanned = mutableMapOf<String, Long>()
                    lineDrafts.values.filter {
                        it.receiptItemId != line.id && it.decisionKind == ReconciliationLogic.DecisionKind.MATCHED && it.targetBasketItemId != null
                    }.forEach { other ->
                        val q = ReceiptLogic.quantity(other.qtyText) ?: 0L
                        val pid = other.targetBasketItemId!!
                        otherUsedByPlanned[pid] = (otherUsedByPlanned[pid] ?: 0L) + q
                    }

                    val options = mutableListOf<OptionEntry>()
                    options.add(
                        OptionEntry(
                            label = activity.getString(R.string.match_picker_additional),
                            kind = ReconciliationLogic.DecisionKind.ADDITIONAL,
                            plannedItemId = null
                        )
                    )
                    fulfillment.itemProgress.forEach { prog ->
                        val rem = (prog.availableForNewAllocationMilli - (otherUsedByPlanned[prog.item.id] ?: 0L)).coerceAtLeast(0L)
                        val sameUnit = ReconciliationLogic.unitsCompatible(prog.item.unit, line.unit)
                        val sameSize = ReconciliationLogic.packageSizesCompatible(prog.item.name, line.name)
                        when {
                            !sameUnit -> options.add(
                                OptionEntry(
                                    label = activity.getString(R.string.match_picker_incompat_unit_fmt, prog.item.name, prog.item.unit),
                                    kind = null,
                                    plannedItemId = null,
                                    disabledMessage = activity.getString(R.string.ui_text_58)
                                )
                            )
                            !sameSize -> options.add(
                                OptionEntry(
                                    label = activity.getString(
                                        R.string.match_picker_incompat_size_fmt,
                                        prog.item.name,
                                        ReconciliationLogic.extractSizeTokens(prog.item.name)
                                            .joinToString(activity.getString(R.string.display_comma_separator))
                                    ),
                                    kind = null,
                                    plannedItemId = null,
                                    disabledMessage = activity.getString(R.string.match_err_incompat_size)
                                )
                            )
                            rem <= 0L -> options.add(
                                OptionEntry(
                                    label = activity.getString(R.string.match_picker_incompat_full_fmt, prog.item.name),
                                    kind = null,
                                    plannedItemId = null,
                                    disabledMessage = activity.getString(R.string.match_err_over_allocation)
                                )
                            )
                            else -> options.add(
                                OptionEntry(
                                    label = activity.getString(
                                        R.string.match_picker_compatible_fmt,
                                        prog.item.name,
                                        ShoppingLogic.formatQuantity(rem),
                                        prog.item.unit
                                    ),
                                    kind = ReconciliationLogic.DecisionKind.MATCHED,
                                    plannedItemId = prog.item.id
                                )
                            )
                        }
                    }

                    MaterialAlertDialogBuilder(activity)
                        .setTitle(
                            activity.getString(
                                R.string.match_picker_title,
                                line.name,
                                ShoppingLogic.formatQuantity(line.quantityMilli),
                                line.unit
                            )
                        )
                        .setItems(options.map { it.label }.toTypedArray()) { _, which ->
                            val picked = options[which]
                            when (picked.kind) {
                                null -> {
                                    showMessage(picked.disabledMessage ?: activity.getString(R.string.ui_text_58))
                                }
                                ReconciliationLogic.DecisionKind.ADDITIONAL -> {
                                    dirty = true
                                    draft.decisionKind = ReconciliationLogic.DecisionKind.ADDITIONAL
                                    draft.targetBasketItemId = null
                                    draft.qtyText = ""
                                    draft.isSuggested = false
                                    refreshLiveSummaryAndRowStates()
                                }
                                ReconciliationLogic.DecisionKind.MATCHED -> {
                                    val targetId = picked.plannedItemId ?: return@setItems
                                    val prog = progressById[targetId] ?: return@setItems
                                    val rem = (prog.availableForNewAllocationMilli - (otherUsedByPlanned[targetId] ?: 0L)).coerceAtLeast(0L)
                                    val defaultQty = minOf(line.quantityMilli, rem)
                                    dirty = true
                                    draft.decisionKind = ReconciliationLogic.DecisionKind.MATCHED
                                    draft.targetBasketItemId = targetId
                                    draft.isSuggested = false
                                    val formatted = ShoppingLogic.formatQuantity(defaultQty)
                                    draft.qtyText = formatted
                                    qtyField.edit.setText(formatted)
                                    refreshLiveSummaryAndRowStates()
                                }
                                ReconciliationLogic.DecisionKind.UNRESOLVED -> Unit
                            }
                        }
                        .setNegativeButton(activity.getString(R.string.ui_text_183), null)
                        .show()
                }
            }
        }

        activity.addTo(b, summaryCardBox, 12)

        flushCurrentInputs = {
            lineRefs.forEach { ref ->
                val draft = lineDrafts[ref.line.id]
                if (draft != null && draft.decisionKind == ReconciliationLogic.DecisionKind.MATCHED) {
                    draft.qtyText = ref.qtyField.text()
                }
            }
        }

        confirmBtn = activity.primaryButton(activity.getString(R.string.match_confirm_btn), R.color.mint) {
            if (isBusy()) return@primaryButton
            flushCurrentInputs?.invoke()

            val unresolved = lineDrafts.values.count { it.decisionKind == ReconciliationLogic.DecisionKind.UNRESOLVED }
            if (unresolved > 0) {
                showMessage(activity.getString(R.string.match_err_unresolved, unresolved))
                return@primaryButton
            }

            val decisions = eligibleLines.map { line ->
                val draft = lineDrafts[line.id]!!
                val qty = if (draft.decisionKind == ReconciliationLogic.DecisionKind.MATCHED) {
                    ReceiptLogic.quantity(draft.qtyText) ?: -1L
                } else {
                    0L
                }
                ReconciliationLogic.LineDecisionInput(
                    receiptItemId = line.id,
                    decisionKind = draft.decisionKind,
                    targetBasketItemId = draft.targetBasketItemId,
                    matchedQtyMilli = qty
                )
            }

            val previewResult = ReconciliationLogic.buildValidatedReconciliationPlan(
                owner = ownerProvider().orEmpty(),
                basketId = basket.id,
                basketArchived = basket.archived,
                legacyInfo = legacyInfo,
                receipt = receipt.toReceiptSource(),
                receiptItems = receiptItems.map { it.toLineSource() },
                plannedItems = planned.map { it.toPlannedSource() },
                existingReconciliations = basketRecs,
                existingAllocations = basketAllocs,
                reservedReceiptIds = reserved,
                activeLineIds = d.reconciliationAllocations.mapNotNull { it.activeLineKey }.toSet(),
                expectedSourceRevision = expectedSourceRevision,
                expectedPlanRevision = expectedPlanRevision,
                decisions = decisions,
                hasUncertainLegacyReservations = hasUncertainLegacy
            )

            when (previewResult) {
                is ReconciliationLogic.ValidationResult.Invalid -> {
                    showMessage(errorMessageForCode(previewResult.code))
                }
                is ReconciliationLogic.ValidationResult.Valid -> {
                    val plan = previewResult.plan
                    val compareLine = if (plan.comparableCount > 0) {
                        activity.getString(
                            R.string.shopping_rec_row_compare,
                            formatMoney(plan.comparableEstimateTotal),
                            formatMoney(plan.comparableActualTotal)
                        )
                    } else {
                        activity.getString(R.string.match_summary_compare_none)
                    }
                    MaterialAlertDialogBuilder(activity)
                        .setTitle(activity.getString(R.string.match_confirm_dialog_title))
                        .setMessage(
                            activity.getString(
                                R.string.match_confirm_dialog_msg,
                                formatMoney(receipt.total),
                                formatMoney(plan.matchedActualTotal),
                                plan.matchedCount,
                                formatMoney(plan.additionalActualTotal),
                                compareLine
                            )
                        )
                        .setNegativeButton(activity.getString(R.string.ui_text_56), null)
                        .setPositiveButton(activity.getString(R.string.ui_text_55)) { _, _ ->
                            confirmBtn.isEnabled = false
                            workAction(
                                { ws ->
                                    ws.confirmReconciliation(
                                        basketId = basket.id,
                                        receiptId = receipt.id,
                                        expectedSourceRevision = expectedSourceRevision,
                                        expectedPlanRevision = expectedPlanRevision,
                                        decisions = decisions
                                    )
                                },
                                {
                                    val savedBasketId = basket.id
                                    clearDraft()
                                    showMessage(activity.getString(R.string.match_saved_toast))
                                    openBasketDetail(savedBasketId)
                                },
                                { err ->
                                    confirmBtn.isEnabled = true
                                    if (err is ReconciliationConflictException) {
                                        showMessage(errorMessageForCode(err.code))
                                    } else {
                                        showMessage(activity.getString(R.string.ui_text_185))
                                    }
                                    renderMatchScreen()
                                }
                            )
                        }
                        .show()
                }
            }
        }
        activity.addTo(b, confirmBtn, 16)

        refreshLiveSummaryAndRowStates()
    }

    private fun errorMessageForCode(code: ReconciliationLogic.ValidationErrorCode): String {
        return when (code) {
            ReconciliationLogic.ValidationErrorCode.STALE_SOURCE_REVISION ->
                activity.getString(R.string.match_err_stale_source)
            ReconciliationLogic.ValidationErrorCode.STALE_PLAN_REVISION ->
                activity.getString(R.string.match_err_stale_plan)
            ReconciliationLogic.ValidationErrorCode.LEGACY_HISTORY_UNCERTAIN ->
                activity.getString(R.string.match_err_legacy_uncertain)
            ReconciliationLogic.ValidationErrorCode.RECEIPT_ALREADY_RECONCILED,
            ReconciliationLogic.ValidationErrorCode.LINE_ALREADY_ALLOCATED ->
                activity.getString(R.string.match_err_already_reconciled)
            ReconciliationLogic.ValidationErrorCode.OVER_ALLOCATION ->
                activity.getString(R.string.match_err_over_allocation)
            ReconciliationLogic.ValidationErrorCode.BASKET_ARCHIVED ->
                activity.getString(R.string.match_err_archived_basket)
            ReconciliationLogic.ValidationErrorCode.LEGACY_BASKET_UNSUPPORTED ->
                activity.getString(R.string.match_err_legacy_basket)
            ReconciliationLogic.ValidationErrorCode.NO_ELIGIBLE_RECEIPT_ITEMS ->
                activity.getString(R.string.match_err_no_eligible_receipt)
            ReconciliationLogic.ValidationErrorCode.PACKAGE_SIZE_INCOMPATIBLE ->
                activity.getString(R.string.match_err_incompat_size)
            else -> activity.getString(R.string.match_err_fix_inputs)
        }
    }
}

fun Receipt.toReceiptSource(): ReconciliationLogic.ReceiptSource =
    ReconciliationLogic.ReceiptSource(
        id = id,
        owner = owner,
        merchant = merchant,
        date = date,
        total = total,
        created = created
    )

fun ReceiptItem.toLineSource(): ReconciliationLogic.ReceiptLineSource =
    ReconciliationLogic.ReceiptLineSource(
        id = id,
        receiptId = receiptId,
        name = name,
        quantityMilli = quantityMilli,
        unit = unit,
        amount = amount,
        verified = verified
    )
