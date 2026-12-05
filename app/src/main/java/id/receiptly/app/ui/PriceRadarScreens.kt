package id.receiptly.app.ui

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import id.receiptly.app.R
import id.receiptly.app.data.Basket
import id.receiptly.app.data.ProductGroupConflictException
import id.receiptly.app.data.Workspace
import id.receiptly.app.domain.PriceIntelligenceLogic
import id.receiptly.app.domain.ShoppingLogic
import id.receiptly.app.ui.ReceiptlyUi.addTo
import id.receiptly.app.ui.ReceiptlyUi.color
import id.receiptly.app.ui.ReceiptlyUi.column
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
import id.receiptly.app.ui.ReceiptlyUi.secondaryButton
import id.receiptly.app.ui.ReceiptlyUi.sectionHeading
import id.receiptly.app.ui.ReceiptlyUi.statusBanner
import id.receiptly.app.ui.ReceiptlyUi.surfaceCard
import id.receiptly.app.ui.ReceiptlyUi.tinted
import org.json.JSONObject
import java.util.Locale

class PriceRadarCoordinator(
    private val activity: AppCompatActivity,
    private val dataProvider: () -> Workspace.Data?,
    private val ownerProvider: () -> String?,
    private val isBusy: () -> Boolean,
    private val frameProvider: (title: String, subtitle: String, subpage: Boolean, onBack: (() -> Unit)?) -> LinearLayout,
    private val workAction: (action: (Workspace) -> Any, onSuccess: () -> Unit, onFailure: (Throwable) -> Unit) -> Unit,
    private val setPage: (String) -> Unit,
    private val openShoppingHome: () -> Unit,
    private val openReceiptDetail: (String) -> Unit,
    private val openScanMenu: () -> Unit,
    private val openItemEditorWithHistory: (Basket, ShoppingHistoryEntry) -> Unit,
    private val openCreateListScreen: () -> Unit,
    private val formatMoney: (Long) -> String,
    private val showMessage: (String) -> Unit
) {
    companion object {
        const val FILTER_ALL = "all"
        const val FILTER_GROUPED = "grouped"
        const val FILTER_SINGLE = "single"
    }

    private var query: String = ""
    private var activeFilter: String = FILTER_ALL
    private var selectedEntryKey: String? = null
    private var flushInputs: (() -> Unit)? = null

    fun clearAll() {
        query = ""
        activeFilter = FILTER_ALL
        selectedEntryKey = null
        flushInputs = null
    }

    fun saveInstanceState(out: Bundle, currentPage: String) {
        val owner = ownerProvider() ?: return
        if (currentPage !in setOf("price", "priceDetail")) return
        flushInputs?.invoke()
        val json = JSONObject().apply {
            put("owner", owner)
            put("step", currentPage)
            put("query", query)
            put("filter", activeFilter)
            put("selectedEntryKey", selectedEntryKey.orEmpty())
        }.toString()
        out.putString("priceRadarStateJson", json)
    }

    fun restoreState(rawJson: String): Boolean {
        val owner = ownerProvider() ?: return false
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return false
        if (obj.optString("owner") != owner) return false
        query = obj.optString("query")
        activeFilter = obj.optString("filter", FILTER_ALL)
        selectedEntryKey = obj.optString("selectedEntryKey").takeIf { it.isNotBlank() }
        val step = obj.optString("step", "price")
        return if (step == "priceDetail" && selectedEntryKey != null) {
            renderPriceDetail(selectedEntryKey!!)
            true
        } else {
            renderPriceRadarList()
            true
        }
    }

    fun openPriceRadar() {
        clearAll()
        renderPriceRadarList()
    }

    fun handleBackFromDetail() {
        selectedEntryKey = null
        renderPriceRadarList()
    }

    fun handleBackFromList() {
        clearAll()
        openShoppingHome()
    }

    private fun deriveAllObservations(d: Workspace.Data): List<PriceIntelligenceLogic.Observation> {
        val owner = ownerProvider().orEmpty()
        return PriceIntelligenceLogic.deriveObservations(
            owner = owner,
            receipts = d.receipts.map {
                PriceIntelligenceLogic.ReceiptRecord(it.id, it.owner, it.merchant, it.date, it.created)
            },
            itemsByReceipt = d.items.mapValues { entry ->
                entry.value.map {
                    PriceIntelligenceLogic.ReceiptLineRecord(
                        it.id, it.owner, it.receiptId, it.name, it.quantityMilli, it.unit, it.amount, it.verified
                    )
                }
            }
        )
    }

    private fun buildEntries(
        d: Workspace.Data,
        observations: List<PriceIntelligenceLogic.Observation>
    ): List<PriceIntelligenceLogic.RadarEntry> {
        val owner = ownerProvider().orEmpty()
        return PriceIntelligenceLogic.buildRadarEntries(
            owner = owner,
            observations = observations,
            groups = d.productGroups.map {
                PriceIntelligenceLogic.ProductGroupRecord(
                    it.id, it.owner, it.displayName, it.brand, it.variant, it.packageSize, it.unit, it.updatedAt
                )
            },
            assignments = d.productAssignments.map {
                PriceIntelligenceLogic.ProductAssignmentRecord(
                    it.id, it.owner, it.groupId, it.receiptId, it.receiptItemId
                )
            }
        )
    }

    fun renderPriceRadarList() {
        val d = dataProvider() ?: return
        selectedEntryKey = null
        flushInputs = null
        setPage("price")

        val b = frameProvider(
            activity.getString(R.string.radar_title),
            activity.getString(R.string.radar_subtitle),
            true
        ) {
            handleBackFromList()
        }

        activity.statusBanner(
            b,
            R.drawable.ic_info,
            R.color.accent_mint,
            R.color.mint,
            activity.getString(R.string.radar_title),
            activity.getString(R.string.radar_disclaimer),
            12
        )

        val observations = deriveAllObservations(d)
        val entries = buildEntries(d, observations)

        if (entries.isEmpty()) {
            activity.surfaceCard(b, R.color.surface, R.color.outline, 20, 20, 20, 10) { ev ->
                ev.gravity = Gravity.CENTER_HORIZONTAL
                ev.addView(
                    activity.iconTile(R.drawable.ic_price_radar, R.color.accent_mint, R.color.mint, 52, 26),
                    LinearLayout.LayoutParams(activity.dp(52), activity.dp(52)).apply { bottomMargin = activity.dp(10) }
                )
                activity.addTo(ev, activity.labelText(activity.getString(R.string.radar_empty_title), 17, true).apply {
                    gravity = Gravity.CENTER
                }, 4)
                activity.addTo(ev, activity.labelText(activity.getString(R.string.radar_empty_desc), 13, false, R.color.muted).apply {
                    gravity = Gravity.CENTER
                }, 14)
                activity.addTo(
                    ev,
                    activity.primaryButton(activity.getString(R.string.ui_text_68), R.color.mint, R.drawable.ic_scan) {
                        if (!isBusy()) openScanMenu()
                    },
                    8
                )
                ev.addView(
                    activity.outlinedButton(activity.getString(R.string.radar_action_back_shopping), R.color.outline, R.color.text) {
                        if (!isBusy()) handleBackFromList()
                    },
                    LinearLayout.LayoutParams(-1, -2)
                )
            }
            return
        }

        val searchField = activity.formField(
            b,
            activity.getString(R.string.radar_search_hint),
            query,
            InputType.TYPE_CLASS_TEXT,
            imeOptions = EditorInfo.IME_ACTION_SEARCH,
            boxBgColorRes = R.color.surface,
            gapDp = 8,
            leadingIconRes = R.drawable.ic_search,
            clearable = true
        )

        val groupedCount = entries.count { it is PriceIntelligenceLogic.RadarEntry.ConfirmedGroup }
        val singleCount = entries.count { it is PriceIntelligenceLogic.RadarEntry.SingleObservation }

        val chipGroup = ChipGroup(activity).apply {
            isSingleSelection = true
            isSelectionRequired = true
            isSingleLine = true
            chipSpacingHorizontal = activity.dp(8)
        }
        val chipStrokeStates = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(activity.color(R.color.accent_mint), activity.color(R.color.outline))
        )
        val chipBgStates = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(activity.tinted(R.color.mint, 42), activity.color(R.color.surface))
        )
        val chipTextStates = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(activity.color(R.color.accent_mint), activity.color(R.color.muted))
        )
        fun makeChip(label: String): Chip = Chip(activity).apply {
            id = View.generateViewId()
            text = label
            isCheckable = true
            isCheckedIconVisible = false
            chipCornerRadius = activity.dp(12).toFloat()
            chipStrokeWidth = activity.dp(1).toFloat()
            chipStrokeColor = chipStrokeStates
            chipBackgroundColor = chipBgStates
            setTextColor(chipTextStates)
            textSize = 12f
            minHeight = activity.dp(40)
            setEnsureMinTouchTargetSize(true)
        }

        val chipAll = makeChip(activity.getString(R.string.radar_filter_all, entries.size))
        val chipGrouped = makeChip(activity.getString(R.string.radar_filter_grouped, groupedCount))
        val chipSingle = makeChip(activity.getString(R.string.radar_filter_single, singleCount))
        chipGroup.addView(chipAll)
        chipGroup.addView(chipGrouped)
        chipGroup.addView(chipSingle)
        chipGroup.check(
            when (activeFilter) {
                FILTER_GROUPED -> chipGrouped.id
                FILTER_SINGLE -> chipSingle.id
                else -> chipAll.id
            }
        )
        activity.addTo(b, chipGroup, 10)

        val emptyResultsContainer = activity.column()
        activity.addTo(b, emptyResultsContainer, 0)

        val recycler = RecyclerView(activity).apply {
            layoutManager = LinearLayoutManager(activity)
            isNestedScrollingEnabled = false
        }
        val adapter = PriceRadarAdapter(formatMoney) { entry ->
            if (!isBusy()) renderPriceDetail(entry.entryKey)
        }
        recycler.adapter = adapter
        activity.addTo(b, recycler, 10)

        fun applyFilter() {
            query = searchField.text()
            val q = query.lowercase(Locale.ROOT)
            val filtered = entries.filter { entry ->
                val matchesTab = when (activeFilter) {
                    FILTER_GROUPED -> entry is PriceIntelligenceLogic.RadarEntry.ConfirmedGroup
                    FILTER_SINGLE -> entry is PriceIntelligenceLogic.RadarEntry.SingleObservation
                    else -> true
                }
                if (!matchesTab) return@filter false
                if (q.isBlank()) return@filter true
                when (entry) {
                    is PriceIntelligenceLogic.RadarEntry.ConfirmedGroup -> {
                        entry.group.displayName.lowercase(Locale.ROOT).contains(q) ||
                            entry.group.brand.lowercase(Locale.ROOT).contains(q) ||
                            entry.group.variant.lowercase(Locale.ROOT).contains(q) ||
                            entry.observations.any {
                                it.name.lowercase(Locale.ROOT).contains(q) ||
                                    it.merchant.lowercase(Locale.ROOT).contains(q)
                            }
                    }
                    is PriceIntelligenceLogic.RadarEntry.SingleObservation -> {
                        entry.observation.name.lowercase(Locale.ROOT).contains(q) ||
                            entry.observation.merchant.lowercase(Locale.ROOT).contains(q) ||
                            entry.observation.unit.lowercase(Locale.ROOT).contains(q)
                    }
                }
            }

            adapter.rows = filtered
            adapter.notifyDataSetChanged()

            emptyResultsContainer.removeAllViews()
            if (filtered.isEmpty()) {
                recycler.visibility = View.GONE
                emptyResultsContainer.visibility = View.VISIBLE
                activity.surfaceCard(emptyResultsContainer, R.color.surface, R.color.outline, 20, 18, 18, 10) { ev ->
                    ev.gravity = Gravity.CENTER_HORIZONTAL
                    activity.addTo(ev, activity.labelText(activity.getString(R.string.radar_no_results_title), 16, true).apply {
                        gravity = Gravity.CENTER
                    }, 4)
                    activity.addTo(ev, activity.labelText(activity.getString(R.string.radar_no_results_desc), 13, false, R.color.muted).apply {
                        gravity = Gravity.CENTER
                    }, 12)
                    ev.addView(
                        activity.outlinedButton(activity.getString(R.string.radar_reset_filter), R.color.accent_mint, R.color.accent_mint) {
                            query = ""
                            activeFilter = FILTER_ALL
                            searchField.edit.setText("")
                            chipGroup.check(chipAll.id)
                            applyFilter()
                        },
                        LinearLayout.LayoutParams(-1, -2)
                    )
                }
            } else {
                emptyResultsContainer.visibility = View.GONE
                recycler.visibility = View.VISIBLE
            }
        }

        flushInputs = { query = searchField.text() }
        searchField.edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { applyFilter() }
            override fun afterTextChanged(s: Editable?) {}
        })
        chipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            val checkedId = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            activeFilter = when (checkedId) {
                chipGrouped.id -> FILTER_GROUPED
                chipSingle.id -> FILTER_SINGLE
                else -> FILTER_ALL
            }
            applyFilter()
        }
        applyFilter()
    }

    fun renderPriceDetail(entryKey: String) {
        val d = dataProvider() ?: return
        val observations = deriveAllObservations(d)
        val entries = buildEntries(d, observations)
        val entry = entries.find { it.entryKey == entryKey }
        if (entry == null) {
            selectedEntryKey = null
            renderPriceRadarList()
            return
        }

        selectedEntryKey = entryKey
        flushInputs = null
        setPage("priceDetail")

        val subtitle = when (entry) {
            is PriceIntelligenceLogic.RadarEntry.ConfirmedGroup ->
                activity.getString(R.string.radar_detail_group_subtitle, entry.observations.size)
            is PriceIntelligenceLogic.RadarEntry.SingleObservation ->
                activity.getString(R.string.radar_detail_single_subtitle)
        }
        val b = frameProvider(
            activity.getString(R.string.radar_detail_title),
            subtitle,
            true
        ) {
            handleBackFromDetail()
        }

        activity.statusBanner(
            b,
            R.drawable.ic_info,
            R.color.accent_mint,
            R.color.mint,
            activity.getString(R.string.radar_title),
            activity.getString(R.string.radar_disclaimer),
            12
        )

        val latest = entry.latest
        val titleText = when (entry) {
            is PriceIntelligenceLogic.RadarEntry.ConfirmedGroup -> entry.group.displayName
            is PriceIntelligenceLogic.RadarEntry.SingleObservation -> entry.observation.name
        }

        // Hero latest price card
        activity.surfaceCard(b, R.color.mint, null, 20, 16, 14, 12) { hero ->
            activity.addTo(hero, activity.eyebrowText(activity.getString(R.string.radar_detail_latest_eyebrow), R.color.ink).apply { alpha = 0.72f }, 2)
            activity.addTo(hero, activity.labelText(titleText, 20, true, R.color.ink), 2)
            if (entry is PriceIntelligenceLogic.RadarEntry.ConfirmedGroup) {
                val attrs = listOf(entry.group.brand, entry.group.variant, entry.group.packageSize)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                if (attrs.isNotBlank()) {
                    activity.addTo(hero, activity.labelText(attrs, 12, true, R.color.ink).apply { alpha = 0.8f }, 4)
                }
            }
            activity.addTo(
                hero,
                activity.labelText(
                    activity.getString(R.string.radar_unit_price_slash_fmt, formatMoney(latest.unitPrice), latest.unit),
                    28,
                    true,
                    R.color.ink
                ),
                4
            )
            activity.addTo(
                hero,
                activity.labelText(
                    activity.getString(
                        R.string.radar_detail_latest_meta,
                        latest.merchant,
                        latest.date,
                        ShoppingLogic.formatQuantity(latest.quantityMilli),
                        latest.unit,
                        formatMoney(latest.amount)
                    ),
                    12,
                    false,
                    R.color.ink
                ).apply { alpha = 0.86f },
                4
            )
            hero.addView(activity.labelText(activity.getString(R.string.radar_detail_basis_note), 11, false, R.color.ink).apply { alpha = 0.78f })
            if (latest.isZeroPrice) {
                hero.addView(activity.labelText(activity.getString(R.string.radar_detail_zero_price_note), 11, true, R.color.ink).apply {
                    setPadding(0, activity.dp(4), 0, 0)
                })
            }
        }

        // Use as shopping estimate CTA
        activity.addTo(
            b,
            activity.primaryButton(activity.getString(R.string.radar_action_use_estimate), R.color.mint, R.drawable.ic_add) {
                if (!isBusy()) triggerUseAsShoppingEstimate(titleText, latest)
            },
            10
        )

        val assignedIds = d.productAssignments.mapTo(mutableSetOf()) { it.receiptItemId }

        when (entry) {
            is PriceIntelligenceLogic.RadarEntry.ConfirmedGroup -> {
                if (entry.canShowComparableStats) {
                    // Min / Max card
                    activity.surfaceCard(b, R.color.surface, R.color.outline, 18, 14, 12, 12) { mmCard ->
                        activity.addTo(mmCard, activity.labelText(activity.getString(R.string.radar_detail_minmax_title), 15, true), 8)
                        val row = activity.horizontal()
                        val lowCol = activity.column()
                        lowCol.addView(activity.labelText(activity.getString(R.string.radar_detail_lowest_label), 11, true, R.color.muted))
                        lowCol.addView(activity.labelText(activity.getString(R.string.radar_unit_price_slash_fmt, formatMoney(entry.lowest.unitPrice), entry.lowest.unit), 16, true, R.color.accent_mint))
                        lowCol.addView(activity.labelText(activity.getString(R.string.radar_merchant_date_fmt, entry.lowest.merchant, entry.lowest.date), 11, false, R.color.muted))

                        val highCol = activity.column()
                        highCol.addView(activity.labelText(activity.getString(R.string.radar_detail_highest_label), 11, true, R.color.muted))
                        highCol.addView(activity.labelText(activity.getString(R.string.radar_unit_price_slash_fmt, formatMoney(entry.highest.unitPrice), entry.highest.unit), 16, true, R.color.accent_gold))
                        highCol.addView(activity.labelText(activity.getString(R.string.radar_merchant_date_fmt, entry.highest.merchant, entry.highest.date), 11, false, R.color.muted))

                        row.addView(lowCol, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(8) })
                        row.addView(highCol, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = activity.dp(8) })
                        mmCard.addView(row)
                    }

                    // Store comparison card
                    activity.surfaceCard(b, R.color.surface, R.color.outline, 18, 14, 12, 12) { storeCard ->
                        activity.addTo(storeCard, activity.labelText(activity.getString(R.string.radar_detail_stores_title), 15, true), 4)
                        activity.addTo(storeCard, activity.labelText(activity.getString(R.string.radar_detail_stores_note), 11, false, R.color.muted), 8)
                        entry.storeComparisons.forEach { sc ->
                            val sRow = activity.horizontal().apply {
                                setPadding(0, activity.dp(4), 0, activity.dp(4))
                            }
                            val left = activity.column()
                            left.addView(activity.labelText(sc.merchant, 14, true))
                            left.addView(activity.labelText(sc.observation.date, 11, false, R.color.muted))
                            sRow.addView(left, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(8) })
                            sRow.addView(activity.labelText(activity.getString(R.string.radar_unit_price_slash_fmt, formatMoney(sc.observation.unitPrice), sc.observation.unit), 14, true, R.color.accent_mint))
                            storeCard.addView(sRow)
                        }
                    }
                } else if (entry.hasComparableHistory && entry.hasUncertainPriceBasis) {
                    activity.statusBanner(
                        b,
                        R.drawable.ic_warning,
                        R.color.accent_gold,
                        R.color.gold,
                        activity.getString(R.string.radar_detail_uncertain_basis_title),
                        activity.getString(R.string.radar_detail_uncertain_basis_desc),
                        12
                    )
                } else {
                    activity.statusBanner(
                        b,
                        R.drawable.ic_info,
                        R.color.accent_gold,
                        R.color.gold,
                        activity.getString(R.string.radar_detail_single_insufficient_title),
                        activity.getString(R.string.radar_detail_single_insufficient_desc),
                        12
                    )
                }

                // Group actions
                val groupActionPair = activity.horizontal()
                val addObsBtn = activity.secondaryButton(activity.getString(R.string.radar_action_add_observations)) {
                    if (!isBusy()) showAddObservationsToGroupDialog(entry, observations, assignedIds)
                }
                val editGroupBtn = activity.outlinedButton(activity.getString(R.string.radar_action_edit_group), R.color.outline, R.color.text, R.drawable.ic_edit) {
                    if (!isBusy()) showEditGroupMetadataDialog(entry.group)
                }
                groupActionPair.addView(addObsBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(6) })
                groupActionPair.addView(editGroupBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = activity.dp(6) })
                activity.addTo(b, groupActionPair, 12)

                // Chronological history timeline
                activity.addTo(b, activity.sectionHeading(activity.getString(R.string.radar_detail_timeline_title)), 8)
                entry.observations.forEach { obs ->
                    activity.surfaceCard(b, R.color.surface, R.color.outline, 16, 14, 12, 8) { obsCard ->
                        val topRow = activity.horizontal()
                        val left = activity.column()
                        left.addView(activity.labelText(activity.getString(R.string.radar_merchant_date_fmt, obs.date, obs.merchant), 14, true))
                        left.addView(
                            activity.labelText(
                                activity.getString(
                                    R.string.radar_timeline_item_fmt,
                                    obs.name,
                                    ShoppingLogic.formatQuantity(obs.quantityMilli),
                                    obs.unit,
                                    formatMoney(obs.amount)
                                ),
                                12,
                                false,
                                R.color.muted
                            )
                        )
                        topRow.addView(left, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(8) })
                        topRow.addView(activity.labelText(activity.getString(R.string.radar_unit_price_slash_fmt, formatMoney(obs.unitPrice), obs.unit), 14, true, R.color.accent_mint))
                        activity.addTo(obsCard, topRow, 8)

                        val rowActions = activity.horizontal()
                        rowActions.addView(
                            activity.outlinedButton(activity.getString(R.string.radar_action_open_receipt), R.color.outline, R.color.text) {
                                if (!isBusy()) openReceiptDetail(obs.receiptId)
                            }.apply {
                                minimumHeight = activity.dp(40)
                                minHeight = activity.dp(40)
                                textSize = 12f
                            },
                            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(6) }
                        )
                        rowActions.addView(
                            activity.outlinedButton(activity.getString(R.string.radar_action_remove_obs), R.color.coral, R.color.accent_coral) {
                                if (!isBusy()) {
                                    workAction(
                                        { ws -> ws.removeObservationFromProductGroup(entry.group.id, obs.receiptItemId) },
                                        {
                                            showMessage(activity.getString(R.string.radar_group_removed_toast))
                                            renderPriceDetail(entry.entryKey)
                                        },
                                        { showMessage(activity.getString(R.string.ui_text_185)) }
                                    )
                                }
                            }.apply {
                                minimumHeight = activity.dp(40)
                                minHeight = activity.dp(40)
                                textSize = 12f
                            },
                            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = activity.dp(6) }
                        )
                        obsCard.addView(rowActions)
                    }
                }

                activity.addTo(
                    b,
                    activity.destructiveButton(activity.getString(R.string.radar_action_delete_group), R.drawable.ic_delete) {
                        if (!isBusy()) {
                            MaterialAlertDialogBuilder(activity)
                                .setTitle(activity.getString(R.string.radar_group_deleted_title))
                                .setMessage(activity.getString(R.string.radar_group_deleted_desc, entry.group.displayName))
                                .setNegativeButton(activity.getString(R.string.ui_text_183), null)
                                .setPositiveButton(activity.getString(R.string.ui_text_94)) { _, _ ->
                                    workAction(
                                        { ws -> ws.deleteProductGroup(entry.group.id) },
                                        {
                                            selectedEntryKey = null
                                            renderPriceRadarList()
                                        },
                                        { showMessage(activity.getString(R.string.ui_text_185)) }
                                    )
                                }
                                .show()
                        }
                    },
                    12
                )
            }
            is PriceIntelligenceLogic.RadarEntry.SingleObservation -> {
                val obs = entry.observation
                activity.statusBanner(
                    b,
                    R.drawable.ic_info,
                    R.color.accent_gold,
                    R.color.gold,
                    activity.getString(R.string.radar_detail_single_insufficient_title),
                    activity.getString(R.string.radar_detail_single_insufficient_desc),
                    12
                )

                activity.addTo(
                    b,
                    activity.secondaryButton(activity.getString(R.string.radar_action_group_candidates), R.drawable.ic_add) {
                        if (!isBusy()) showCreateGroupDialog(obs, observations, assignedIds)
                    },
                    8
                )
                activity.addTo(
                    b,
                    activity.outlinedButton(activity.getString(R.string.radar_action_open_receipt), R.color.outline, R.color.text, R.drawable.ic_receipt) {
                        if (!isBusy()) openReceiptDetail(obs.receiptId)
                    },
                    8
                )
            }
        }

        activity.addTo(
            b,
            activity.outlinedButton(activity.getString(R.string.radar_action_back_shopping), R.color.outline, R.color.text, R.drawable.ic_basket) {
                if (!isBusy()) handleBackFromList()
            },
            12
        )
    }

    private fun triggerUseAsShoppingEstimate(displayTitle: String, obs: PriceIntelligenceLogic.Observation) {
        val d = dataProvider() ?: return
        val activeBaskets = d.baskets.filter { !it.archived }
        val entry = ShoppingHistoryEntry(
            name = displayTitle,
            quantityMilli = obs.quantityMilli,
            unit = obs.unit,
            amount = obs.amount,
            unitPrice = obs.unitPrice,
            merchant = obs.merchant,
            date = obs.date
        )
        if (activeBaskets.isEmpty()) {
            MaterialAlertDialogBuilder(activity)
                .setTitle(activity.getString(R.string.radar_use_estimate_no_list_title))
                .setMessage(activity.getString(R.string.radar_use_estimate_no_list_desc, displayTitle))
                .setNegativeButton(activity.getString(R.string.ui_text_183), null)
                .setPositiveButton(activity.getString(R.string.radar_use_estimate_create_list)) { _, _ ->
                    openCreateListScreen()
                }
                .show()
            return
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.radar_use_estimate_pick_list))
            .setItems(activeBaskets.map { it.name }.toTypedArray()) { _, idx ->
                openItemEditorWithHistory(activeBaskets[idx], entry)
            }
            .setNegativeButton(activity.getString(R.string.ui_text_183), null)
            .show()
    }

    private fun showCreateGroupDialog(
        anchor: PriceIntelligenceLogic.Observation,
        allObservations: List<PriceIntelligenceLogic.Observation>,
        assignedIds: Set<String>
    ) {
        val candidates = PriceIntelligenceLogic.findCandidateObservations(anchor, allObservations, assignedIds)
        if (candidates.isEmpty()) {
            showMessage(activity.getString(R.string.radar_group_no_candidates, anchor.unit))
            return
        }

        val wrap = activity.column().apply {
            setPadding(activity.dp(20), activity.dp(12), activity.dp(20), activity.dp(4))
        }
        val nameField = activity.formField(wrap, activity.getString(R.string.radar_group_name_hint), anchor.name, boxBgColorRes = R.color.surface, gapDp = 8)
        val brandField = activity.formField(wrap, activity.getString(R.string.radar_group_brand_hint), "", boxBgColorRes = R.color.surface, gapDp = 8)
        val variantField = activity.formField(wrap, activity.getString(R.string.radar_group_variant_hint), "", boxBgColorRes = R.color.surface, gapDp = 8)
        val sizeField = activity.formField(wrap, activity.getString(R.string.radar_group_size_hint), anchor.sizeTokens.firstOrNull().orEmpty(), boxBgColorRes = R.color.surface, gapDp = 10)
        activity.addTo(wrap, activity.labelText(activity.getString(R.string.radar_group_candidates_label, anchor.unit), 13, true), 6)

        val checks = mutableListOf<Pair<PriceIntelligenceLogic.Observation, android.widget.CheckBox>>()
        candidates.forEach { cand ->
            val o = cand.observation
            val cb = android.widget.CheckBox(activity).apply {
                text = activity.getString(
                    R.string.radar_candidate_row_fmt,
                    o.name,
                    o.merchant,
                    o.date,
                    formatMoney(o.unitPrice),
                    o.unit
                )
                textSize = 13f
                setTextColor(activity.color(R.color.text))
                buttonTintList = ColorStateList.valueOf(activity.color(R.color.accent_mint))
            }
            wrap.addView(cb)
            checks.add(o to cb)
        }

        val scroll = android.widget.ScrollView(activity).apply { addView(wrap) }
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.radar_group_dialog_create_title))
            .setView(scroll)
            .setNegativeButton(activity.getString(R.string.ui_text_183), null)
            .setPositiveButton(activity.getString(R.string.ui_text_55)) { _, _ ->
                val groupName = nameField.text()
                val chosen = checks.filter { it.second.isChecked }.map { it.first.receiptItemId }
                if (groupName.isBlank()) {
                    showMessage(activity.getString(R.string.radar_group_err_name))
                } else if (chosen.isEmpty()) {
                    showMessage(activity.getString(R.string.radar_group_err_select))
                } else {
                    val allIds = listOf(anchor.receiptItemId) + chosen
                    var createdGroupId = ""
                    workAction(
                        { ws ->
                            val grp = ws.createProductGroupWithAssignments(
                                displayName = groupName,
                                brand = brandField.text(),
                                variant = variantField.text(),
                                packageSize = sizeField.text(),
                                unit = anchor.unit,
                                receiptItemIds = allIds
                            )
                            createdGroupId = grp.id
                            grp
                        },
                        {
                            showMessage(activity.getString(R.string.radar_group_saved_toast))
                            renderPriceDetail("group:$createdGroupId")
                        },
                        { err ->
                            showMessage(
                                (err as? ProductGroupConflictException)?.message
                                    ?: activity.getString(R.string.ui_text_185)
                            )
                        }
                    )
                }
            }
            .show()
    }

    private fun showAddObservationsToGroupDialog(
        entry: PriceIntelligenceLogic.RadarEntry.ConfirmedGroup,
        allObservations: List<PriceIntelligenceLogic.Observation>,
        assignedIds: Set<String>
    ) {
        val candidates = PriceIntelligenceLogic.findCandidateObservations(
            anchor = entry.latest,
            allObservations = allObservations,
            assignedItemIds = assignedIds,
            groupContext = entry.group,
            existingGroupObservations = entry.observations
        )
        if (candidates.isEmpty()) {
            showMessage(activity.getString(R.string.radar_group_no_candidates, entry.group.unit))
            return
        }
        val labels = candidates.map { cand ->
            val o = cand.observation
            activity.getString(
                R.string.radar_candidate_row_fmt,
                o.name,
                o.merchant,
                o.date,
                formatMoney(o.unitPrice),
                o.unit
            )
        }.toTypedArray()
        val checked = BooleanArray(candidates.size) { false }

        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.radar_group_dialog_add_title))
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setNegativeButton(activity.getString(R.string.ui_text_183), null)
            .setPositiveButton(activity.getString(R.string.ui_text_55)) { _, _ ->
                val chosenIds = candidates.indices.filter { checked[it] }.map { candidates[it].observation.receiptItemId }
                if (chosenIds.isEmpty()) {
                    showMessage(activity.getString(R.string.radar_group_err_select))
                } else {
                    workAction(
                        { ws -> ws.addObservationsToProductGroup(entry.group.id, chosenIds) },
                        {
                            showMessage(activity.getString(R.string.radar_group_saved_toast))
                            renderPriceDetail(entry.entryKey)
                        },
                        { err ->
                            showMessage(
                                (err as? ProductGroupConflictException)?.message
                                    ?: activity.getString(R.string.ui_text_185)
                            )
                        }
                    )
                }
            }
            .show()
    }

    private fun showEditGroupMetadataDialog(group: PriceIntelligenceLogic.ProductGroupRecord) {
        val wrap = activity.column().apply {
            setPadding(activity.dp(20), activity.dp(12), activity.dp(20), activity.dp(4))
        }
        val nameField = activity.formField(wrap, activity.getString(R.string.radar_group_name_hint), group.displayName, boxBgColorRes = R.color.surface, gapDp = 8)
        val brandField = activity.formField(wrap, activity.getString(R.string.radar_group_brand_hint), group.brand, boxBgColorRes = R.color.surface, gapDp = 8)
        val variantField = activity.formField(wrap, activity.getString(R.string.radar_group_variant_hint), group.variant, boxBgColorRes = R.color.surface, gapDp = 8)
        val sizeField = activity.formField(wrap, activity.getString(R.string.radar_group_size_hint), group.packageSize, boxBgColorRes = R.color.surface, gapDp = 4)

        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.radar_action_edit_group))
            .setView(wrap)
            .setNegativeButton(activity.getString(R.string.ui_text_183), null)
            .setPositiveButton(activity.getString(R.string.ui_text_55)) { _, _ ->
                val cleanName = nameField.text()
                if (cleanName.isBlank()) {
                    showMessage(activity.getString(R.string.radar_group_err_name))
                } else {
                    workAction(
                        { ws ->
                            ws.updateProductGroupMetadata(
                                groupId = group.id,
                                displayName = cleanName,
                                brand = brandField.text(),
                                variant = variantField.text(),
                                packageSize = sizeField.text()
                            )
                        },
                        { renderPriceDetail("group:${group.id}") },
                        { err ->
                            showMessage(
                                (err as? ProductGroupConflictException)?.message
                                    ?: activity.getString(R.string.ui_text_185)
                            )
                        }
                    )
                }
            }
            .show()
    }

    class PriceRadarAdapter(
        private val formatMoney: (Long) -> String,
        private val onClick: (PriceIntelligenceLogic.RadarEntry) -> Unit
    ) : RecyclerView.Adapter<PriceRadarAdapter.Holder>() {

        var rows: List<PriceIntelligenceLogic.RadarEntry> = emptyList()

        class Holder(v: View) : RecyclerView.ViewHolder(v) {
            val title: TextView = v.findViewById(R.id.radar_row_title)
            val price: TextView = v.findViewById(R.id.radar_row_price)
            val unit: TextView = v.findViewById(R.id.radar_row_unit)
            val badge: TextView = v.findViewById(R.id.radar_row_badge)
            val meta: TextView = v.findViewById(R.id.radar_row_meta)
            val range: TextView = v.findViewById(R.id.radar_row_range)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.row_price_radar, parent, false)
            return Holder(view)
        }

        override fun getItemCount(): Int = rows.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val ctx = holder.itemView.context
            val entry = rows[position]
            val latest = entry.latest

            holder.price.text = formatMoney(latest.unitPrice)
            holder.unit.text = ctx.getString(R.string.shopping_history_unit_fmt, latest.unit)
            holder.meta.text = ctx.getString(R.string.radar_row_meta_fmt, latest.merchant, latest.date)

            when (entry) {
                is PriceIntelligenceLogic.RadarEntry.ConfirmedGroup -> {
                    holder.title.text = entry.group.displayName
                    holder.badge.text = ctx.getString(R.string.radar_badge_group, entry.observations.size)
                    holder.badge.setTextColor(ctx.color(R.color.accent_mint))
                    holder.badge.background = GradientDrawable().apply {
                        setColor(ctx.tinted(R.color.mint, 36))
                        cornerRadius = ctx.dp(8).toFloat()
                    }
                    if (entry.canShowComparableStats) {
                        holder.range.visibility = View.VISIBLE
                        holder.range.text = ctx.getString(
                            R.string.radar_row_range_fmt,
                            formatMoney(entry.lowest.unitPrice),
                            formatMoney(entry.highest.unitPrice),
                            latest.unit
                        )
                    } else {
                        holder.range.visibility = View.GONE
                    }
                }
                is PriceIntelligenceLogic.RadarEntry.SingleObservation -> {
                    holder.title.text = entry.observation.name
                    holder.badge.text = ctx.getString(R.string.radar_badge_single)
                    holder.badge.setTextColor(ctx.color(R.color.muted))
                    holder.badge.background = GradientDrawable().apply {
                        setColor(ctx.tinted(R.color.outline, 48))
                        cornerRadius = ctx.dp(8).toFloat()
                    }
                    holder.range.visibility = View.GONE
                }
            }

            holder.itemView.setOnClickListener { onClick(entry) }
        }
    }
}
