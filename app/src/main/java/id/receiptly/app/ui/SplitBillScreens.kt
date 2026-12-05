package id.receiptly.app.ui

import android.app.DatePickerDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import id.receiptly.app.R
import id.receiptly.app.data.Bill
import id.receiptly.app.data.Person
import id.receiptly.app.data.Receipt
import id.receiptly.app.data.ReceiptItem
import id.receiptly.app.data.Workspace
import id.receiptly.app.data.newId
import id.receiptly.app.domain.ReceiptLogic
import id.receiptly.app.domain.SplitEngine
import id.receiptly.app.ui.ReceiptlyUi.addTo
import id.receiptly.app.ui.ReceiptlyUi.color
import id.receiptly.app.ui.ReceiptlyUi.column
import id.receiptly.app.ui.ReceiptlyUi.compactIconButton
import id.receiptly.app.ui.ReceiptlyUi.destructiveButton
import id.receiptly.app.ui.ReceiptlyUi.dp
import id.receiptly.app.ui.ReceiptlyUi.eyebrowText
import id.receiptly.app.ui.ReceiptlyUi.formField
import id.receiptly.app.ui.ReceiptlyUi.horizontal
import id.receiptly.app.ui.ReceiptlyUi.iconTile
import id.receiptly.app.ui.ReceiptlyUi.labelText
import id.receiptly.app.ui.ReceiptlyUi.outlinedButton
import id.receiptly.app.ui.ReceiptlyUi.pillBadge
import id.receiptly.app.ui.ReceiptlyUi.primaryButton
import id.receiptly.app.ui.ReceiptlyUi.sectionHeading
import id.receiptly.app.ui.ReceiptlyUi.statusBanner
import id.receiptly.app.ui.ReceiptlyUi.surfaceCard
import id.receiptly.app.ui.ReceiptlyUi.surfaceDrawable
import id.receiptly.app.ui.ReceiptlyUi.tappableCard
import id.receiptly.app.ui.ReceiptlyUi.textActionButton
import id.receiptly.app.ui.ReceiptlyUi.tinted
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs

class SplitBillCoordinator(
    private val activity: AppCompatActivity,
    private val dataProvider: () -> Workspace.Data?,
    private val ownerProvider: () -> String?,
    private val isBusy: () -> Boolean,
    private val frameProvider: (title: String, subtitle: String, subpage: Boolean, onBack: (() -> Unit)?) -> LinearLayout,
    private val mutate: (action: (Workspace) -> Unit, next: () -> Unit, onError: () -> Unit) -> Unit,
    private val setPage: (String) -> Unit,
    private val showTab: () -> Unit,
    private val switchToSplitTab: () -> Unit,
    private val openReceiptDetail: (String) -> Unit,
    private val openReceiptEditor: (Receipt) -> Unit,
    private val openScanMenu: () -> Unit,
    private val formatMoney: (Long) -> String,
    private val showMessage: (String) -> Unit
) {
    var draft: SplitDraft? = null
        private set
    var activeBillId: String? = null
        private set

    private var flushCurrentDraftInputs: (() -> Unit)? = null
    private var lastDraftCalculation: DraftCalculation? = null
    private var pendingScrollY: Int = 0

    private data class DraftCalculation(
        val amounts: List<Long>,
        val snapshot: JSONObject
    )

    fun clearDraft() {
        draft = null
        activeBillId = null
        flushCurrentDraftInputs = null
        lastDraftCalculation = null
        pendingScrollY = 0
    }

    fun saveInstanceState(out: Bundle, currentPage: String) {
        if (currentPage in setOf("splitSetup", "splitItems", "splitCustom", "splitDraft")) {
            flushCurrentDraftInputs?.invoke()
            draft?.let { out.putString("splitDraftJson", it.toJson()) }
        }
        if (currentPage == "bill" && activeBillId != null) {
            out.putString("activeBillId", activeBillId)
        }
    }

    fun restoreDraft(rawJson: String): Boolean {
        val owner = ownerProvider() ?: return false
        val restored = SplitDraft.fromJson(rawJson) ?: return false
        if (restored.owner != owner) return false
        draft = restored
        when (restored.step) {
            "items" -> renderSplitItems()
            "custom" -> renderSplitCustom()
            "draft" -> {
                if (recomputeDraftCalculationFromState(restored)) {
                    renderSplitDraft()
                } else {
                    when (restored.mode) {
                        "Item" -> renderSplitItems()
                        "Custom" -> renderSplitCustom()
                        else -> renderSplitSetup()
                    }
                }
            }
            else -> renderSplitSetup()
        }
        return true
    }

    fun renderBillsHistory() {
        clearDraft()
        setPage("split")
        val b = frameProvider(
            activity.getString(R.string.ui_text_54),
            activity.getString(R.string.ui_text_53),
            false,
            null
        )
        val d = dataProvider() ?: return
        val bills = d.bills
        val unpaidCount = bills.count { bill ->
            val people = d.people[bill.id].orEmpty()
            people.isEmpty() || people.any { !it.paid }
        }

        // Compact Lavender Hero matching Home's gold hero craft
        val hero = FrameLayout(activity).apply {
            background = activity.surfaceDrawable(R.color.lavender, 24)
            clipToOutline = true
        }
        hero.addView(
            ImageView(activity).apply {
                setImageResource(R.drawable.ic_split_hero_art)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            FrameLayout.LayoutParams(activity.dp(124), activity.dp(124), Gravity.TOP or Gravity.END).apply {
                topMargin = activity.dp(-10)
                marginEnd = activity.dp(-10)
            }
        )
        val inner = activity.column().apply {
            setPadding(activity.dp(20), activity.dp(16), activity.dp(20), activity.dp(16))
        }
        activity.addTo(
            inner,
            activity.eyebrowText(activity.getString(R.string.split_eyebrow), R.color.ink).apply { alpha = 0.72f },
            4
        )
        activity.addTo(
            inner,
            activity.labelText(activity.getString(R.string.split_hero_title), 23, true, R.color.ink).apply {
                letterSpacing = -0.02f
            },
            4
        )
        val heroSub = if (bills.isEmpty()) {
            activity.getString(R.string.split_hero_subtitle_empty)
        } else {
            activity.getString(R.string.split_hero_subtitle_count, bills.size, unpaidCount)
        }
        activity.addTo(
            inner,
            activity.labelText(heroSub, 13, false, R.color.ink).apply { alpha = 0.84f },
            12
        )
        inner.addView(
            MaterialButton(activity).apply {
                text = activity.getString(R.string.split_btn_manual)
                isAllCaps = false
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                minimumHeight = activity.dp(48)
                minHeight = activity.dp(48)
                insetTop = activity.dp(4)
                insetBottom = activity.dp(4)
                cornerRadius = activity.dp(14)
                backgroundTintList = ColorStateList.valueOf(activity.color(R.color.ink))
                setTextColor(activity.color(R.color.paper))
                icon = ContextCompat.getDrawable(activity, R.drawable.ic_add)
                iconTint = ColorStateList.valueOf(activity.color(R.color.paper))
                iconSize = activity.dp(18)
                iconPadding = activity.dp(8)
                rippleColor = ColorStateList.valueOf(activity.tinted(R.color.paper, 64))
                setOnClickListener { if (!isBusy()) startManual() }
            },
            LinearLayout.LayoutParams(-2, -2).apply {
                topMargin = activity.dp(-4)
                bottomMargin = activity.dp(-4)
            }
        )
        hero.addView(inner, FrameLayout.LayoutParams(-1, -2))
        activity.addTo(b, hero, 10)

        // Compact "Mulai dari arsip" entry card
        val archiveCard = activity.tappableCard(16, R.color.surface, R.color.outline, 1) {
            if (!isBusy()) showArchiveReceiptPicker()
        }
        val archiveRow = activity.horizontal().apply {
            setPadding(activity.dp(14), activity.dp(12), activity.dp(12), activity.dp(12))
            minimumHeight = activity.dp(60)
        }
        archiveRow.addView(
            activity.iconTile(R.drawable.ic_receipt, R.color.accent_lavender, R.color.lavender, 40, 20),
            LinearLayout.LayoutParams(activity.dp(40), activity.dp(40)).apply { marginEnd = activity.dp(12) }
        )
        val archiveTextCol = activity.column()
        archiveTextCol.addView(activity.labelText(activity.getString(R.string.split_btn_from_archive), 15, true).apply {
            setPadding(0, 0, 0, activity.dp(1))
        })
        archiveTextCol.addView(activity.labelText(activity.getString(R.string.split_from_archive_desc), 12, false, R.color.muted).apply {
            setPadding(0, 0, 0, 0)
        })
        archiveRow.addView(archiveTextCol, LinearLayout.LayoutParams(0, -2, 1f))
        archiveRow.addView(
            ImageView(activity).apply {
                setImageResource(R.drawable.ic_chevron_right)
                imageTintList = ColorStateList.valueOf(activity.color(R.color.accent_lavender))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            LinearLayout.LayoutParams(activity.dp(18), activity.dp(18))
        )
        archiveCard.addView(archiveRow, FrameLayout.LayoutParams(-1, -2))
        activity.addTo(b, archiveCard, 16)

        // History header
        val histTop = activity.horizontal()
        histTop.addView(
            activity.sectionHeading(activity.getString(R.string.split_history_title)),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        if (bills.isNotEmpty()) {
            histTop.addView(
                activity.pillBadge(
                    activity.getString(R.string.split_history_count, bills.size),
                    R.color.accent_lavender,
                    R.color.lavender
                )
            )
        }
        activity.addTo(b, histTop, 8)

        if (bills.isEmpty()) {
            activity.surfaceCard(b, R.color.surface, R.color.outline, 20, 20, 20, 8) { ev ->
                ev.gravity = Gravity.CENTER_HORIZONTAL
                ev.addView(
                    ImageView(activity).apply {
                        setImageResource(R.drawable.ic_empty_split)
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    },
                    LinearLayout.LayoutParams(activity.dp(96), activity.dp(96)).apply { bottomMargin = activity.dp(8) }
                )
                activity.addTo(ev, activity.labelText(activity.getString(R.string.split_empty_title), 18, true).apply {
                    gravity = Gravity.CENTER
                }, 4)
                activity.addTo(ev, activity.labelText(activity.getString(R.string.split_empty_desc), 13, false, R.color.muted).apply {
                    gravity = Gravity.CENTER
                }, 14)
                ev.addView(
                    activity.primaryButton(activity.getString(R.string.split_empty_cta), R.color.lavender, R.drawable.ic_add) {
                        if (!isBusy()) startManual()
                    },
                    LinearLayout.LayoutParams(-1, -2)
                )
            }
        } else {
            val recycler = RecyclerView(activity).apply {
                layoutManager = LinearLayoutManager(activity)
                isNestedScrollingEnabled = false
            }
            val adapter = SplitBillSupport.BillAdapter(formatMoney) { bill ->
                if (!isBusy()) billDetail(bill.id)
            }
            adapter.rows = bills.map { bill -> bill to d.people[bill.id].orEmpty() }
            recycler.adapter = adapter
            activity.addTo(b, recycler, 8)
        }
    }

    private fun showArchiveReceiptPicker() {
        val receipts = dataProvider()?.receipts.orEmpty()
        if (receipts.isEmpty()) {
            MaterialAlertDialogBuilder(activity)
                .setTitle(activity.getString(R.string.split_btn_from_archive))
                .setMessage(activity.getString(R.string.split_no_receipt_available))
                .setNeutralButton(activity.getString(R.string.split_no_receipt_scan_cta)) { _, _ -> openScanMenu() }
                .setNegativeButton(activity.getString(R.string.ui_text_183), null)
                .setPositiveButton(activity.getString(R.string.split_no_receipt_manual_cta)) { _, _ -> startManual() }
                .show()
            return
        }
        val labels = receipts.map { r ->
            activity.getString(R.string.split_pick_receipt_row, r.merchant, r.date, formatMoney(r.total))
        }.toTypedArray()
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.split_pick_receipt_title))
            .setItems(labels) { _, which ->
                startFromReceipt(receipts[which], fromReceiptDetail = false)
            }
            .setNegativeButton(activity.getString(R.string.ui_text_183), null)
            .show()
    }

    fun startManual() {
        val owner = ownerProvider() ?: return
        lastDraftCalculation = null
        draft = SplitDraft(
            draftId = newId(),
            owner = owner,
            step = "setup",
            sourceReceiptId = null,
            sourceMerchantSnapshot = "",
            sourceDateSnapshot = "",
            sourceTotalSnapshot = null,
            returnReceiptId = null,
            title = "",
            date = LocalDate.now().toString(),
            totalText = "",
            participants = mutableListOf(),
            mode = "Equal",
            itemLines = mutableListOf(),
            adjustments = mutableListOf(),
            customAmounts = mutableListOf(),
            sourceItemsSeeded = false,
            dirty = false
        )
        renderSplitSetup()
    }

    fun startFromReceipt(receipt: Receipt, fromReceiptDetail: Boolean) {
        val owner = ownerProvider() ?: return
        lastDraftCalculation = null
        draft = SplitDraft(
            draftId = newId(),
            owner = owner,
            step = "setup",
            sourceReceiptId = receipt.id,
            sourceMerchantSnapshot = receipt.merchant,
            sourceDateSnapshot = receipt.date,
            sourceTotalSnapshot = receipt.total,
            returnReceiptId = if (fromReceiptDetail) receipt.id else null,
            title = receipt.merchant,
            date = receipt.date.ifBlank { LocalDate.now().toString() },
            totalText = if (receipt.total > 0L) receipt.total.toString() else "",
            participants = mutableListOf(),
            mode = "Equal",
            itemLines = mutableListOf(),
            adjustments = mutableListOf(),
            customAmounts = mutableListOf(),
            sourceItemsSeeded = false,
            dirty = true
        )
        renderSplitSetup()
    }

    fun handleBackFromSetup() {
        val d = draft
        if (d == null) {
            showTab()
            return
        }
        flushCurrentDraftInputs?.invoke()
        val exit: () -> Unit = {
            val retId = d.returnReceiptId
            clearDraft()
            if (retId != null && dataProvider()?.receipts?.any { it.id == retId } == true) {
                openReceiptDetail(retId)
            } else {
                showTab()
            }
        }
        if (!d.dirty) {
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

    fun handleBackFromSubstep(currentPage: String) {
        val d = draft
        if (d == null) {
            showTab()
            return
        }
        flushCurrentDraftInputs?.invoke()
        when (currentPage) {
            "splitDraft" -> when (d.mode) {
                "Item" -> renderSplitItems()
                "Custom" -> renderSplitCustom()
                else -> renderSplitSetup()
            }
            "splitItems", "splitCustom" -> renderSplitSetup()
            else -> handleBackFromSetup()
        }
    }

    private fun sourceReceiptFor(d: SplitDraft): Receipt? =
        d.sourceReceiptId?.let { sid -> dataProvider()?.receipts?.find { it.id == sid } }

    private fun sourceItemsFor(d: SplitDraft): List<ReceiptItem> {
        val sid = d.sourceReceiptId ?: return emptyList()
        return dataProvider()?.items?.get(sid).orEmpty()
    }

    private fun renderSplitSetup() {
        val d = draft ?: return
        d.step = "setup"
        setPage("splitSetup")
        val b = frameProvider(
            activity.getString(R.string.split_setup_title),
            activity.getString(R.string.split_setup_subtitle),
            true
        ) { handleBackFromSetup() }

        val srcReceipt = sourceReceiptFor(d)
        val srcItems = sourceItemsFor(d)
        val verifiedSrcItems = srcItems.filter { it.verified && it.name.isNotBlank() && it.amount >= 0L }
        val unverifiedSrcItems = srcItems.filter { !it.verified || it.name.isBlank() || it.amount < 0L }

        if (d.sourceReceiptId != null) {
            activity.surfaceCard(b, R.color.surface, R.color.outline, 18, 14, 12, 12) { srcCard ->
                activity.addTo(srcCard, activity.eyebrowText(activity.getString(R.string.split_source_card_eyebrow), R.color.accent_lavender), 2)
                val titleLabel = srcReceipt?.merchant ?: d.sourceMerchantSnapshot
                val dateLabel = srcReceipt?.date ?: d.sourceDateSnapshot
                val totalVal = srcReceipt?.total ?: d.sourceTotalSnapshot ?: 0L
                activity.addTo(srcCard, activity.labelText(titleLabel, 15, true), 2)
                activity.addTo(
                    srcCard,
                    activity.labelText(
                        activity.getString(R.string.split_source_card_meta, dateLabel, formatMoney(totalVal)),
                        12,
                        false,
                        R.color.muted
                    ),
                    4
                )
                val itemNote = when {
                    srcItems.isEmpty() -> activity.getString(R.string.split_source_items_none)
                    unverifiedSrcItems.isEmpty() -> activity.getString(R.string.split_source_items_verified, verifiedSrcItems.size)
                    else -> activity.getString(R.string.split_source_items_mixed, verifiedSrcItems.size, unverifiedSrcItems.size)
                }
                srcCard.addView(
                    activity.labelText(
                        itemNote,
                        12,
                        false,
                        if (unverifiedSrcItems.isNotEmpty()) R.color.accent_gold else R.color.accent_mint
                    )
                )
            }
        }

        // Metadata card
        lateinit var titleField: ReceiptlyUi.FormField
        lateinit var dateField: ReceiptlyUi.FormField
        lateinit var totalField: ReceiptlyUi.FormField
        lateinit var updateModeCards: () -> Unit

        activity.surfaceCard(b, R.color.surface, R.color.outline, 20, 16, 14, 14) { metaCard ->
            titleField = activity.formField(
                metaCard,
                activity.getString(R.string.split_field_title),
                d.title,
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS,
                imeOptions = EditorInfo.IME_ACTION_NEXT,
                boxBgColorRes = R.color.card,
                gapDp = 10
            )
            val dateRow = activity.horizontal().apply { gravity = Gravity.CENTER_VERTICAL }
            dateField = activity.formField(
                metaCard,
                activity.getString(R.string.split_field_date),
                d.date,
                InputType.TYPE_CLASS_TEXT,
                imeOptions = EditorInfo.IME_ACTION_NEXT,
                boxBgColorRes = R.color.card,
                gapDp = 0,
                addToContainer = false
            )
            dateRow.addView(dateField.layout, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(8) })
            dateRow.addView(
                activity.compactIconButton(
                    R.drawable.ic_calendar,
                    R.color.accent_lavender,
                    R.color.card,
                    R.color.outline,
                    activity.getString(R.string.review_date_pick)
                ) {
                    val base = ReceiptLogic.date(dateField.text())?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                        ?: LocalDate.now()
                    DatePickerDialog(activity, { _, y, m, day ->
                        dateField.edit.setText(LocalDate.of(y, m + 1, day).toString())
                        d.dirty = true
                    }, base.year, base.monthValue - 1, base.dayOfMonth).show()
                }
            )
            activity.addTo(metaCard, dateRow, 10)

            totalField = activity.formField(
                metaCard,
                activity.getString(R.string.split_field_total),
                d.totalText,
                InputType.TYPE_CLASS_NUMBER,
                imeOptions = EditorInfo.IME_ACTION_NEXT,
                boxBgColorRes = R.color.card,
                gapDp = 0
            )
        }

        // Participants management card
        lateinit var participantHeading: TextView
        lateinit var participantErrorLabel: TextView
        lateinit var participantInput: ReceiptlyUi.FormField
        lateinit var participantChips: ChipGroup

        activity.surfaceCard(b, R.color.surface, R.color.outline, 20, 16, 14, 14) { partCard ->
            participantHeading = activity.labelText(
                activity.getString(R.string.split_participants_title, d.participants.size, SplitEngine.MAX_PARTICIPANTS),
                15,
                true
            )
            activity.addTo(partCard, participantHeading, 2)
            activity.addTo(
                partCard,
                activity.labelText(activity.getString(R.string.split_participants_hint), 12, false, R.color.muted),
                10
            )

            lateinit var addParticipantAction: () -> Unit
            val addRow = activity.horizontal().apply { gravity = Gravity.TOP }
            participantInput = activity.formField(
                partCard,
                activity.getString(R.string.split_participant_add_hint),
                "",
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS,
                imeOptions = EditorInfo.IME_ACTION_DONE,
                boxBgColorRes = R.color.card,
                gapDp = 0,
                addToContainer = false,
                onImeDone = { addParticipantAction() }
            )
            val addBtn = activity.primaryButton(
                activity.getString(R.string.split_participant_add_btn),
                R.color.lavender,
                R.drawable.ic_add
            ) {
                addParticipantAction()
            }.apply {
                minimumHeight = activity.dp(52)
                minHeight = activity.dp(52)
                setPadding(activity.dp(14), 0, activity.dp(14), 0)
            }
            addRow.addView(participantInput.layout, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(8) })
            addRow.addView(addBtn, LinearLayout.LayoutParams(-2, -2).apply { topMargin = activity.dp(4) })
            activity.addTo(partCard, addRow, 8)

            participantErrorLabel = activity.labelText("", 12, true, R.color.accent_coral).apply {
                visibility = View.GONE
            }
            activity.addTo(partCard, participantErrorLabel, 4)

            participantChips = ChipGroup(activity).apply {
                chipSpacingHorizontal = activity.dp(8)
                chipSpacingVertical = activity.dp(6)
            }
            partCard.addView(participantChips)

            fun refreshParticipants() {
                participantHeading.text = activity.getString(
                    R.string.split_participants_title,
                    d.participants.size,
                    SplitEngine.MAX_PARTICIPANTS
                )
                if (d.participants.size >= SplitEngine.MIN_PARTICIPANTS) {
                    participantErrorLabel.visibility = View.GONE
                }
                participantChips.removeAllViews()
                d.participants.forEachIndexed { index, name ->
                    val chip = Chip(activity).apply {
                        text = name
                        chipIcon = SplitBillSupport.initialsChipDrawable(activity, name, index)
                        isChipIconVisible = true
                        isCloseIconVisible = true
                        closeIconContentDescription = activity.getString(R.string.split_participant_remove_desc, name)
                        chipBackgroundColor = ColorStateList.valueOf(activity.color(R.color.card))
                        chipStrokeColor = ColorStateList.valueOf(activity.color(R.color.outline))
                        chipStrokeWidth = activity.dp(1).toFloat()
                        chipCornerRadius = activity.dp(14).toFloat()
                        setTextColor(activity.color(R.color.text))
                        closeIconTint = ColorStateList.valueOf(activity.color(R.color.muted))
                        setEnsureMinTouchTargetSize(true)
                        textSize = 13f
                        setOnCloseIconClickListener {
                            d.removeParticipantAt(index)
                            refreshParticipants()
                            updateModeCards()
                        }
                    }
                    participantChips.addView(chip)
                }
            }

            addParticipantAction = {
                val rawName = participantInput.text()
                when {
                    rawName.isBlank() -> {
                        participantInput.setError(activity.getString(R.string.split_err_participant_empty))
                    }
                    d.participants.size >= SplitEngine.MAX_PARTICIPANTS -> {
                        participantInput.setError(
                            activity.getString(R.string.split_err_participant_max, SplitEngine.MAX_PARTICIPANTS)
                        )
                    }
                    d.participants.any { it.equals(rawName, ignoreCase = true) } -> {
                        participantInput.setError(activity.getString(R.string.split_err_participant_dup))
                    }
                    else -> {
                        d.addParticipant(rawName)
                        participantInput.edit.setText("")
                        participantInput.setError(null)
                        refreshParticipants()
                        updateModeCards()
                    }
                }
            }

            refreshParticipants()
        }

        // Mode selector cards
        activity.addTo(b, activity.sectionHeading(activity.getString(R.string.split_mode_section)), 8)
        val modesContainer = activity.column()
        activity.addTo(b, modesContainer, 14)

        updateModeCards = {
            modesContainer.removeAllViews()
            val totalNow = ReceiptLogic.money(totalField.text())
            val countNow = d.participants.size
            val equalPreview = if (totalNow != null && totalNow > 0L && countNow >= SplitEngine.MIN_PARTICIPANTS) {
                val shares = SplitEngine.equal(totalNow, countNow)
                val minS = shares.min()
                val maxS = shares.max()
                if (minS == maxS) {
                    activity.getString(R.string.split_equal_preview, formatMoney(minS))
                } else {
                    activity.getString(R.string.split_equal_preview_range, formatMoney(minS), formatMoney(maxS))
                }
            } else null

            val modeSpecs = listOf(
                Triple("Equal", R.string.split_mode_equal, R.string.split_mode_equal_desc),
                Triple("Item", R.string.split_mode_item, R.string.split_mode_item_desc),
                Triple("Custom", R.string.split_mode_custom, R.string.split_mode_custom_desc)
            )
            modeSpecs.forEach { (key, titleRes, descRes) ->
                val selected = d.mode == key
                val card = activity.tappableCard(
                    16,
                    if (selected) R.color.card else R.color.surface,
                    if (selected) R.color.accent_lavender else R.color.outline,
                    if (selected) 2 else 1
                ) {
                    d.mode = key
                    d.dirty = true
                    updateModeCards()
                }
                val titleStr = activity.getString(titleRes)
                card.contentDescription = if (selected) {
                    activity.getString(
                        R.string.split_mode_selection_description,
                        titleStr,
                        activity.getString(R.string.split_mode_selected_badge)
                    )
                } else {
                    titleStr
                }
                val col = activity.column().apply {
                    setPadding(activity.dp(14), activity.dp(12), activity.dp(14), activity.dp(12))
                }
                val topRow = activity.horizontal()
                topRow.addView(
                    activity.labelText(titleStr, 15, true, if (selected) R.color.accent_lavender else R.color.text).apply {
                        setPadding(0, 0, 0, 0)
                    },
                    LinearLayout.LayoutParams(0, -2, 1f)
                )
                if (selected) {
                    topRow.addView(
                        activity.pillBadge(
                            activity.getString(R.string.split_mode_selected_badge),
                            R.color.accent_lavender,
                            R.color.lavender
                        )
                    )
                }
                activity.addTo(col, topRow, 4)
                col.addView(activity.labelText(activity.getString(descRes), 12, false, R.color.muted).apply {
                    setPadding(0, 0, 0, 0)
                })
                if (key == "Equal" && equalPreview != null) {
                    col.addView(activity.labelText(equalPreview, 12, true, R.color.accent_mint).apply {
                        setPadding(0, activity.dp(6), 0, 0)
                    })
                }
                if (key == "Item" && unverifiedSrcItems.isNotEmpty()) {
                    col.addView(
                        activity.labelText(
                            activity.getString(R.string.split_setup_item_unverified_note, unverifiedSrcItems.size),
                            12,
                            false,
                            R.color.accent_gold
                        ).apply { setPadding(0, activity.dp(6), 0, 0) }
                    )
                }
                card.addView(col, FrameLayout.LayoutParams(-1, -2))
                activity.addTo(modesContainer, card, 8)
            }
        }

        flushCurrentDraftInputs = {
            d.title = titleField.text()
            d.date = dateField.text()
            d.totalText = totalField.text()
        }

        val setupWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                d.dirty = true
                flushCurrentDraftInputs?.invoke()
                updateModeCards()
            }
            override fun afterTextChanged(s: Editable?) {}
        }
        titleField.edit.addTextChangedListener(setupWatcher)
        dateField.edit.addTextChangedListener(setupWatcher)
        totalField.edit.addTextChangedListener(setupWatcher)
        updateModeCards()

        activity.addTo(
            b,
            activity.primaryButton(activity.getString(R.string.split_continue_btn), R.color.lavender) {
                if (isBusy()) return@primaryButton
                flushCurrentDraftInputs?.invoke()
                var valid = true
                val titleVal = titleField.text()
                val dateVal = ReceiptLogic.date(dateField.text())
                val totalVal = ReceiptLogic.money(totalField.text())

                if (titleVal.isBlank()) {
                    titleField.setError(activity.getString(R.string.split_err_title_empty))
                    valid = false
                }
                if (dateVal == null) {
                    dateField.setError(activity.getString(R.string.split_err_date_invalid))
                    valid = false
                }
                if (totalVal == null || totalVal <= 0L) {
                    totalField.setError(activity.getString(R.string.split_err_total_invalid))
                    valid = false
                }
                if (d.participants.size !in SplitEngine.MIN_PARTICIPANTS..SplitEngine.MAX_PARTICIPANTS) {
                    participantErrorLabel.text = activity.getString(R.string.split_err_participants_min)
                    participantErrorLabel.visibility = View.VISIBLE
                    valid = false
                } else if (d.participants.distinctBy { it.lowercase(Locale.ROOT) }.size != d.participants.size) {
                    participantErrorLabel.text = activity.getString(R.string.split_err_participant_dup)
                    participantErrorLabel.visibility = View.VISIBLE
                    valid = false
                }
                if (!valid || dateVal == null || totalVal == null) return@primaryButton

                d.title = titleVal
                d.date = dateVal
                d.totalText = totalVal.toString()

                when (d.mode) {
                    "Equal" -> {
                        val amounts = SplitEngine.equal(totalVal, d.participants.size)
                        val snapshot = SplitBillSupport.buildSnapshotJson(
                            sourceMerchant = d.sourceMerchantSnapshot,
                            sourceDate = d.sourceDateSnapshot,
                            sourceTotal = d.sourceTotalSnapshot
                        )
                        lastDraftCalculation = DraftCalculation(amounts, snapshot)
                        renderSplitDraft()
                    }
                    "Item" -> {
                        if (!d.sourceItemsSeeded) {
                            // ONLY import verified source items automatically; unverified items require explicit user review.
                            verifiedSrcItems.forEach { item ->
                                d.itemLines.add(
                                    SplitItemDraft(
                                        name = item.name,
                                        amountText = item.amount.toString(),
                                        selected = mutableSetOf()
                                    )
                                )
                            }
                            d.sourceItemsSeeded = true
                        }
                        renderSplitItems()
                    }
                    "Custom" -> {
                        d.syncCustomSize()
                        renderSplitCustom()
                    }
                }
            },
            12
        )
    }

    private fun renderSplitItems() {
        val d = draft ?: return
        val total = ReceiptLogic.money(d.totalText) ?: return
        d.step = "items"
        setPage("splitItems")
        val b = frameProvider(
            activity.getString(R.string.split_items_title),
            activity.getString(R.string.split_items_subtitle, formatMoney(total)),
            true
        ) { handleBackFromSubstep("splitItems") }

        val srcReceipt = sourceReceiptFor(d)
        val srcItems = sourceItemsFor(d)
        val unverifiedSrcItems = srcItems.filter { !it.verified || it.name.isBlank() || it.amount < 0L }

        if (d.sourceReceiptId != null && unverifiedSrcItems.isNotEmpty()) {
            activity.surfaceCard(b, R.color.surface, R.color.accent_gold, 16, 14, 12, 12) { warnCard ->
                val top = activity.horizontal().apply { gravity = Gravity.TOP }
                top.addView(
                    activity.iconTile(R.drawable.ic_warning, R.color.accent_gold, R.color.gold, 34, 18),
                    LinearLayout.LayoutParams(activity.dp(34), activity.dp(34)).apply { marginEnd = activity.dp(10) }
                )
                val col = activity.column()
                activity.addTo(
                    col,
                    activity.labelText(
                        activity.getString(R.string.split_unverified_banner_title, unverifiedSrcItems.size),
                        13,
                        true,
                        R.color.accent_gold
                    ),
                    2
                )
                col.addView(activity.labelText(activity.getString(R.string.split_unverified_banner_desc), 12, false, R.color.text).apply {
                    setPadding(0, 0, 0, 0)
                })
                top.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
                activity.addTo(warnCard, top, 8)

                val actionRow = activity.horizontal()
                val reviewBtn = activity.outlinedButton(
                    activity.getString(R.string.split_action_review_unverified),
                    R.color.accent_gold,
                    R.color.accent_gold
                ) {
                    showUnverifiedItemsDialog(unverifiedSrcItems) {
                        renderSplitItems()
                    }
                }.apply {
                    minimumHeight = activity.dp(42)
                    minHeight = activity.dp(42)
                    textSize = 12f
                    setPadding(activity.dp(10), 0, activity.dp(10), 0)
                }
                actionRow.addView(reviewBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(6) })
                if (srcReceipt != null) {
                    val fixBtn = activity.outlinedButton(
                        activity.getString(R.string.split_action_fix_receipt),
                        R.color.outline,
                        R.color.text
                    ) {
                        clearDraft()
                        openReceiptEditor(srcReceipt)
                    }.apply {
                        minimumHeight = activity.dp(42)
                        minHeight = activity.dp(42)
                        textSize = 12f
                        setPadding(activity.dp(10), 0, activity.dp(10), 0)
                    }
                    actionRow.addView(fixBtn, LinearLayout.LayoutParams(0, -2, 1f))
                }
                activity.addTo(warnCard, actionRow, 4)
                warnCard.addView(
                    activity.textActionButton(activity.getString(R.string.split_action_switch_equal), R.color.accent_lavender) {
                        d.mode = "Equal"
                        renderSplitSetup()
                    }
                )
            }
        } else if (d.sourceReceiptId != null && srcItems.isEmpty()) {
            activity.statusBanner(
                b,
                R.drawable.ic_info,
                R.color.accent_lavender,
                R.color.lavender,
                activity.getString(R.string.split_no_source_items_title),
                activity.getString(R.string.split_no_source_items_desc),
                10
            )
            val quickRow = activity.horizontal()
            if (srcReceipt != null) {
                quickRow.addView(
                    activity.outlinedButton(activity.getString(R.string.split_action_fix_receipt), R.color.outline, R.color.text) {
                        clearDraft()
                        openReceiptEditor(srcReceipt)
                    }.apply {
                        minimumHeight = activity.dp(42)
                        minHeight = activity.dp(42)
                        textSize = 12f
                    },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(6) }
                )
            }
            quickRow.addView(
                activity.outlinedButton(activity.getString(R.string.split_action_switch_equal), R.color.accent_lavender, R.color.accent_lavender) {
                    d.mode = "Equal"
                    renderSplitSetup()
                }.apply {
                    minimumHeight = activity.dp(42)
                    minHeight = activity.dp(42)
                    textSize = 12f
                },
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            activity.addTo(b, quickRow, 12)
        }

        activity.addTo(b, activity.labelText(activity.getString(R.string.split_items_guide), 13, false, R.color.muted), 10)

        if (d.itemLines.isEmpty()) {
            d.itemLines.add(SplitItemDraft("", "", mutableSetOf()))
        }

        val itemsHolder = activity.column()
        activity.addTo(b, itemsHolder, 6)

        val addItemBtn = activity.outlinedButton(
            activity.getString(R.string.split_item_add_btn),
            R.color.accent_lavender,
            R.color.accent_lavender
        ) {
            if (d.itemLines.size < SplitEngine.MAX_LINES) {
                flushCurrentDraftInputs?.invoke()
                d.itemLines.add(SplitItemDraft("", "", mutableSetOf()))
                d.dirty = true
                renderSplitItems()
            }
        }
        activity.addTo(b, addItemBtn, 16)

        // Explicit adjustments section
        activity.addTo(b, activity.sectionHeading(activity.getString(R.string.split_adj_section)), 4)
        activity.addTo(b, activity.labelText(activity.getString(R.string.split_adj_note), 12, false, R.color.muted), 8)
        val adjustmentsHolder = activity.column()
        activity.addTo(b, adjustmentsHolder, 6)

        val addAdjRow = activity.horizontal()
        addAdjRow.addView(
            activity.outlinedButton(activity.getString(R.string.split_adj_add_fee), R.color.accent_lavender, R.color.accent_lavender) {
                if (d.adjustments.size < SplitEngine.MAX_FEES) {
                    flushCurrentDraftInputs?.invoke()
                    d.adjustments.add(SplitAdjustmentDraft(activity.getString(R.string.split_adj_default_fee), "", false))
                    d.dirty = true
                    renderSplitItems()
                }
            },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(6) }
        )
        addAdjRow.addView(
            activity.outlinedButton(activity.getString(R.string.split_adj_add_discount), R.color.accent_coral, R.color.accent_coral) {
                if (d.adjustments.size < SplitEngine.MAX_FEES) {
                    flushCurrentDraftInputs?.invoke()
                    d.adjustments.add(SplitAdjustmentDraft(activity.getString(R.string.split_adj_default_discount), "", true))
                    d.dirty = true
                    renderSplitItems()
                }
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        activity.addTo(b, addAdjRow, 14)

        val reconcileHolder = activity.column()
        activity.addTo(b, reconcileHolder, 12)

        data class ItemUiRow(
            val draftLine: SplitItemDraft,
            val nameField: ReceiptlyUi.FormField,
            val amountField: ReceiptlyUi.FormField,
            val selectWarning: TextView
        )

        data class AdjUiRow(
            val draftAdj: SplitAdjustmentDraft,
            val labelField: ReceiptlyUi.FormField,
            val amountField: ReceiptlyUi.FormField
        )

        val itemUiRows = mutableListOf<ItemUiRow>()
        val adjUiRows = mutableListOf<AdjUiRow>()

        fun updateReconciliation() {
            reconcileHolder.removeAllViews()
            val itemsSum = itemUiRows.sumOf { ReceiptLogic.money(it.nameField.let { _ -> it.amountField.text() }) ?: 0L }
            val feesSum = adjUiRows.filter { !it.draftAdj.isDiscount }.sumOf { ReceiptLogic.money(it.amountField.text()) ?: 0L }
            val discountsSum = adjUiRows.filter { it.draftAdj.isDiscount }.sumOf { ReceiptLogic.money(it.amountField.text()) ?: 0L }
            val computed = itemsSum + feesSum - discountsSum
            val diff = total - computed

            activity.surfaceCard(reconcileHolder, R.color.surface, R.color.outline, 18, 16, 14, 8) { recCard ->
                activity.addTo(recCard, activity.eyebrowText(activity.getString(R.string.split_reconcile_title), R.color.accent_lavender), 6)

                fun lineRow(labelStr: String, valStr: String, valColor: Int = R.color.text, bold: Boolean = false) {
                    val r = activity.horizontal()
                    r.addView(activity.labelText(labelStr, 13, bold, R.color.muted), LinearLayout.LayoutParams(0, -2, 1f))
                    r.addView(activity.labelText(valStr, 14, bold, valColor))
                    activity.addTo(recCard, r, 4)
                }

                lineRow(activity.getString(R.string.split_reconcile_items_sum), formatMoney(itemsSum))
                if (feesSum > 0L) lineRow(activity.getString(R.string.split_reconcile_fees_sum), activity.getString(R.string.split_amount_positive, formatMoney(feesSum)), R.color.accent_lavender)
                if (discountsSum > 0L) lineRow(activity.getString(R.string.split_reconcile_discounts_sum), activity.getString(R.string.split_amount_negative, formatMoney(discountsSum)), R.color.accent_coral)
                lineRow(activity.getString(R.string.split_reconcile_computed), formatMoney(computed), R.color.text, true)
                lineRow(activity.getString(R.string.split_reconcile_target), formatMoney(total), R.color.accent_lavender, true)

                val signedAdj = adjUiRows.map { row ->
                    val amt = ReceiptLogic.money(row.amountField.text()) ?: 0L
                    if (row.draftAdj.isDiscount) -amt else amt
                }
                val hasZeroSubWithAdj = itemsSum == 0L && signedAdj.any { it != 0L }
                val allLinesValid = itemUiRows.isNotEmpty() && itemUiRows.all {
                    it.nameField.text().isNotBlank() &&
                        ReceiptLogic.money(it.amountField.text()) != null &&
                        it.draftLine.selected.isNotEmpty()
                }
                val previewEngine = if (diff == 0L && allLinesValid && !hasZeroSubWithAdj) {
                    runCatching {
                        val lines = itemUiRows.map {
                            SplitEngine.Line(ReceiptLogic.money(it.amountField.text())!!, it.draftLine.selected.toSet())
                        }
                        SplitEngine.calculate(total, d.participants.size, lines, signedAdj)
                    }
                } else null

                val statusBox = activity.column().apply { setPadding(0, activity.dp(6), 0, 0) }
                when {
                    hasZeroSubWithAdj -> activity.statusBanner(
                        statusBox,
                        R.drawable.ic_warning,
                        R.color.accent_coral,
                        R.color.coral,
                        activity.getString(R.string.split_reconcile_zero_sub_title),
                        activity.getString(R.string.split_reconcile_zero_sub_desc),
                        0
                    )
                    diff != 0L -> activity.statusBanner(
                        statusBox,
                        R.drawable.ic_warning,
                        R.color.accent_gold,
                        R.color.gold,
                        activity.getString(R.string.split_reconcile_mismatch_title, formatMoney(abs(diff))),
                        activity.getString(R.string.split_reconcile_mismatch_desc),
                        0
                    )
                    previewEngine != null && previewEngine.isFailure -> activity.statusBanner(
                        statusBox,
                        R.drawable.ic_warning,
                        R.color.accent_coral,
                        R.color.coral,
                        activity.getString(R.string.split_reconcile_negative_title),
                        activity.getString(R.string.split_reconcile_negative_desc),
                        0
                    )
                    diff == 0L && allLinesValid -> activity.statusBanner(
                        statusBox,
                        R.drawable.ic_check,
                        R.color.accent_mint,
                        R.color.mint,
                        activity.getString(R.string.split_reconcile_ok_title),
                        activity.getString(R.string.split_reconcile_ok_desc),
                        0
                    )
                }
                if (statusBox.childCount > 0) {
                    recCard.addView(statusBox)
                }
            }
        }

        val chipBgStates = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(activity.tinted(R.color.lavender, 48), activity.color(R.color.card))
        )
        val chipStrokeStates = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(activity.color(R.color.accent_lavender), activity.color(R.color.outline))
        )
        val chipTextStates = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(activity.color(R.color.accent_lavender), activity.color(R.color.muted))
        )

        fun buildItemsAndAdjustmentsUi() {
            itemsHolder.removeAllViews()
            itemUiRows.clear()
            d.itemLines.forEachIndexed { idx, line ->
                activity.surfaceCard(itemsHolder, R.color.surface, R.color.outline, 18, 14, 12, 10) { cardBox ->
                    val topRow = activity.horizontal()
                    topRow.addView(
                        activity.labelText(activity.getString(R.string.split_item_header, idx + 1), 13, true, R.color.muted),
                        LinearLayout.LayoutParams(0, -2, 1f)
                    )
                    val allSelected = line.selected.size == d.participants.size && d.participants.isNotEmpty()
                    lateinit var toggleAllBtn: MaterialButton
                    toggleAllBtn = activity.textActionButton(
                        activity.getString(if (allSelected) R.string.split_item_clear_all else R.string.split_item_select_all),
                        R.color.accent_lavender
                    ) {
                        if (line.selected.size == d.participants.size) {
                            line.selected.clear()
                        } else {
                            line.selected.addAll(d.participants.indices)
                        }
                        d.dirty = true
                        flushCurrentDraftInputs?.invoke()
                        buildItemsAndAdjustmentsUi()
                    }
                    topRow.addView(toggleAllBtn)
                    if (d.itemLines.size > 1) {
                        topRow.addView(
                            activity.compactIconButton(
                                R.drawable.ic_delete,
                                R.color.accent_coral,
                                R.color.elevated,
                                R.color.outline,
                                activity.getString(R.string.split_item_remove_desc, idx + 1)
                            ) {
                                flushCurrentDraftInputs?.invoke()
                                d.itemLines.removeAt(idx)
                                d.dirty = true
                                buildItemsAndAdjustmentsUi()
                            }
                        )
                    }
                    activity.addTo(cardBox, topRow, 6)

                    val nameField = activity.formField(
                        cardBox,
                        activity.getString(R.string.split_item_name_hint),
                        line.name,
                        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS,
                        boxBgColorRes = R.color.card,
                        gapDp = 8
                    )
                    val amountField = activity.formField(
                        cardBox,
                        activity.getString(R.string.split_item_amount_hint),
                        line.amountText,
                        InputType.TYPE_CLASS_NUMBER,
                        boxBgColorRes = R.color.card,
                        gapDp = 8
                    )

                    activity.addTo(
                        cardBox,
                        activity.labelText(activity.getString(R.string.split_item_participants_label), 12, true, R.color.muted),
                        4
                    )

                    val selectWarning = activity.labelText(
                        activity.getString(R.string.split_item_need_participant),
                        11,
                        true,
                        R.color.accent_coral
                    ).apply {
                        visibility = if (line.selected.isEmpty()) View.VISIBLE else View.GONE
                    }

                    val chipGroup = ChipGroup(activity).apply {
                        chipSpacingHorizontal = activity.dp(6)
                        chipSpacingVertical = activity.dp(6)
                    }
                    d.participants.forEachIndexed { pIdx, pName ->
                        val chip = Chip(activity).apply {
                            text = pName
                            isCheckable = true
                            isChecked = pIdx in line.selected
                            chipIcon = SplitBillSupport.initialsChipDrawable(activity, pName, pIdx)
                            isChipIconVisible = true
                            isCheckedIconVisible = false
                            chipBackgroundColor = chipBgStates
                            chipStrokeColor = chipStrokeStates
                            chipStrokeWidth = activity.dp(1).toFloat()
                            chipCornerRadius = activity.dp(12).toFloat()
                            setTextColor(chipTextStates)
                            setEnsureMinTouchTargetSize(true)
                            textSize = 12f
                            setOnCheckedChangeListener { _, checked ->
                                if (checked) line.selected.add(pIdx) else line.selected.remove(pIdx)
                                d.dirty = true
                                selectWarning.visibility = if (line.selected.isEmpty()) View.VISIBLE else View.GONE
                                toggleAllBtn.text = activity.getString(
                                    if (line.selected.size == d.participants.size) R.string.split_item_clear_all else R.string.split_item_select_all
                                )
                                updateReconciliation()
                            }
                        }
                        chipGroup.addView(chip)
                    }
                    cardBox.addView(chipGroup)
                    cardBox.addView(selectWarning)

                    val watcher = object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                            line.name = nameField.text()
                            line.amountText = amountField.text()
                            d.dirty = true
                            updateReconciliation()
                        }
                        override fun afterTextChanged(s: Editable?) {}
                    }
                    nameField.edit.addTextChangedListener(watcher)
                    amountField.edit.addTextChangedListener(watcher)
                    itemUiRows.add(ItemUiRow(line, nameField, amountField, selectWarning))
                }
            }

            adjustmentsHolder.removeAllViews()
            adjUiRows.clear()
            d.adjustments.forEachIndexed { idx, adj ->
                activity.surfaceCard(adjustmentsHolder, R.color.surface, R.color.outline, 16, 14, 10, 8) { adjCard ->
                    val topRow = activity.horizontal()
                    topRow.addView(
                        activity.pillBadge(
                            activity.getString(if (adj.isDiscount) R.string.split_adj_discount_label else R.string.split_adj_fee_label),
                            if (adj.isDiscount) R.color.accent_coral else R.color.accent_lavender,
                            if (adj.isDiscount) R.color.coral else R.color.lavender
                        ),
                        LinearLayout.LayoutParams(-2, -2)
                    )
                    topRow.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
                    topRow.addView(
                        activity.compactIconButton(
                            R.drawable.ic_delete,
                            R.color.accent_coral,
                            R.color.elevated,
                            R.color.outline,
                            activity.getString(R.string.split_adj_remove_desc)
                        ) {
                            flushCurrentDraftInputs?.invoke()
                            d.adjustments.removeAt(idx)
                            d.dirty = true
                            buildItemsAndAdjustmentsUi()
                        }
                    )
                    activity.addTo(adjCard, topRow, 6)
                    val lblField = activity.formField(
                        adjCard,
                        activity.getString(R.string.split_adj_name_hint),
                        adj.label,
                        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS,
                        boxBgColorRes = R.color.card,
                        gapDp = 8
                    )
                    val amtField = activity.formField(
                        adjCard,
                        activity.getString(R.string.split_adj_amount_hint),
                        adj.amountText,
                        InputType.TYPE_CLASS_NUMBER,
                        boxBgColorRes = R.color.card,
                        gapDp = 0
                    )
                    val watcher = object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                            adj.label = lblField.text()
                            adj.amountText = amtField.text()
                            d.dirty = true
                            updateReconciliation()
                        }
                        override fun afterTextChanged(s: Editable?) {}
                    }
                    lblField.edit.addTextChangedListener(watcher)
                    amtField.edit.addTextChangedListener(watcher)
                    adjUiRows.add(AdjUiRow(adj, lblField, amtField))
                }
            }
            updateReconciliation()
        }

        flushCurrentDraftInputs = {
            itemUiRows.forEach {
                it.draftLine.name = it.nameField.text()
                it.draftLine.amountText = it.amountField.text()
            }
            adjUiRows.forEach {
                it.draftAdj.label = it.labelField.text()
                it.draftAdj.amountText = it.amountField.text()
            }
        }

        buildItemsAndAdjustmentsUi()

        activity.addTo(
            b,
            activity.primaryButton(activity.getString(R.string.ui_text_23), R.color.lavender) {
                if (isBusy()) return@primaryButton
                flushCurrentDraftInputs?.invoke()
                if (itemUiRows.isEmpty()) {
                    showMessage(activity.getString(R.string.split_err_items_empty))
                    return@primaryButton
                }
                var valid = true
                val engineLines = mutableListOf<SplitEngine.Line>()
                val lineNames = mutableListOf<String>()
                itemUiRows.forEach { row ->
                    val name = row.nameField.text()
                    val amt = ReceiptLogic.money(row.amountField.text())
                    if (name.isBlank()) {
                        row.nameField.setError(activity.getString(R.string.split_err_item_name))
                        valid = false
                    }
                    if (amt == null) {
                        row.amountField.setError(activity.getString(R.string.split_err_item_amount))
                        valid = false
                    }
                    if (row.draftLine.selected.isEmpty()) {
                        row.selectWarning.visibility = View.VISIBLE
                        valid = false
                    }
                    if (name.isNotBlank() && amt != null && row.draftLine.selected.isNotEmpty()) {
                        engineLines.add(SplitEngine.Line(amt, row.draftLine.selected.toSet()))
                        lineNames.add(name)
                    }
                }

                val signedAdj = mutableListOf<Long>()
                val adjSnapshots = mutableListOf<SplitBillSupport.SnapshotAdjustment>()
                adjUiRows.forEach { row ->
                    val rawAmt = row.amountField.text()
                    val amt = if (rawAmt.isBlank()) 0L else ReceiptLogic.money(rawAmt)
                    if (amt == null) {
                        row.amountField.setError(activity.getString(R.string.split_err_adj_amount))
                        valid = false
                    } else if (amt > 0L) {
                        val signed = if (row.draftAdj.isDiscount) -amt else amt
                        signedAdj.add(signed)
                        val defaultLbl = activity.getString(
                            if (row.draftAdj.isDiscount) R.string.split_adj_default_discount else R.string.split_adj_default_fee
                        )
                        adjSnapshots.add(
                            SplitBillSupport.SnapshotAdjustment(
                                label = row.labelField.text().ifBlank { defaultLbl },
                                amountSigned = signed
                            )
                        )
                    }
                }

                if (!valid) {
                    showMessage(activity.getString(R.string.split_err_fix_items))
                    return@primaryButton
                }

                val result = runCatching {
                    SplitEngine.calculate(total, d.participants.size, engineLines, signedAdj)
                }
                result.onSuccess { res ->
                    val snapshotItems = engineLines.mapIndexed { idx, line ->
                        SplitBillSupport.SnapshotItem(
                            name = lineNames[idx],
                            amount = line.amount,
                            participantIndices = line.selected.sorted(),
                            allocations = res.itemAllocations[idx]
                        )
                    }
                    val snapshot = SplitBillSupport.buildSnapshotJson(
                        sourceMerchant = d.sourceMerchantSnapshot,
                        sourceDate = d.sourceDateSnapshot,
                        sourceTotal = d.sourceTotalSnapshot,
                        items = snapshotItems,
                        adjustments = adjSnapshots,
                        feeAllocations = res.feeAllocations
                    )
                    lastDraftCalculation = DraftCalculation(res.obligations, snapshot)
                    renderSplitDraft()
                }.onFailure {
                    showMessage(activity.getString(R.string.split_err_fix_items))
                }
            },
            12
        )
    }

    private fun showUnverifiedItemsDialog(
        unverified: List<ReceiptItem>,
        onImported: () -> Unit
    ) {
        val d = draft ?: return
        val checked = BooleanArray(unverified.size) { idx ->
            unverified[idx].name.isNotBlank() && unverified[idx].amount >= 0L
        }
        val labels = unverified.map { item ->
            val reason = if (item.quantityMilli <= 0L) {
                activity.getString(R.string.split_unverified_qty_missing)
            } else {
                activity.getString(R.string.split_unverified_not_radar)
            }
            val meta = activity.getString(R.string.split_unverified_row_meta, formatMoney(item.amount), reason)
            activity.getString(
                R.string.split_unverified_row,
                item.name.ifBlank { activity.getString(R.string.display_name_missing) },
                meta
            )
        }.toTypedArray()

        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.split_unverified_dialog_title))
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setNegativeButton(activity.getString(R.string.ui_text_183), null)
            .setPositiveButton(activity.getString(R.string.split_unverified_import_btn)) { _, _ ->
                flushCurrentDraftInputs?.invoke()
                var added = 0
                unverified.forEachIndexed { idx, item ->
                    if (checked[idx] && d.itemLines.size < SplitEngine.MAX_LINES) {
                        if (d.itemLines.size == 1 && d.itemLines[0].name.isBlank() && d.itemLines[0].amountText.isBlank()) {
                            d.itemLines.clear()
                        }
                        d.itemLines.add(
                            SplitItemDraft(
                                name = item.name,
                                amountText = item.amount.toString(),
                                selected = mutableSetOf()
                            )
                        )
                        added++
                    }
                }
                if (added > 0) {
                    d.dirty = true
                    showMessage(activity.getString(R.string.split_unverified_imported_msg, added))
                    onImported()
                }
            }
            .show()
    }

    private fun renderSplitCustom() {
        val d = draft ?: return
        val total = ReceiptLogic.money(d.totalText) ?: return
        d.syncCustomSize()
        d.step = "custom"
        setPage("splitCustom")
        val b = frameProvider(
            activity.getString(R.string.split_custom_title),
            activity.getString(R.string.split_custom_subtitle, formatMoney(total)),
            true
        ) { handleBackFromSubstep("splitCustom") }

        val summaryHolder = activity.column()
        activity.addTo(b, summaryHolder, 12)

        val fields = mutableListOf<ReceiptlyUi.FormField>()

        fun updateSummary() {
            summaryHolder.removeAllViews()
            val allocated = fields.sumOf { ReceiptLogic.money(it.text()) ?: 0L }
            val remaining = total - allocated
            activity.surfaceCard(summaryHolder, R.color.surface, R.color.outline, 18, 16, 14, 0) { cardBox ->
                val row1 = activity.horizontal()
                row1.addView(
                    activity.labelText(activity.getString(R.string.split_custom_allocated), 13, false, R.color.muted),
                    LinearLayout.LayoutParams(0, -2, 1f)
                )
                row1.addView(activity.labelText(formatMoney(allocated), 16, true))
                activity.addTo(cardBox, row1, 4)

                val row2 = activity.horizontal()
                row2.addView(
                    activity.labelText(activity.getString(R.string.split_reconcile_target), 13, false, R.color.muted),
                    LinearLayout.LayoutParams(0, -2, 1f)
                )
                row2.addView(activity.labelText(formatMoney(total), 15, true, R.color.accent_lavender))
                activity.addTo(cardBox, row2, 8)

                val (msg, tintRes, fillRes, iconRes) = when {
                    remaining == 0L -> listOf(
                        activity.getString(R.string.split_custom_exact),
                        R.color.accent_mint,
                        R.color.mint,
                        R.drawable.ic_check
                    )
                    remaining > 0L -> listOf(
                        activity.getString(R.string.split_custom_remaining, formatMoney(remaining)),
                        R.color.accent_gold,
                        R.color.gold,
                        R.drawable.ic_warning
                    )
                    else -> listOf(
                        activity.getString(R.string.split_custom_excess, formatMoney(-remaining)),
                        R.color.accent_coral,
                        R.color.coral,
                        R.drawable.ic_warning
                    )
                }
                val badgeRow = activity.horizontal().apply {
                    background = GradientDrawable().apply {
                        setColor(activity.tinted(fillRes as Int, 26))
                        cornerRadius = activity.dp(12).toFloat()
                    }
                    setPadding(activity.dp(10), activity.dp(8), activity.dp(10), activity.dp(8))
                }
                badgeRow.addView(
                    ImageView(activity).apply {
                        setImageResource(iconRes as Int)
                        imageTintList = ColorStateList.valueOf(activity.color(tintRes as Int))
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    },
                    LinearLayout.LayoutParams(activity.dp(18), activity.dp(18)).apply { marginEnd = activity.dp(8) }
                )
                badgeRow.addView(activity.labelText(msg as String, 12, true, tintRes as Int))
                cardBox.addView(badgeRow)
            }
        }

        d.participants.forEachIndexed { idx, name ->
            activity.surfaceCard(b, R.color.surface, R.color.outline, 16, 14, 12, 8) { pCard ->
                val head = activity.horizontal()
                head.addView(
                    SplitBillSupport.avatarBadge(activity, name, idx, null, 34),
                    LinearLayout.LayoutParams(activity.dp(34), activity.dp(34)).apply { marginEnd = activity.dp(10) }
                )
                head.addView(activity.labelText(name, 15, true), LinearLayout.LayoutParams(0, -2, 1f))
                activity.addTo(pCard, head, 8)

                val f = activity.formField(
                    pCard,
                    activity.getString(R.string.split_custom_input_hint, name),
                    d.customAmounts.getOrElse(idx) { "" },
                    InputType.TYPE_CLASS_NUMBER,
                    imeOptions = if (idx == d.participants.lastIndex) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NEXT,
                    boxBgColorRes = R.color.card,
                    gapDp = 0
                )
                f.edit.addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        d.customAmounts[idx] = f.text()
                        d.dirty = true
                        updateSummary()
                    }
                    override fun afterTextChanged(s: Editable?) {}
                })
                fields.add(f)
            }
        }

        flushCurrentDraftInputs = {
            fields.forEachIndexed { idx, f ->
                if (idx in d.customAmounts.indices) d.customAmounts[idx] = f.text()
            }
        }

        updateSummary()

        activity.addTo(
            b,
            activity.primaryButton(activity.getString(R.string.ui_text_23), R.color.lavender) {
                if (isBusy()) return@primaryButton
                flushCurrentDraftInputs?.invoke()
                var valid = true
                val parsedValues = mutableListOf<Long>()
                fields.forEach { f ->
                    val rawVal = f.text()
                    val v = if (rawVal.isBlank()) 0L else ReceiptLogic.money(rawVal)
                    if (v == null || v < 0L) {
                        f.setError(activity.getString(R.string.split_custom_err_invalid))
                        valid = false
                    } else {
                        parsedValues.add(v)
                    }
                }
                if (!valid) return@primaryButton
                val sum = parsedValues.sum()
                if (sum != total) {
                    showMessage(
                        activity.getString(
                            R.string.split_custom_err_mismatch,
                            formatMoney(sum),
                            formatMoney(total)
                        )
                    )
                    return@primaryButton
                }
                val verified = SplitEngine.custom(total, parsedValues)
                val snapshot = SplitBillSupport.buildSnapshotJson(
                    sourceMerchant = d.sourceMerchantSnapshot,
                    sourceDate = d.sourceDateSnapshot,
                    sourceTotal = d.sourceTotalSnapshot
                )
                lastDraftCalculation = DraftCalculation(verified, snapshot)
                renderSplitDraft()
            },
            12
        )
    }

    private fun recomputeDraftCalculationFromState(d: SplitDraft): Boolean {
        val total = ReceiptLogic.money(d.totalText) ?: return false
        if (d.participants.size !in SplitEngine.MIN_PARTICIPANTS..SplitEngine.MAX_PARTICIPANTS) return false
        return when (d.mode) {
            "Equal" -> {
                val amounts = SplitEngine.equal(total, d.participants.size)
                val snapshot = SplitBillSupport.buildSnapshotJson(
                    d.sourceMerchantSnapshot,
                    d.sourceDateSnapshot,
                    d.sourceTotalSnapshot
                )
                lastDraftCalculation = DraftCalculation(amounts, snapshot)
                true
            }
            "Custom" -> {
                val values = d.customAmounts.map { if (it.isBlank()) 0L else (ReceiptLogic.money(it) ?: return false) }
                if (values.size != d.participants.size || values.sum() != total) return false
                val snapshot = SplitBillSupport.buildSnapshotJson(
                    d.sourceMerchantSnapshot,
                    d.sourceDateSnapshot,
                    d.sourceTotalSnapshot
                )
                lastDraftCalculation = DraftCalculation(values, snapshot)
                true
            }
            "Item" -> {
                val lines = d.itemLines.map { line ->
                    val amt = ReceiptLogic.money(line.amountText) ?: return false
                    if (line.name.isBlank() || line.selected.isEmpty()) return false
                    SplitEngine.Line(amt, line.selected.toSet())
                }
                val signedAdj = mutableListOf<Long>()
                val adjSnapshots = mutableListOf<SplitBillSupport.SnapshotAdjustment>()
                d.adjustments.forEach { adj ->
                    val amt = if (adj.amountText.isBlank()) 0L else (ReceiptLogic.money(adj.amountText) ?: return false)
                    if (amt > 0L) {
                        val signed = if (adj.isDiscount) -amt else amt
                        signedAdj.add(signed)
                        adjSnapshots.add(SplitBillSupport.SnapshotAdjustment(adj.label, signed))
                    }
                }
                val res = runCatching { SplitEngine.calculate(total, d.participants.size, lines, signedAdj) }.getOrNull()
                    ?: return false
                val snapshotItems = lines.mapIndexed { idx, line ->
                    SplitBillSupport.SnapshotItem(
                        name = d.itemLines[idx].name,
                        amount = line.amount,
                        participantIndices = line.selected.sorted(),
                        allocations = res.itemAllocations[idx]
                    )
                }
                val snapshot = SplitBillSupport.buildSnapshotJson(
                    d.sourceMerchantSnapshot,
                    d.sourceDateSnapshot,
                    d.sourceTotalSnapshot,
                    snapshotItems,
                    adjSnapshots,
                    res.feeAllocations
                )
                lastDraftCalculation = DraftCalculation(res.obligations, snapshot)
                true
            }
            else -> false
        }
    }

    private fun renderSplitDraft() {
        val d = draft ?: return
        val total = ReceiptLogic.money(d.totalText) ?: return
        val calc = lastDraftCalculation ?: return
        if (calc.amounts.size != d.participants.size || calc.amounts.sum() != total) return

        d.step = "draft"
        setPage("splitDraft")
        flushCurrentDraftInputs = null

        val b = frameProvider(
            activity.getString(R.string.split_draft_title),
            d.title,
            true
        ) { handleBackFromSubstep("splitDraft") }

        // Lavender review hero
        activity.surfaceCard(b, R.color.lavender, null, 22, 18, 16, 12) { hero ->
            activity.addTo(hero, activity.eyebrowText(activity.getString(R.string.split_draft_eyebrow), R.color.ink).apply {
                alpha = 0.72f
            }, 4)
            activity.addTo(hero, activity.labelText(d.title, 20, true, R.color.ink).apply {
                letterSpacing = -0.02f
            }, 2)
            activity.addTo(hero, activity.labelText(formatMoney(total), 32, true, R.color.ink).apply {
                setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL))
                maxLines = 1
                TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 22, 32, 1, TypedValue.COMPLEX_UNIT_SP)
            }, 4)
            val meta = activity.getString(
                R.string.split_draft_meta,
                d.date,
                d.participants.size,
                SplitBillSupport.modeDisplayName(activity, d.mode)
            )
            hero.addView(activity.labelText(meta, 13, false, R.color.ink).apply { alpha = 0.85f })
        }

        // Source card
        activity.surfaceCard(b, R.color.surface, R.color.outline, 16, 14, 10, 12) { srcBox ->
            val srcText = if (d.sourceReceiptId != null) {
                activity.getString(R.string.split_draft_receipt_source, d.sourceMerchantSnapshot, d.sourceDateSnapshot)
            } else {
                activity.getString(R.string.split_draft_manual_source)
            }
            srcBox.addView(activity.labelText(srcText, 12, false, R.color.muted))
        }

        // Obligations
        activity.addTo(b, activity.sectionHeading(activity.getString(R.string.split_detail_obligations_title)), 6)
        d.participants.forEachIndexed { idx, name ->
            activity.surfaceCard(b, R.color.surface, R.color.outline, 16, 14, 12, 8) { pCard ->
                val row = activity.horizontal()
                row.addView(
                    SplitBillSupport.avatarBadge(activity, name, idx, null, 38),
                    LinearLayout.LayoutParams(activity.dp(38), activity.dp(38)).apply { marginEnd = activity.dp(12) }
                )
                row.addView(
                    activity.labelText(name, 15, true).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(8) }
                )
                row.addView(activity.labelText(formatMoney(calc.amounts[idx]), 16, true, R.color.accent_lavender))
                pCard.addView(row)
            }
        }

        val parsedSnap = SplitBillSupport.parseSnapshot(activity, calc.snapshot.toString())
        if (parsedSnap.items.isNotEmpty() || parsedSnap.adjustments.isNotEmpty()) {
            renderSnapshotDetailsSection(b, parsedSnap, d.participants)
        }

        activity.statusBanner(
            b,
            R.drawable.ic_check,
            R.color.accent_mint,
            R.color.mint,
            activity.getString(R.string.split_draft_total_check, formatMoney(calc.amounts.sum())),
            activity.getString(R.string.ui_text_14),
            12
        )

        lateinit var saveBtn: MaterialButton
        saveBtn = activity.primaryButton(activity.getString(R.string.split_draft_save_btn), R.color.lavender) {
            if (isBusy()) return@primaryButton
            if (d.savedBillId != null) {
                showMessage(activity.getString(R.string.split_draft_already_saved))
                return@primaryButton
            }
            val owner = ownerProvider() ?: return@primaryButton
            if (calc.amounts.sum() != total) return@primaryButton

            saveBtn.isEnabled = false
            saveBtn.text = activity.getString(R.string.split_draft_saving)

            val newBillId = d.draftId
            val bill = Bill().apply {
                id = newBillId
                this.owner = owner
                title = d.title
                date = d.date
                this.total = total
                mode = d.mode
                sourceReceipt = d.sourceReceiptId.orEmpty()
                snapshot = calc.snapshot.toString()
                created = System.currentTimeMillis()
            }
            val people = d.participants.mapIndexed { idx, name ->
                Person().apply {
                    id = newId()
                    this.owner = owner
                    billId = bill.id
                    this.name = name
                    amount = calc.amounts[idx]
                    paid = false
                    position = idx
                }
            }
            mutate(
                { it.saveBill(bill, people) },
                {
                    d.savedBillId = bill.id
                    clearDraft()
                    switchToSplitTab()
                    billDetail(bill.id)
                },
                {
                    saveBtn.isEnabled = true
                    saveBtn.text = activity.getString(R.string.split_draft_save_btn)
                }
            )
        }
        activity.addTo(b, saveBtn, 8)
        activity.addTo(
            b,
            activity.outlinedButton(activity.getString(R.string.split_draft_edit_btn), R.color.outline, R.color.text) {
                if (!isBusy()) handleBackFromSubstep("splitDraft")
            },
            10
        )
    }

    fun billDetail(id: String) {
        val d = dataProvider() ?: return
        val bill = d.bills.find { it.id == id } ?: return
        val people = d.people[id].orEmpty().sortedBy { it.position }
        activeBillId = id
        setPage("bill")

        val b = frameProvider(
            activity.getString(R.string.split_detail_title),
            bill.date,
            true
        ) {
            activeBillId = null
            switchToSplitTab()
            renderBillsHistory()
        }

        val paidCount = people.count { it.paid }
        val totalCount = people.size
        val paidAmount = people.filter { it.paid }.sumOf { it.amount }
        val (statusLabel, statusFg, statusBg) = when {
            totalCount > 0 && paidCount == totalCount -> Triple(
                activity.getString(R.string.split_status_paid),
                R.color.accent_mint,
                R.color.mint
            )
            paidCount > 0 -> Triple(
                activity.getString(R.string.split_status_partial),
                R.color.accent_gold,
                R.color.gold
            )
            else -> Triple(
                activity.getString(R.string.split_status_unpaid),
                R.color.accent_coral,
                R.color.coral
            )
        }

        // Lavender Hero Summary
        activity.surfaceCard(b, R.color.lavender, null, 22, 18, 16, 12) { hero ->
            val topRow = activity.horizontal()
            topRow.addView(
                activity.eyebrowText(activity.getString(R.string.split_detail_eyebrow), R.color.ink).apply { alpha = 0.72f },
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            topRow.addView(
                TextView(activity).apply {
                    text = statusLabel
                    textSize = 11f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(activity.color(R.color.paper))
                    setPadding(activity.dp(9), activity.dp(3), activity.dp(9), activity.dp(3))
                    background = GradientDrawable().apply {
                        setColor(activity.color(R.color.ink))
                        cornerRadius = activity.dp(10).toFloat()
                    }
                }
            )
            activity.addTo(hero, topRow, 4)

            activity.addTo(hero, activity.labelText(bill.title, 20, true, R.color.ink).apply {
                letterSpacing = -0.02f
            }, 2)
            activity.addTo(hero, activity.labelText(formatMoney(bill.total), 32, true, R.color.ink).apply {
                setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL))
                maxLines = 1
                TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 22, 32, 1, TypedValue.COMPLEX_UNIT_SP)
            }, 4)
            activity.addTo(
                hero,
                activity.labelText(
                    activity.getString(
                        R.string.split_draft_meta,
                        bill.date,
                        totalCount,
                        SplitBillSupport.modeDisplayName(activity, bill.mode)
                    ),
                    13,
                    false,
                    R.color.ink
                ).apply { alpha = 0.85f },
                10
            )

            val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = maxOf(1, totalCount)
                this.progress = paidCount
                progressTintList = ColorStateList.valueOf(activity.color(R.color.ink))
                progressBackgroundTintList = ColorStateList.valueOf(activity.tinted(R.color.ink, 55))
            }
            hero.addView(progress, LinearLayout.LayoutParams(-1, activity.dp(6)).apply { bottomMargin = activity.dp(6) })
            hero.addView(
                activity.labelText(
                    activity.getString(R.string.split_detail_progress, paidCount, totalCount, formatMoney(paidAmount)),
                    12,
                    true,
                    R.color.ink
                ).apply { alpha = 0.88f }
            )
        }

        val parsedSnap = SplitBillSupport.parseSnapshot(activity, bill.snapshot)

        // Source receipt status
        if (bill.sourceReceipt.isBlank()) {
            activity.surfaceCard(b, R.color.surface, R.color.outline, 16, 14, 10, 10) { srcBox ->
                srcBox.addView(activity.labelText(activity.getString(R.string.split_draft_manual_source), 12, false, R.color.muted))
            }
        } else {
            val sourceReceipt = d.receipts.find { it.id == bill.sourceReceipt }
            if (sourceReceipt != null) {
                val srcCard = activity.tappableCard(16, R.color.surface, R.color.outline, 1) {
                    if (!isBusy()) openReceiptDetail(sourceReceipt.id)
                }
                val row = activity.horizontal().apply {
                    setPadding(activity.dp(14), activity.dp(12), activity.dp(12), activity.dp(12))
                }
                row.addView(
                    activity.iconTile(R.drawable.ic_receipt, R.color.accent_gold, R.color.gold, 36, 18),
                    LinearLayout.LayoutParams(activity.dp(36), activity.dp(36)).apply { marginEnd = activity.dp(10) }
                )
                val col = activity.column()
                col.addView(
                    activity.labelText(
                        activity.getString(R.string.split_detail_source_active, sourceReceipt.merchant, sourceReceipt.date),
                        13,
                        true
                    ).apply { setPadding(0, 0, 0, activity.dp(1)) }
                )
                col.addView(activity.labelText(activity.getString(R.string.split_detail_source_tap), 12, false, R.color.accent_gold).apply {
                    setPadding(0, 0, 0, 0)
                })
                col.addView(activity.labelText(activity.getString(R.string.split_detail_source_snapshot_note), 11, false, R.color.muted).apply {
                    setPadding(0, activity.dp(2), 0, 0)
                })
                row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(
                    ImageView(activity).apply {
                        setImageResource(R.drawable.ic_chevron_right)
                        imageTintList = ColorStateList.valueOf(activity.color(R.color.muted))
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    },
                    LinearLayout.LayoutParams(activity.dp(18), activity.dp(18))
                )
                srcCard.addView(row, FrameLayout.LayoutParams(-1, -2))
                activity.addTo(b, srcCard, 10)
            } else {
                val deletedMsg = if (parsedSnap.sourceMerchant.isNotBlank()) {
                    activity.getString(
                        R.string.split_detail_source_deleted_with_snap,
                        parsedSnap.sourceMerchant,
                        parsedSnap.sourceDate
                    )
                } else {
                    activity.getString(R.string.ui_text_15)
                }
                activity.statusBanner(
                    b,
                    R.drawable.ic_info,
                    R.color.accent_gold,
                    R.color.gold,
                    activity.getString(R.string.split_detail_source_deleted_title),
                    deletedMsg,
                    10
                )
            }
        }

        // Manual status disclaimer
        activity.statusBanner(
            b,
            R.drawable.ic_info,
            statusFg,
            statusBg,
            activity.getString(R.string.split_detail_obligations_title),
            activity.getString(R.string.ui_text_14),
            12
        )

        // Participant obligation rows
        val scrollParent = b.parent as? ScrollView
        people.forEachIndexed { idx, person ->
            activity.surfaceCard(b, R.color.surface, R.color.outline, 16, 14, 12, 8) { pCard ->
                val row = activity.horizontal()
                row.addView(
                    SplitBillSupport.avatarBadge(activity, person.name, idx, person.paid, 40),
                    LinearLayout.LayoutParams(activity.dp(40), activity.dp(40)).apply { marginEnd = activity.dp(12) }
                )
                val col = activity.column()
                col.addView(activity.labelText(person.name, 15, true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, 0, 0, activity.dp(2))
                })
                col.addView(
                    activity.pillBadge(
                        activity.getString(if (person.paid) R.string.split_detail_paid_badge else R.string.split_detail_unpaid_badge),
                        if (person.paid) R.color.accent_mint else R.color.muted,
                        if (person.paid) R.color.mint else R.color.outline
                    ),
                    LinearLayout.LayoutParams(-2, -2)
                )
                row.addView(col, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(8) })
                row.addView(
                    activity.labelText(
                        formatMoney(person.amount),
                        16,
                        true,
                        if (person.paid) R.color.accent_mint else R.color.accent_lavender
                    )
                )
                activity.addTo(pCard, row, 6)

                val switchRow = activity.horizontal()
                switchRow.addView(
                    activity.labelText(activity.getString(R.string.split_detail_mark_paid), 13, false, R.color.muted),
                    LinearLayout.LayoutParams(0, -2, 1f)
                )
                val paidSwitch = MaterialSwitch(activity).apply {
                    isChecked = person.paid
                    contentDescription = activity.getString(
                        R.string.split_detail_paid_switch_description,
                        person.name,
                        activity.getString(R.string.split_detail_mark_paid)
                    )
                    thumbTintList = ColorStateList(
                        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                        intArrayOf(activity.color(R.color.ink), activity.color(R.color.muted))
                    )
                    trackTintList = ColorStateList(
                        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                        intArrayOf(activity.color(R.color.mint), activity.color(R.color.elevated))
                    )
                    setOnCheckedChangeListener { _, checked ->
                        if (!isBusy() && person.paid != checked) {
                            pendingScrollY = scrollParent?.scrollY ?: 0
                            person.paid = checked
                            mutate(
                                { it.dao.updatePerson(person) },
                                { billDetail(id) },
                                { person.paid = !checked }
                            )
                        }
                    }
                }
                switchRow.addView(paidSwitch)
                pCard.addView(switchRow)
            }
        }

        if (parsedSnap.items.isNotEmpty() || parsedSnap.adjustments.isNotEmpty()) {
            renderSnapshotDetailsSection(b, parsedSnap, people.map { it.name })
        }

        activity.addTo(
            b,
            activity.primaryButton(activity.getString(R.string.ui_text_13), R.color.lavender, R.drawable.ic_share) {
                val shareText = SplitBillSupport.formatShareText(activity, bill, people, formatMoney)
                activity.startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareText),
                        activity.getString(R.string.split_detail_share_chooser)
                    )
                )
            },
            8
        )

        activity.addTo(
            b,
            activity.destructiveButton(activity.getString(R.string.split_detail_delete_btn), R.drawable.ic_delete) {
                MaterialAlertDialogBuilder(activity)
                    .setTitle(activity.getString(R.string.split_detail_delete_title))
                    .setMessage(activity.getString(R.string.split_detail_delete_desc))
                    .setNegativeButton(activity.getString(R.string.ui_text_183), null)
                    .setPositiveButton(activity.getString(R.string.ui_text_94)) { _, _ ->
                        mutate(
                            { it.dao.deleteBill(it.owner, id) },
                            {
                                activeBillId = null
                                renderBillsHistory()
                            },
                            {}
                        )
                    }
                    .show()
            },
            12
        )

        if (pendingScrollY > 0 && scrollParent != null) {
            val targetY = pendingScrollY
            pendingScrollY = 0
            scrollParent.post { scrollParent.scrollTo(0, targetY) }
        }
    }

    private fun renderSnapshotDetailsSection(
        box: LinearLayout,
        snapshot: SplitBillSupport.ParsedSnapshot,
        participantNames: List<String>
    ) {
        activity.addTo(box, activity.sectionHeading(activity.getString(R.string.split_detail_allocations_title)), 8)
        activity.surfaceCard(box, R.color.surface, R.color.outline, 18, 14, 12, 12) { detailCard ->
            snapshot.items.forEachIndexed { idx, item ->
                val topRow = activity.horizontal()
                topRow.addView(
                    activity.labelText(item.name, 14, true).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(8) }
                )
                topRow.addView(activity.labelText(formatMoney(item.amount), 14, true))
                activity.addTo(detailCard, topRow, 2)

                val allocParts = item.participantIndices.mapNotNull { pIdx ->
                    val pName = participantNames.getOrNull(pIdx) ?: return@mapNotNull null
                    val pAmt = item.allocations.getOrNull(pIdx)
                    if (pAmt != null) activity.getString(R.string.split_detail_allocated_amount, pName, formatMoney(pAmt)) else pName
                }
                if (allocParts.isNotEmpty()) {
                    activity.addTo(
                        detailCard,
                        activity.labelText(allocParts.joinToString(activity.getString(R.string.display_dot_separator)), 12, false, R.color.muted),
                        if (idx == snapshot.items.lastIndex && snapshot.adjustments.isEmpty()) 0 else 8
                    )
                }
            }
            if (snapshot.adjustments.isNotEmpty()) {
                if (snapshot.items.isNotEmpty()) {
                    activity.addTo(
                        detailCard,
                        activity.eyebrowText(activity.getString(R.string.split_detail_adjustments_title), R.color.accent_lavender),
                        4
                    )
                }
                snapshot.adjustments.forEachIndexed { idx, adj ->
                    val row = activity.horizontal()
                    row.addView(
                        activity.labelText(adj.label, 13, false, R.color.muted),
                        LinearLayout.LayoutParams(0, -2, 1f)
                    )
                    val amtText = if (adj.amountSigned >= 0L) {
                        activity.getString(R.string.split_amount_positive, formatMoney(adj.amountSigned))
                    } else {
                        activity.getString(R.string.split_amount_negative, formatMoney(-adj.amountSigned))
                    }
                    row.addView(
                        activity.labelText(
                            amtText,
                            13,
                            true,
                            if (adj.amountSigned >= 0L) R.color.accent_lavender else R.color.accent_coral
                        )
                    )
                    activity.addTo(detailCard, row, if (idx == snapshot.adjustments.lastIndex) 0 else 4)
                }
            }
        }
    }
}
