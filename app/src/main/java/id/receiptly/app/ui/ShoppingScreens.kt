package id.receiptly.app.ui

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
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
import id.receiptly.app.R
import id.receiptly.app.data.Basket
import id.receiptly.app.data.BasketItem
import id.receiptly.app.data.ProtectedBasketException
import id.receiptly.app.data.ProtectedBasketItemException
import id.receiptly.app.data.Reconciliation
import id.receiptly.app.data.Workspace
import id.receiptly.app.data.newId
import id.receiptly.app.data.toDomain
import id.receiptly.app.data.toPlannedSource
import id.receiptly.app.domain.PriceIntelligenceLogic
import id.receiptly.app.domain.ReceiptLogic
import id.receiptly.app.domain.ReconciliationLogic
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
import id.receiptly.app.ui.ReceiptlyUi.surfaceDrawable
import id.receiptly.app.ui.ReceiptlyUi.tappableCard
import id.receiptly.app.ui.ReceiptlyUi.tinted
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

class ShoppingCoordinator(
    private val activity: AppCompatActivity,
    private val dataProvider: () -> Workspace.Data?,
    private val ownerProvider: () -> String?,
    private val isBusy: () -> Boolean,
    private val frameProvider: (title: String, subtitle: String, subpage: Boolean, onBack: (() -> Unit)?) -> LinearLayout,
    private val mutate: (action: (Workspace) -> Unit, next: () -> Unit, onError: () -> Unit) -> Unit,
    private val workAction: (action: (Workspace) -> Any, onSuccess: () -> Unit, onFailure: (Throwable) -> Unit) -> Unit,
    private val persistItemCheck: (snapshot: BasketItem, onError: () -> Unit) -> Unit,
    private val setPage: (String) -> Unit,
    private val showTab: () -> Unit,
    private val switchToShoppingTab: () -> Unit,
    private val openPriceRadar: () -> Unit,
    private val openReceiptPickerForBasket: (Basket) -> Unit,
    private val openReceiptDetail: (String) -> Unit,
    private val formatMoney: (Long) -> String,
    private val showMessage: (String) -> Unit
) {
    companion object {
        const val FILTER_ACTIVE = "active"
        const val FILTER_ARCHIVED = "archived"
    }

    var activeFilter: String = FILTER_ACTIVE
        private set
    var activeBasketId: String? = null
        private set
    var listDraft: ShoppingListDraft? = null
        private set
    var itemDraft: ShoppingItemDraft? = null
        private set

    private var historyQuery: String = ""
    private var pendingDetailScrollY: Int = 0
    private var currentDetailScrollView: ScrollView? = null
    private var flushCurrentDraftInputs: (() -> Unit)? = null

    fun clearAll() {
        activeFilter = FILTER_ACTIVE
        clearDraftsOnly()
    }

    fun clearDraftsOnly() {
        activeBasketId = null
        listDraft = null
        itemDraft = null
        historyQuery = ""
        pendingDetailScrollY = 0
        currentDetailScrollView = null
        flushCurrentDraftInputs = null
    }

    fun saveInstanceState(out: Bundle, currentPage: String) {
        val owner = ownerProvider() ?: return
        if (currentPage !in setOf("shopping", "basket", "basketEdit", "basketItem", "basketHistory")) {
            return
        }
        flushCurrentDraftInputs?.invoke()
        val scrollY = if (currentPage == "basket") {
            currentDetailScrollView?.scrollY ?: pendingDetailScrollY
        } else {
            pendingDetailScrollY
        }
        val snapshot = ShoppingStateSnapshot(
            owner = owner,
            step = currentPage,
            filter = activeFilter,
            activeBasketId = activeBasketId,
            detailScrollY = scrollY,
            historyQuery = historyQuery,
            listDraft = if (currentPage == "basketEdit") listDraft else null,
            itemDraft = if (currentPage == "basketItem") itemDraft else null
        )
        out.putString("shoppingStateJson", snapshot.toJson())
    }

    fun restoreState(rawJson: String): Boolean {
        val owner = ownerProvider() ?: return false
        val snap = ShoppingStateSnapshot.fromJson(rawJson) ?: return false
        if (snap.owner != owner) return false

        activeFilter = if (snap.filter == FILTER_ARCHIVED) FILTER_ARCHIVED else FILTER_ACTIVE
        activeBasketId = snap.activeBasketId
        pendingDetailScrollY = snap.detailScrollY
        historyQuery = snap.historyQuery

        val d = dataProvider() ?: return false
        return when (snap.step) {
            "basketEdit" -> {
                val draft = snap.listDraft ?: return false
                if (draft.owner != owner) return false
                if (draft.basketId != null && d.baskets.none { it.id == draft.basketId }) return false
                listDraft = draft
                renderListEditor()
                true
            }
            "basketItem" -> {
                val draft = snap.itemDraft ?: return false
                if (draft.owner != owner) return false
                if (d.baskets.none { it.id == draft.basketId }) return false
                if (draft.itemId != null && d.basketItems[draft.basketId]?.none { it.id == draft.itemId } != false) {
                    return false
                }
                itemDraft = draft
                renderItemEditor()
                true
            }
            "basketHistory" -> {
                val basket = snap.activeBasketId?.let { id -> d.baskets.find { it.id == id } } ?: return false
                renderHistoryPicker(basket)
                true
            }
            "basket" -> {
                val id = snap.activeBasketId ?: return false
                if (d.baskets.none { it.id == id }) return false
                basketDetail(id)
                true
            }
            "shopping" -> {
                renderShoppingHome()
                true
            }
            else -> false
        }
    }

    fun renderShoppingHome() {
        clearDraftsOnly()
        setPage("shopping")
        val b = frameProvider(
            activity.getString(R.string.ui_text_114),
            activity.getString(R.string.ui_text_113),
            false,
            null
        )
        val d = dataProvider() ?: return
        val activeBaskets = d.baskets.filter { !it.archived }
        val archivedBaskets = d.baskets.filter { it.archived }

        // Compact Mint Hero matching Home Gold and Split Bill Lavender craft
        val hero = FrameLayout(activity).apply {
            background = activity.surfaceDrawable(R.color.mint, 24)
            clipToOutline = true
        }
        hero.addView(
            ImageView(activity).apply {
                setImageResource(R.drawable.ic_shopping_hero_art)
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
            activity.eyebrowText(activity.getString(R.string.ui_text_112), R.color.ink).apply { alpha = 0.72f },
            4
        )
        activity.addTo(
            inner,
            activity.labelText(activity.getString(R.string.ui_text_111), 23, true, R.color.ink).apply {
                letterSpacing = -0.02f
            },
            4
        )
        val heroSubtitle = if (d.baskets.isEmpty()) {
            activity.getString(R.string.shopping_hero_subtitle_empty)
        } else {
            activity.getString(R.string.shopping_hero_subtitle_count, activeBaskets.size, archivedBaskets.size)
        }
        activity.addTo(
            inner,
            activity.labelText(heroSubtitle, 13, false, R.color.ink).apply { alpha = 0.84f },
            12
        )
        inner.addView(
            MaterialButton(activity).apply {
                text = activity.getString(R.string.ui_text_109)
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
                setOnClickListener { if (!isBusy()) openListEditor(existing = null, returnToDetail = false) }
            },
            LinearLayout.LayoutParams(-2, -2).apply {
                topMargin = activity.dp(-4)
                bottomMargin = activity.dp(-4)
            }
        )
        hero.addView(inner, FrameLayout.LayoutParams(-1, -2))
        activity.addTo(b, hero, 10)

        // Compact Price Radar entry card
        val radarCard = activity.tappableCard(16, R.color.surface, R.color.outline, 1) {
            if (!isBusy()) openPriceRadar()
        }
        val radarRow = activity.horizontal().apply {
            setPadding(activity.dp(14), activity.dp(12), activity.dp(12), activity.dp(12))
            minimumHeight = activity.dp(60)
        }
        radarRow.addView(
            activity.iconTile(R.drawable.ic_price_radar, R.color.accent_mint, R.color.mint, 40, 20),
            LinearLayout.LayoutParams(activity.dp(40), activity.dp(40)).apply { marginEnd = activity.dp(12) }
        )
        val radarTextCol = activity.column()
        radarTextCol.addView(activity.labelText(activity.getString(R.string.shopping_radar_title), 15, true).apply {
            setPadding(0, 0, 0, activity.dp(1))
        })
        radarTextCol.addView(activity.labelText(activity.getString(R.string.shopping_radar_desc), 12, false, R.color.muted).apply {
            setPadding(0, 0, 0, 0)
        })
        radarRow.addView(radarTextCol, LinearLayout.LayoutParams(0, -2, 1f))
        radarRow.addView(
            ImageView(activity).apply {
                setImageResource(R.drawable.ic_chevron_right)
                imageTintList = ColorStateList.valueOf(activity.color(R.color.accent_mint))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            LinearLayout.LayoutParams(activity.dp(18), activity.dp(18))
        )
        radarCard.addView(radarRow, FrameLayout.LayoutParams(-1, -2))
        activity.addTo(b, radarCard, 16)

        // Section heading + total count badge
        val listHeader = activity.horizontal()
        listHeader.addView(
            activity.sectionHeading(activity.getString(R.string.ui_text_107)),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        if (d.baskets.isNotEmpty()) {
            listHeader.addView(
                activity.pillBadge(
                    activity.getString(R.string.shopping_lists_count, d.baskets.size),
                    R.color.accent_mint,
                    R.color.mint
                )
            )
        }
        activity.addTo(b, listHeader, 8)

        // Active / Archived filter chips with real counts and visible selected state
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
        fun makeFilterChip(label: String): Chip = Chip(activity).apply {
            id = View.generateViewId()
            text = label
            isCheckable = true
            isCheckedIconVisible = false
            chipCornerRadius = activity.dp(12).toFloat()
            chipStrokeWidth = activity.dp(1).toFloat()
            chipStrokeColor = chipStrokeStates
            chipBackgroundColor = chipBgStates
            setTextColor(chipTextStates)
            textSize = 13f
            minHeight = activity.dp(40)
            setEnsureMinTouchTargetSize(true)
        }

        val activeChip = makeFilterChip(activity.getString(R.string.shopping_filter_active, activeBaskets.size))
        val archivedChip = makeFilterChip(activity.getString(R.string.shopping_filter_archived, archivedBaskets.size))
        chipGroup.addView(activeChip)
        chipGroup.addView(archivedChip)
        chipGroup.check(if (activeFilter == FILTER_ARCHIVED) archivedChip.id else activeChip.id)
        activity.addTo(b, chipGroup, 10)

        val emptyContainer = activity.column()
        activity.addTo(b, emptyContainer, 0)

        val recycler = RecyclerView(activity).apply {
            layoutManager = LinearLayoutManager(activity)
            isNestedScrollingEnabled = false
        }
        val adapter = ShoppingSupport.ShoppingListAdapter(formatMoney) { basket ->
            if (!isBusy()) basketDetail(basket.id)
        }
        recycler.adapter = adapter
        activity.addTo(b, recycler, 6)

        fun bindFilteredList() {
            val selected = if (activeFilter == FILTER_ARCHIVED) archivedBaskets else activeBaskets
            val rows = selected.map { basket ->
                val items = d.basketItems[basket.id].orEmpty()
                val summary = ShoppingLogic.summarize(
                    items.map { ShoppingLogic.ShoppingEstimateItem(it.quantityMilli, it.estimate, it.checked) }
                )
                ShoppingSupport.ShoppingListRow(basket, summary)
            }
            adapter.rows = rows
            adapter.notifyDataSetChanged()

            emptyContainer.removeAllViews()
            if (rows.isNotEmpty()) {
                emptyContainer.visibility = View.GONE
                recycler.visibility = View.VISIBLE
            } else {
                recycler.visibility = View.GONE
                emptyContainer.visibility = View.VISIBLE
                renderEmptyListCard(emptyContainer, d.baskets.isEmpty(), activeBaskets.size, archivedBaskets.size) { nextFilter ->
                    activeFilter = nextFilter
                    chipGroup.check(if (nextFilter == FILTER_ARCHIVED) archivedChip.id else activeChip.id)
                }
            }
        }

        chipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            val checkedId = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            activeFilter = if (checkedId == archivedChip.id) FILTER_ARCHIVED else FILTER_ACTIVE
            bindFilteredList()
        }

        bindFilteredList()
    }

    private fun renderEmptyListCard(
        container: LinearLayout,
        allEmpty: Boolean,
        activeCount: Int,
        archivedCount: Int,
        onSwitchFilter: (String) -> Unit
    ) {
        activity.surfaceCard(container, R.color.surface, R.color.outline, 20, 20, 20, 8) { ev ->
            ev.gravity = Gravity.CENTER_HORIZONTAL
            ev.addView(
                ImageView(activity).apply {
                    setImageResource(R.drawable.ic_empty_shopping)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                LinearLayout.LayoutParams(activity.dp(96), activity.dp(96)).apply { bottomMargin = activity.dp(8) }
            )
            when {
                allEmpty -> {
                    activity.addTo(ev, activity.labelText(activity.getString(R.string.ui_text_106), 18, true).apply {
                        gravity = Gravity.CENTER
                    }, 4)
                    activity.addTo(ev, activity.labelText(activity.getString(R.string.ui_text_105), 13, false, R.color.muted).apply {
                        gravity = Gravity.CENTER
                    }, 14)
                    ev.addView(
                        activity.primaryButton(activity.getString(R.string.ui_text_104), R.color.mint, R.drawable.ic_add) {
                            if (!isBusy()) openListEditor(existing = null, returnToDetail = false)
                        },
                        LinearLayout.LayoutParams(-1, -2)
                    )
                }
                activeFilter == FILTER_ACTIVE -> {
                    activity.addTo(ev, activity.labelText(activity.getString(R.string.shopping_empty_active_title), 18, true).apply {
                        gravity = Gravity.CENTER
                    }, 4)
                    activity.addTo(ev, activity.labelText(activity.getString(R.string.shopping_empty_active_desc), 13, false, R.color.muted).apply {
                        gravity = Gravity.CENTER
                    }, 14)
                    activity.addTo(
                        ev,
                        activity.primaryButton(activity.getString(R.string.ui_text_104), R.color.mint, R.drawable.ic_add) {
                            if (!isBusy()) openListEditor(existing = null, returnToDetail = false)
                        },
                        8
                    )
                    if (archivedCount > 0) {
                        ev.addView(
                            activity.outlinedButton(
                                activity.getString(R.string.shopping_empty_archived_active_cta, archivedCount),
                                R.color.outline,
                                R.color.text
                            ) {
                                onSwitchFilter(FILTER_ARCHIVED)
                            },
                            LinearLayout.LayoutParams(-1, -2)
                        )
                    }
                }
                else -> {
                    activity.addTo(ev, activity.labelText(activity.getString(R.string.shopping_empty_archived_title), 18, true).apply {
                        gravity = Gravity.CENTER
                    }, 4)
                    activity.addTo(ev, activity.labelText(activity.getString(R.string.shopping_empty_archived_desc), 13, false, R.color.muted).apply {
                        gravity = Gravity.CENTER
                    }, 14)
                    if (activeCount > 0) {
                        ev.addView(
                            activity.outlinedButton(
                                activity.getString(R.string.shopping_empty_archived_back_cta),
                                R.color.accent_mint,
                                R.color.accent_mint
                            ) {
                                onSwitchFilter(FILTER_ACTIVE)
                            },
                            LinearLayout.LayoutParams(-1, -2)
                        )
                    }
                }
            }
        }
    }

    fun openListEditor(existing: Basket? = null, returnToDetail: Boolean = existing != null) {
        val owner = ownerProvider() ?: return
        listDraft = ShoppingListDraft(
            owner = owner,
            basketId = existing?.id,
            name = existing?.name.orEmpty(),
            dirty = false,
            returnToDetail = returnToDetail
        )
        renderListEditor()
    }

    private fun renderListEditor() {
        val draft = listDraft ?: return
        val existing = draft.basketId?.let { id -> dataProvider()?.baskets?.find { it.id == id } }
        val initialName = existing?.name.orEmpty()
        setPage("basketEdit")
        val title = activity.getString(
            if (existing == null) R.string.shopping_list_create_title else R.string.shopping_list_rename_title
        )
        val b = frameProvider(title, activity.getString(R.string.ui_text_102), true) {
            handleBackFromListEditor()
        }

        lateinit var nameField: ReceiptlyUi.FormField
        lateinit var saveBtn: MaterialButton

        val attemptSave: () -> Unit = {
            if (!isBusy() && saveBtn.isEnabled) {
                val cleanName = nameField.text()
                when {
                    cleanName.isBlank() -> {
                        nameField.setError(activity.getString(R.string.shopping_list_err_empty))
                    }
                    cleanName.length > ShoppingLogic.MAX_LIST_NAME_LENGTH -> {
                        nameField.setError(
                            activity.getString(R.string.shopping_list_err_too_long, ShoppingLogic.MAX_LIST_NAME_LENGTH)
                        )
                    }
                    else -> {
                        nameField.setError(null)
                        saveBtn.isEnabled = false
                        val row = existing?.let { old ->
                            Basket().apply {
                                id = old.id
                                owner = old.owner
                                name = cleanName
                                archived = old.archived
                                created = old.created
                                matches = old.matches
                            }
                        } ?: Basket().apply {
                            id = newId()
                            owner = draft.owner
                            name = cleanName
                            archived = false
                            created = System.currentTimeMillis()
                            matches = "[]"
                        }
                        mutate(
                            { ws ->
                                if (existing == null) ws.dao.insertBasket(row) else ws.dao.updateBasket(row)
                            },
                            {
                                listDraft = null
                                flushCurrentDraftInputs = null
                                activeFilter = if (row.archived) FILTER_ARCHIVED else FILTER_ACTIVE
                                basketDetail(row.id)
                            },
                            {
                                saveBtn.isEnabled = true
                            }
                        )
                    }
                }
            }
        }

        activity.surfaceCard(b, R.color.surface, R.color.outline, 20, 16, 16, 14) { formCard ->
            val headRow = activity.horizontal()
            headRow.addView(
                activity.iconTile(R.drawable.ic_basket, R.color.accent_mint, R.color.mint, 40, 20),
                LinearLayout.LayoutParams(activity.dp(40), activity.dp(40)).apply { marginEnd = activity.dp(12) }
            )
            val headCol = activity.column()
            headCol.addView(activity.labelText(title, 17, true).apply { setPadding(0, 0, 0, activity.dp(2)) })
            headCol.addView(
                activity.labelText(activity.getString(R.string.shopping_list_form_desc), 12, false, R.color.muted)
                    .apply { setPadding(0, 0, 0, 0) }
            )
            headRow.addView(headCol, LinearLayout.LayoutParams(0, -2, 1f))
            activity.addTo(formCard, headRow, 14)

            nameField = activity.formField(
                formCard,
                activity.getString(R.string.ui_text_101),
                draft.name,
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
                helperText = activity.getString(R.string.shopping_list_name_helper),
                imeOptions = EditorInfo.IME_ACTION_DONE,
                boxBgColorRes = R.color.card,
                gapDp = 6,
                clearable = true,
                onImeDone = attemptSave
            )
            nameField.edit.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    val current = s?.toString().orEmpty()
                    draft.name = current
                    draft.dirty = current.trim() != initialName.trim()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }

        flushCurrentDraftInputs = {
            draft.name = nameField.rawText()
            draft.dirty = draft.name.trim() != initialName.trim()
        }

        saveBtn = activity.primaryButton(activity.getString(R.string.ui_text_100), R.color.mint) {
            attemptSave()
        }
        activity.addTo(b, saveBtn, 12)
    }

    fun handleBackFromListEditor() {
        val draft = listDraft
        if (draft == null) {
            showTab()
            return
        }
        flushCurrentDraftInputs?.invoke()
        val exit: () -> Unit = {
            val basketId = draft.basketId
            val returnToDetail = draft.returnToDetail
            listDraft = null
            flushCurrentDraftInputs = null
            if (returnToDetail && basketId != null && dataProvider()?.baskets?.any { it.id == basketId } == true) {
                basketDetail(basketId)
            } else {
                switchToShoppingTab()
                renderShoppingHome()
            }
        }
        if (!draft.dirty) {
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

    fun handleBackFromBasketDetail() {
        activeBasketId = null
        pendingDetailScrollY = 0
        currentDetailScrollView = null
        switchToShoppingTab()
        renderShoppingHome()
    }

    fun basketDetail(id: String) {
        val d = dataProvider() ?: return
        val basket = d.baskets.find { it.id == id } ?: return
        activeBasketId = id
        listDraft = null
        itemDraft = null
        flushCurrentDraftInputs = null
        setPage("basket")

        val subtitle = activity.getString(
            if (basket.archived) R.string.shopping_detail_subtitle_archived else R.string.shopping_detail_subtitle_active
        )
        val b = frameProvider(basket.name, subtitle, true) {
            handleBackFromBasketDetail()
        }
        val scrollParent = b.parent as? ScrollView
        currentDetailScrollView = scrollParent

        val items = d.basketItems[id].orEmpty().toMutableList()
        var summary = ShoppingLogic.summarize(
            items.map { ShoppingLogic.ShoppingEstimateItem(it.quantityMilli, it.estimate, it.checked) }
        )
        val rawBasketRecs = d.reconciliations.filter { it.basketId == id }
        val basketAllocs = d.reconciliationAllocations.filter { it.basketId == id }
        val fulfillment = ReconciliationLogic.computeBasketFulfillment(
            items.map { it.toPlannedSource() },
            rawBasketRecs.map { it.toDomain() },
            basketAllocs.map { it.toDomain() }
        )
        val progressByItemId = fulfillment.itemProgress.associateBy { it.item.id }
        val legacyInfo = ReconciliationLogic.parseLegacyMatches(basket.matches)
        val showFulfillmentBadges = items.isNotEmpty() && !legacyInfo.hasLegacyHistory && !legacyInfo.isMalformed

        lateinit var estimateValueTv: TextView
        lateinit var coverageTv: TextView
        lateinit var progressBar: ProgressBar
        lateinit var progressTv: TextView

        fun bindSummaryViews(s: ShoppingLogic.ShoppingSummary) {
            estimateValueTv.text = when {
                s.overflowed -> activity.getString(R.string.shopping_detail_estimate_overflow_headline)
                !s.hasKnownEstimates -> activity.getString(R.string.shopping_detail_estimate_unknown_headline)
                else -> formatMoney(s.knownSubtotal!!)
            }
            coverageTv.text = when {
                s.totalItems == 0 -> activity.getString(R.string.shopping_detail_coverage_empty)
                !s.hasKnownEstimates -> activity.getString(R.string.shopping_detail_coverage_none, s.totalItems)
                s.isPartialEstimate -> activity.getString(
                    R.string.shopping_detail_coverage_partial,
                    s.knownEstimateCount,
                    s.totalItems,
                    s.unknownPriceCount
                )
                else -> activity.getString(R.string.shopping_detail_coverage_full, s.totalItems)
            }
            progressBar.max = maxOf(1, s.totalItems)
            progressBar.progress = s.checkedCount
            progressTv.text = activity.getString(R.string.shopping_detail_progress, s.checkedCount, s.totalItems)
        }

        // Compact Mint Summary Card
        activity.surfaceCard(b, R.color.mint, null, 22, 18, 16, 12) { hero ->
            val topRow = activity.horizontal()
            topRow.addView(
                activity.eyebrowText(activity.getString(R.string.ui_text_98), R.color.ink).apply { alpha = 0.72f },
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            topRow.addView(
                TextView(activity).apply {
                    text = activity.getString(
                        if (basket.archived) R.string.shopping_status_archived else R.string.shopping_status_active
                    )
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

            estimateValueTv = activity.labelText("", 30, true, R.color.ink).apply {
                setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL))
                letterSpacing = -0.02f
                maxLines = 1
                TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 20, 30, 1, TypedValue.COMPLEX_UNIT_SP)
            }
            activity.addTo(hero, estimateValueTv, 4)

            coverageTv = activity.labelText("", 13, false, R.color.ink).apply { alpha = 0.85f }
            activity.addTo(hero, coverageTv, 10)

            progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
                progressTintList = ColorStateList.valueOf(activity.color(R.color.ink))
                progressBackgroundTintList = ColorStateList.valueOf(activity.tinted(R.color.ink, 55))
            }
            hero.addView(progressBar, LinearLayout.LayoutParams(-1, activity.dp(6)).apply { bottomMargin = activity.dp(6) })

            progressTv = activity.labelText("", 12, true, R.color.ink).apply { alpha = 0.88f }
            hero.addView(progressTv)
        }
        bindSummaryViews(summary)

        if (showFulfillmentBadges) {
            activity.surfaceCard(b, R.color.surface, R.color.outline, 18, 16, 14, 12) { fCard ->
                activity.addTo(
                    fCard,
                    activity.eyebrowText(activity.getString(R.string.shopping_fulfillment_eyebrow), R.color.accent_mint),
                    4
                )
                activity.addTo(
                    fCard,
                    activity.labelText(
                        activity.getString(
                            R.string.shopping_fulfillment_headline,
                            fulfillment.fulfilledItemCount,
                            fulfillment.totalPlannedItems
                        ),
                        16,
                        true
                    ),
                    2
                )
                activity.addTo(
                    fCard,
                    activity.labelText(
                        activity.getString(
                            R.string.shopping_fulfillment_sub,
                            fulfillment.partialItemCount,
                            fulfillment.unfulfilledItemCount
                        ),
                        12,
                        false,
                        R.color.muted
                    ),
                    if (fulfillment.totalComparableAllocations > 0) 6 else 0
                )
                if (fulfillment.totalComparableAllocations > 0) {
                    val diff = fulfillment.totalComparableActual - fulfillment.totalComparableEstimate
                    val diffText = when {
                        diff > 0L -> activity.getString(R.string.match_summary_diff_over, formatMoney(diff))
                        diff < 0L -> activity.getString(R.string.match_summary_diff_under, formatMoney(abs(diff)))
                        else -> activity.getString(R.string.match_summary_diff_exact)
                    }
                    fCard.addView(
                        activity.labelText(
                            activity.getString(
                                R.string.shopping_fulfillment_compare_summary,
                                formatMoney(fulfillment.totalComparableEstimate),
                                formatMoney(fulfillment.totalComparableActual),
                                diffText,
                                fulfillment.totalComparableAllocations
                            ),
                            12,
                            false,
                            R.color.accent_mint
                        )
                    )
                }
            }
        }

        if (fulfillment.hasStaleReconciliations) {
            activity.statusBanner(
                b,
                R.drawable.ic_warning,
                R.color.accent_coral,
                R.color.coral,
                activity.getString(R.string.shopping_fulfillment_stale_banner_title),
                activity.getString(R.string.shopping_fulfillment_stale_banner_desc),
                12
            )
        }

        if (legacyInfo.hasLegacyHistory || legacyInfo.isMalformed) {
            activity.statusBanner(
                b,
                R.drawable.ic_warning,
                R.color.accent_gold,
                R.color.gold,
                activity.getString(R.string.shopping_legacy_banner_title),
                activity.getString(R.string.shopping_legacy_banner_desc),
                12
            )
        }

        if (basket.archived) {
            activity.statusBanner(
                b,
                R.drawable.ic_info,
                R.color.accent_mint,
                R.color.mint,
                activity.getString(R.string.shopping_status_archived),
                activity.getString(R.string.shopping_detail_archived_note),
                12
            )
        }

        // Frequently used quick actions
        val actionPair = activity.horizontal()
        val addManualBtn = activity.primaryButton(activity.getString(R.string.ui_text_28), R.color.mint, R.drawable.ic_add) {
            if (!isBusy()) {
                pendingDetailScrollY = scrollParent?.scrollY ?: 0
                openItemEditor(basket, existing = null, history = null)
            }
        }
        val fromHistoryBtn = activity.secondaryButton(activity.getString(R.string.ui_text_97), R.drawable.ic_price_radar) {
            if (!isBusy()) {
                pendingDetailScrollY = scrollParent?.scrollY ?: 0
                openHistoryPicker(basket)
            }
        }
        actionPair.addView(addManualBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(6) })
        actionPair.addView(fromHistoryBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = activity.dp(6) })
        activity.addTo(b, actionPair, 14)

        // Checklist section header
        val itemsHeader = activity.horizontal()
        itemsHeader.addView(
            activity.sectionHeading(activity.getString(R.string.shopping_detail_items_title)),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        if (items.isNotEmpty()) {
            itemsHeader.addView(
                activity.pillBadge(
                    activity.getString(R.string.shopping_detail_items_count, items.size),
                    R.color.accent_mint,
                    R.color.mint
                )
            )
        }
        activity.addTo(b, itemsHeader, 8)

        if (items.isEmpty()) {
            activity.surfaceCard(b, R.color.surface, R.color.outline, 18, 18, 18, 14) { emptyBox ->
                emptyBox.gravity = Gravity.CENTER_HORIZONTAL
                emptyBox.addView(
                    activity.iconTile(R.drawable.ic_basket, R.color.accent_mint, R.color.mint, 44, 22),
                    LinearLayout.LayoutParams(activity.dp(44), activity.dp(44)).apply { bottomMargin = activity.dp(8) }
                )
                activity.addTo(emptyBox, activity.labelText(activity.getString(R.string.shopping_detail_empty_items_title), 16, true).apply {
                    gravity = Gravity.CENTER
                }, 4)
                emptyBox.addView(activity.labelText(activity.getString(R.string.shopping_detail_empty_items_desc), 13, false, R.color.muted).apply {
                    gravity = Gravity.CENTER
                })
            }
        } else {
            val recycler = RecyclerView(activity).apply {
                layoutManager = LinearLayoutManager(activity)
                isNestedScrollingEnabled = false
                itemAnimator = null
            }
            lateinit var itemAdapter: ShoppingSupport.ShoppingItemAdapter
            itemAdapter = ShoppingSupport.ShoppingItemAdapter(
                formatMoney = formatMoney,
                onToggleChecked = { item, checked, position ->
                    if (isBusy()) {
                        itemAdapter.notifyItemChanged(position)
                        return@ShoppingItemAdapter
                    }
                    item.checked = checked
                    itemAdapter.notifyItemChanged(position)
                    summary = ShoppingLogic.summarize(
                        items.map { ShoppingLogic.ShoppingEstimateItem(it.quantityMilli, it.estimate, it.checked) }
                    )
                    bindSummaryViews(summary)

                    val snapshot = BasketItem().apply {
                        this.id = item.id
                        this.owner = item.owner
                        this.basketId = item.basketId
                        this.name = item.name
                        this.quantityMilli = item.quantityMilli
                        this.unit = item.unit
                        this.estimate = item.estimate
                        this.source = item.source
                        this.checked = checked
                    }
                    persistItemCheck(snapshot) {
                        if (item.checked == checked) {
                            item.checked = !checked
                            val currentPos = items.indexOfFirst { it.id == item.id }
                            if (currentPos >= 0) itemAdapter.notifyItemChanged(currentPos)
                            summary = ShoppingLogic.summarize(
                                items.map { ShoppingLogic.ShoppingEstimateItem(it.quantityMilli, it.estimate, it.checked) }
                            )
                            bindSummaryViews(summary)
                        }
                    }
                },
                onEdit = { item ->
                    if (!isBusy()) {
                        if (progressByItemId[item.id]?.isProtected == true) {
                            MaterialAlertDialogBuilder(activity)
                                .setTitle(activity.getString(R.string.shopping_item_protected_title))
                                .setMessage(activity.getString(R.string.shopping_item_protected_edit_desc))
                                .setPositiveButton(activity.getString(R.string.ui_text_66), null)
                                .show()
                        } else {
                            pendingDetailScrollY = scrollParent?.scrollY ?: 0
                            openItemEditor(basket, existing = item, history = null)
                        }
                    }
                },
                onDelete = { item ->
                    if (!isBusy()) {
                        if (progressByItemId[item.id]?.isProtected == true) {
                            MaterialAlertDialogBuilder(activity)
                                .setTitle(activity.getString(R.string.shopping_item_protected_title))
                                .setMessage(activity.getString(R.string.shopping_item_protected_delete_desc))
                                .setPositiveButton(activity.getString(R.string.ui_text_66), null)
                                .show()
                        } else {
                            MaterialAlertDialogBuilder(activity)
                                .setTitle(activity.getString(R.string.ui_text_93))
                                .setMessage(activity.getString(R.string.shopping_item_delete_desc, item.name))
                                .setNegativeButton(activity.getString(R.string.ui_text_183), null)
                                .setPositiveButton(activity.getString(R.string.ui_text_94)) { _, _ ->
                                    pendingDetailScrollY = scrollParent?.scrollY ?: 0
                                    workAction(
                                        { ws -> ws.deleteBasketItemSafely(item.id) },
                                        { basketDetail(id) },
                                        { err ->
                                            showMessage(
                                                if (err is ProtectedBasketItemException) {
                                                    activity.getString(R.string.shopping_item_protected_delete_desc)
                                                } else {
                                                    activity.getString(R.string.ui_text_185)
                                                }
                                            )
                                        }
                                    )
                                }
                                .show()
                        }
                    }
                }
            )
            itemAdapter.progressByItemId = progressByItemId
            itemAdapter.showFulfillmentStatus = showFulfillmentBadges
            itemAdapter.rows = items
            recycler.adapter = itemAdapter
            activity.addTo(b, recycler, 12)
        }

        // Reconciliation & existing snapshots
        activity.addTo(b, activity.sectionHeading(activity.getString(R.string.shopping_item_reconcile_section)), 8)

        activity.addTo(
            b,
            activity.outlinedButton(
                activity.getString(R.string.ui_text_92),
                R.color.accent_mint,
                R.color.accent_mint,
                R.drawable.ic_receipt
            ) {
                if (!isBusy()) {
                    pendingDetailScrollY = scrollParent?.scrollY ?: 0
                    openReceiptPickerForBasket(basket)
                }
            },
            10
        )

        if (rawBasketRecs.isNotEmpty() || legacyInfo.entries.isNotEmpty()) {
            activity.addTo(b, activity.sectionHeading(activity.getString(R.string.shopping_rec_history_title)), 8)
            rawBasketRecs.sortedByDescending { it.confirmedAt }.forEach { rec ->
                activity.surfaceCard(b, R.color.surface, R.color.outline, 16, 14, 12, 8) { recCard ->
                    val topRow = activity.horizontal()
                    topRow.addView(
                        activity.labelText(rec.merchantSnapshot, 15, true),
                        LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(8) }
                    )
                    val (statusLabel, fgRes, bgRes) = when {
                        rec.status == ReconciliationLogic.STATUS_UNDONE -> Triple(
                            activity.getString(R.string.shopping_rec_status_undone),
                            R.color.muted,
                            R.color.outline
                        )
                        rec.status == ReconciliationLogic.STATUS_STALE && rec.sourceState == ReconciliationLogic.SOURCE_DELETED -> Triple(
                            activity.getString(R.string.shopping_rec_status_stale_deleted),
                            R.color.accent_coral,
                            R.color.coral
                        )
                        rec.status == ReconciliationLogic.STATUS_STALE -> Triple(
                            activity.getString(R.string.shopping_rec_status_stale_modified),
                            R.color.accent_gold,
                            R.color.gold
                        )
                        else -> Triple(
                            activity.getString(R.string.shopping_rec_status_active),
                            R.color.accent_mint,
                            R.color.mint
                        )
                    }
                    topRow.addView(activity.pillBadge(statusLabel, fgRes, bgRes))
                    activity.addTo(recCard, topRow, 4)

                    activity.addTo(
                        recCard,
                        activity.labelText(
                            activity.getString(
                                R.string.shopping_rec_row_meta,
                                rec.receiptDateSnapshot,
                                rec.matchedCount,
                                formatMoney(rec.matchedActualTotal),
                                formatMoney(rec.additionalActualTotal)
                            ),
                            12,
                            false,
                            R.color.muted
                        ),
                        if (rec.comparableCount > 0) 2 else 8
                    )
                    if (rec.comparableCount > 0) {
                        activity.addTo(
                            recCard,
                            activity.labelText(
                                activity.getString(
                                    R.string.shopping_rec_row_compare,
                                    formatMoney(rec.comparableEstimateTotal),
                                    formatMoney(rec.comparableActualTotal)
                                ),
                                12,
                                true,
                                R.color.accent_mint
                            ),
                            8
                        )
                    }

                    val btnRow = activity.horizontal()
                    val detailBtn = activity.secondaryButton(activity.getString(R.string.shopping_rec_detail_btn)) {
                        if (!isBusy()) showReconciliationSnapshotDialog(rec, d)
                    }
                    if (rec.status != ReconciliationLogic.STATUS_UNDONE) {
                        val undoBtn = activity.outlinedButton(
                            activity.getString(R.string.shopping_rec_undo_btn),
                            R.color.coral,
                            R.color.accent_coral
                        ) {
                            if (!isBusy()) {
                                MaterialAlertDialogBuilder(activity)
                                    .setTitle(activity.getString(R.string.shopping_rec_undo_title))
                                    .setMessage(
                                        activity.getString(
                                            R.string.shopping_rec_undo_desc,
                                            rec.merchantSnapshot,
                                            rec.receiptDateSnapshot
                                        )
                                    )
                                    .setNegativeButton(activity.getString(R.string.ui_text_183), null)
                                    .setPositiveButton(activity.getString(R.string.shopping_rec_undo_confirm)) { _, _ ->
                                        pendingDetailScrollY = scrollParent?.scrollY ?: 0
                                        workAction(
                                            { ws -> ws.undoReconciliation(rec.id) },
                                            {
                                                showMessage(activity.getString(R.string.shopping_rec_undone_toast))
                                                basketDetail(id)
                                            },
                                            { showMessage(activity.getString(R.string.ui_text_185)) }
                                        )
                                    }
                                    .show()
                            }
                        }
                        btnRow.addView(detailBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(6) })
                        btnRow.addView(undoBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = activity.dp(6) })
                        recCard.addView(btnRow)
                    } else {
                        recCard.addView(detailBtn)
                    }
                }
            }

            legacyInfo.entries.forEach { match ->
                activity.surfaceCard(b, R.color.surface, R.color.outline, 16, 14, 12, 8) { mCard ->
                    val headRow = activity.horizontal()
                    headRow.addView(
                        activity.labelText(match.merchant.ifBlank { activity.getString(R.string.display_name_missing) }, 15, true),
                        LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(8) }
                    )
                    headRow.addView(activity.pillBadge(activity.getString(R.string.shopping_legacy_badge), R.color.accent_gold, R.color.gold))
                    activity.addTo(mCard, headRow, 4)
                    activity.addTo(
                        mCard,
                        activity.labelText(
                            activity.getString(R.string.shopping_legacy_row_meta, match.count, formatMoney(match.actual)),
                            12,
                            false,
                            R.color.muted
                        ),
                        6
                    )
                    if (d.receipts.none { r -> r.id == match.receiptId }) {
                        activity.addTo(
                            mCard,
                            activity.labelText(activity.getString(R.string.ui_text_88), 12, false, R.color.accent_gold),
                            6
                        )
                    }
                    mCard.addView(
                        activity.secondaryButton(activity.getString(R.string.ui_text_87)) {
                            MaterialAlertDialogBuilder(activity)
                                .setTitle(activity.getString(R.string.ui_text_86))
                                .setMessage(match.summary)
                                .setPositiveButton(activity.getString(R.string.ui_text_66), null)
                                .show()
                        }
                    )
                }
            }
        }

        // Archive / Reactivate + Rename pair
        val managePair = activity.horizontal()
        val archiveBtn = activity.secondaryButton(
            activity.getString(if (basket.archived) R.string.shopping_item_reactivate_btn else R.string.shopping_item_archive_btn)
        ) {
            if (!isBusy()) {
                pendingDetailScrollY = scrollParent?.scrollY ?: 0
                val updated = Basket().apply {
                    this.id = basket.id
                    this.owner = basket.owner
                    this.name = basket.name
                    this.archived = !basket.archived
                    this.created = basket.created
                    this.matches = basket.matches
                }
                mutate(
                    { ws -> ws.dao.updateBasket(updated) },
                    {
                        activeFilter = if (updated.archived) FILTER_ARCHIVED else FILTER_ACTIVE
                        basketDetail(id)
                    },
                    {}
                )
            }
        }
        val renameBtn = activity.outlinedButton(
            activity.getString(R.string.ui_text_85),
            R.color.outline,
            R.color.text,
            R.drawable.ic_edit
        ) {
            if (!isBusy()) {
                pendingDetailScrollY = scrollParent?.scrollY ?: 0
                openListEditor(existing = basket, returnToDetail = true)
            }
        }
        managePair.addView(archiveBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(6) })
        managePair.addView(renameBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = activity.dp(6) })
        activity.addTo(b, managePair, 10)

        activity.addTo(
            b,
            activity.destructiveButton(activity.getString(R.string.ui_text_84), R.drawable.ic_delete) {
                if (!isBusy()) {
                    val hasProtected = rawBasketRecs.any {
                        it.status == ReconciliationLogic.STATUS_ACTIVE || it.status == ReconciliationLogic.STATUS_STALE
                    } || legacyInfo.hasLegacyHistory
                    if (hasProtected) {
                        val builder = MaterialAlertDialogBuilder(activity)
                            .setTitle(activity.getString(R.string.shopping_list_protected_delete_title))
                            .setMessage(activity.getString(R.string.shopping_list_protected_delete_desc))
                            .setNegativeButton(activity.getString(R.string.ui_text_183), null)
                        if (!basket.archived) {
                            builder.setPositiveButton(activity.getString(R.string.shopping_list_archive_instead_btn)) { _, _ ->
                                val archivedRow = Basket().apply {
                                    this.id = basket.id
                                    this.owner = basket.owner
                                    this.name = basket.name
                                    this.archived = true
                                    this.created = basket.created
                                    this.matches = basket.matches
                                }
                                mutate(
                                    { ws -> ws.dao.updateBasket(archivedRow) },
                                    {
                                        activeFilter = FILTER_ARCHIVED
                                        basketDetail(id)
                                    },
                                    {}
                                )
                            }
                        }
                        builder.show()
                    } else {
                        MaterialAlertDialogBuilder(activity)
                            .setTitle(activity.getString(R.string.ui_text_83))
                            .setMessage(activity.getString(R.string.ui_text_82))
                            .setNegativeButton(activity.getString(R.string.ui_text_183), null)
                            .setPositiveButton(activity.getString(R.string.ui_text_94)) { _, _ ->
                                workAction(
                                    { ws -> ws.deleteBasketSafely(id) },
                                    {
                                        activeBasketId = null
                                        pendingDetailScrollY = 0
                                        switchToShoppingTab()
                                        renderShoppingHome()
                                    },
                                    { err ->
                                        showMessage(
                                            if (err is ProtectedBasketException) {
                                                activity.getString(R.string.shopping_list_protected_delete_desc)
                                            } else {
                                                activity.getString(R.string.ui_text_185)
                                            }
                                        )
                                    }
                                )
                            }
                            .show()
                    }
                }
            },
            12
        )

        if (pendingDetailScrollY > 0 && scrollParent != null) {
            val targetY = pendingDetailScrollY
            pendingDetailScrollY = 0
            scrollParent.post { scrollParent.scrollTo(0, targetY) }
        }
    }

    private fun showReconciliationSnapshotDialog(rec: Reconciliation, d: Workspace.Data) {
        val allocs = d.reconciliationAllocations
            .filter { it.reconciliationId == rec.id }
            .sortedBy { it.position }
        val compareLine = if (rec.comparableCount > 0) {
            activity.getString(
                R.string.shopping_rec_snapshot_compare_fmt,
                formatMoney(rec.comparableEstimateTotal),
                formatMoney(rec.comparableActualTotal),
                rec.comparableCount
            )
        } else {
            activity.getString(R.string.shopping_rec_snapshot_no_compare)
        }
        val lines = mutableListOf<String>()
        when {
            rec.status == ReconciliationLogic.STATUS_STALE && rec.sourceState == ReconciliationLogic.SOURCE_DELETED -> {
                lines.add(activity.getString(R.string.shopping_rec_snapshot_deleted_note))
            }
            rec.status == ReconciliationLogic.STATUS_STALE -> {
                lines.add(activity.getString(R.string.shopping_rec_snapshot_modified_note))
            }
            rec.status == ReconciliationLogic.STATUS_UNDONE -> {
                lines.add(activity.getString(R.string.shopping_rec_snapshot_undone_note))
            }
        }
        lines.add(
            activity.getString(
                R.string.shopping_rec_snapshot_header_fmt,
                rec.merchantSnapshot,
                rec.receiptDateSnapshot,
                formatMoney(rec.receiptTotalSnapshot),
                formatMoney(rec.matchedActualTotal),
                rec.matchedCount,
                formatMoney(rec.additionalActualTotal),
                compareLine
            )
        )
        allocs.forEach { alloc ->
            if (alloc.allocationType == ReconciliationLogic.ALLOC_MATCHED && alloc.matchedQtyMilli > 0L) {
                val estStr = alloc.comparableEstimateAmount?.let(formatMoney)
                    ?: activity.getString(R.string.match_planned_est_unknown)
                lines.add(
                    activity.getString(
                        R.string.shopping_rec_snapshot_alloc_matched_fmt,
                        alloc.receiptItemNameSnapshot,
                        ShoppingLogic.formatQuantity(alloc.matchedQtyMilli),
                        alloc.unitSnapshot,
                        alloc.basketItemNameSnapshot,
                        formatMoney(alloc.matchedAmount),
                        estStr
                    )
                )
            }
            if (alloc.additionalQtyMilli > 0L) {
                lines.add(
                    activity.getString(
                        R.string.shopping_rec_snapshot_alloc_add_fmt,
                        alloc.receiptItemNameSnapshot,
                        ShoppingLogic.formatQuantity(alloc.additionalQtyMilli),
                        alloc.unitSnapshot,
                        formatMoney(alloc.additionalAmount)
                    )
                )
            }
        }
        val payloadObj = runCatching { JSONObject(rec.payload) }.getOrNull()
        val unmatchedArr = payloadObj?.optJSONArray("unmatchedPlanned")
        if (unmatchedArr != null) {
            for (i in 0 until unmatchedArr.length()) {
                val u = unmatchedArr.optJSONObject(i) ?: continue
                lines.add(
                    activity.getString(
                        R.string.shopping_rec_snapshot_unmatched_fmt,
                        u.optString("name"),
                        ShoppingLogic.formatQuantity(u.optLong("remainingQtyMilli")),
                        u.optString("unit")
                    )
                )
            }
        }
        val excludedArr = payloadObj?.optJSONArray("excludedLines")
        if (excludedArr != null) {
            for (i in 0 until excludedArr.length()) {
                val ex = excludedArr.optJSONObject(i) ?: continue
                val reason = when (ex.optString("reason")) {
                    ReconciliationLogic.ExclusionReason.UNVERIFIED.name -> activity.getString(R.string.match_excluded_reason_unverified)
                    ReconciliationLogic.ExclusionReason.INVALID_QUANTITY.name -> activity.getString(R.string.match_excluded_reason_qty)
                    ReconciliationLogic.ExclusionReason.MISSING_NAME.name -> activity.getString(R.string.match_excluded_reason_name)
                    ReconciliationLogic.ExclusionReason.MISSING_UNIT.name -> activity.getString(R.string.match_excluded_reason_unit)
                    else -> activity.getString(R.string.match_excluded_reason_amount)
                }
                lines.add(
                    activity.getString(
                        R.string.shopping_rec_snapshot_excluded_fmt,
                        reason,
                        ex.optString("name")
                    )
                )
            }
        }
        val receiptExists = d.receipts.any { it.id == rec.receiptId }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.shopping_rec_snapshot_title))
            .setMessage(lines.joinToString("\n\n"))
            .setPositiveButton(activity.getString(R.string.ui_text_66), null)
        if (receiptExists) {
            dialog.setNeutralButton(activity.getString(R.string.shopping_rec_snapshot_open_receipt)) { _, _ ->
                openReceiptDetail(rec.receiptId)
            }
        }
        dialog.show()
    }

    fun openItemEditor(
        basket: Basket,
        existing: BasketItem? = null,
        history: ShoppingHistoryEntry? = null
    ) {
        val owner = ownerProvider() ?: return
        activeBasketId = basket.id
        val initialQty = existing?.let { ShoppingLogic.formatQuantity(it.quantityMilli) } ?: "1"
        val initialUnit = existing?.unit ?: history?.unit ?: "pcs"
        val initialPrice = existing?.estimate?.toString() ?: history?.unitPrice?.toString().orEmpty()
        itemDraft = ShoppingItemDraft(
            owner = owner,
            basketId = basket.id,
            itemId = existing?.id,
            name = existing?.name ?: history?.name.orEmpty(),
            quantityText = initialQty,
            unit = initialUnit,
            priceText = initialPrice,
            historyMerchant = history?.merchant,
            historyDate = history?.date,
            historyName = history?.name,
            historyUnit = history?.unit,
            historyUnitPrice = history?.unitPrice,
            existingSource = existing?.source,
            existingName = existing?.name,
            existingUnit = existing?.unit,
            existingPrice = existing?.estimate,
            dirty = history != null
        )
        renderItemEditor()
    }

    private fun renderItemEditor() {
        val draft = itemDraft ?: return
        val basket = dataProvider()?.baskets?.find { it.id == draft.basketId } ?: return
        val existing = draft.itemId?.let { id -> dataProvider()?.basketItems?.get(basket.id)?.find { it.id == id } }
        setPage("basketItem")

        val title = activity.getString(
            if (existing == null) R.string.shopping_item_editor_add_title else R.string.shopping_item_editor_edit_title
        )
        val b = frameProvider(title, activity.getString(R.string.shopping_item_editor_subtitle), true) {
            handleBackFromItemEditor()
        }

        if (draft.historyUnitPrice != null && draft.historyMerchant != null && draft.historyDate != null) {
            activity.statusBanner(
                b,
                R.drawable.ic_info,
                R.color.accent_mint,
                R.color.mint,
                activity.getString(R.string.shopping_item_history_note_title),
                activity.getString(
                    R.string.shopping_item_history_note_desc,
                    draft.historyMerchant,
                    draft.historyDate
                ),
                12
            )
        }

        lateinit var nameField: ReceiptlyUi.FormField
        lateinit var qtyField: ReceiptlyUi.FormField
        lateinit var unitField: ReceiptlyUi.FormField
        lateinit var priceField: ReceiptlyUi.FormField
        lateinit var previewSubtotalTv: TextView
        lateinit var previewSourceTv: TextView
        lateinit var saveBtn: MaterialButton

        val initialName = existing?.name ?: draft.historyName.orEmpty()
        val initialQty = existing?.let { ShoppingLogic.formatQuantity(it.quantityMilli) } ?: "1"
        val initialUnit = existing?.unit ?: draft.historyUnit ?: "pcs"
        val initialPrice = existing?.estimate?.toString() ?: draft.historyUnitPrice?.toString().orEmpty()

        fun syncDraftFromFields() {
            draft.name = nameField.rawText()
            draft.quantityText = qtyField.rawText()
            draft.unit = unitField.rawText()
            draft.priceText = priceField.rawText()
            draft.dirty = (draft.historyUnitPrice != null) ||
                draft.name.trim() != initialName.trim() ||
                draft.quantityText.trim() != initialQty.trim() ||
                draft.unit.trim() != initialUnit.trim() ||
                draft.priceText.trim() != initialPrice.trim()
        }

        fun updatePreview() {
            val cleanName = nameField.text()
            val cleanUnit = unitField.text()
            val parsedQty = ReceiptLogic.quantity(qtyField.text())
            val parsedPrice = ShoppingLogic.parseOptionalPrice(priceField.text())

            when (parsedPrice) {
                is ShoppingLogic.ParsedOptionalPrice.Unknown -> {
                    previewSubtotalTv.text = activity.getString(R.string.shopping_item_preview_unknown)
                    previewSubtotalTv.setTextColor(activity.color(R.color.muted))
                    previewSourceTv.text = activity.getString(R.string.shopping_item_preview_source_none)
                    previewSourceTv.setTextColor(activity.color(R.color.muted))
                }
                is ShoppingLogic.ParsedOptionalPrice.Invalid -> {
                    previewSubtotalTv.text = activity.getString(R.string.shopping_item_preview_invalid)
                    previewSubtotalTv.setTextColor(activity.color(R.color.accent_coral))
                    previewSourceTv.text = activity.getString(R.string.shopping_item_preview_source_none)
                    previewSourceTv.setTextColor(activity.color(R.color.muted))
                }
                is ShoppingLogic.ParsedOptionalPrice.Known -> {
                    if (parsedQty == null) {
                        previewSubtotalTv.text = activity.getString(R.string.shopping_item_preview_invalid)
                        previewSubtotalTv.setTextColor(activity.color(R.color.accent_coral))
                    } else {
                        val line = ShoppingLogic.calculateLineEstimate(parsedQty, parsedPrice.amount)
                        if (line == null) {
                            previewSubtotalTv.text = activity.getString(R.string.shopping_item_err_overflow)
                            previewSubtotalTv.setTextColor(activity.color(R.color.accent_coral))
                        } else {
                            previewSubtotalTv.text = activity.getString(
                                R.string.shopping_item_preview_known,
                                formatMoney(line)
                            )
                            previewSubtotalTv.setTextColor(activity.color(R.color.accent_mint))
                        }
                    }
                    val resolvedSource = ShoppingLogic.resolveEstimateSource(
                        productName = cleanName,
                        unit = cleanUnit,
                        parsedPrice = parsedPrice.amount,
                        historySource = draft.historySourceLabel(),
                        historyName = draft.historyName,
                        historyUnit = draft.historyUnit,
                        historyPrice = draft.historyUnitPrice,
                        existingSource = draft.existingSource,
                        existingName = draft.existingName,
                        existingUnit = draft.existingUnit,
                        existingPrice = draft.existingPrice
                    )
                    previewSourceTv.text = if (resolvedSource == ShoppingLogic.SOURCE_MANUAL) {
                        activity.getString(R.string.shopping_item_preview_source_manual)
                    } else {
                        activity.getString(R.string.shopping_item_preview_source, resolvedSource)
                    }
                    previewSourceTv.setTextColor(
                        activity.color(if (resolvedSource.startsWith("Historis")) R.color.accent_mint else R.color.muted)
                    )
                }
            }
        }

        val attemptSave: () -> Unit = {
            if (!isBusy() && saveBtn.isEnabled) {
                val cleanName = nameField.text()
                val cleanUnit = unitField.text()
                val parsedQty = ReceiptLogic.quantity(qtyField.text())
                val parsedPrice = ShoppingLogic.parseOptionalPrice(priceField.text())

                var valid = true
                when {
                    cleanName.isBlank() -> {
                        nameField.setError(activity.getString(R.string.shopping_item_err_name))
                        valid = false
                    }
                    cleanName.length > ShoppingLogic.MAX_ITEM_NAME_LENGTH -> {
                        nameField.setError(
                            activity.getString(R.string.shopping_item_err_name_long, ShoppingLogic.MAX_ITEM_NAME_LENGTH)
                        )
                        valid = false
                    }
                    else -> nameField.setError(null)
                }

                if (parsedQty == null) {
                    qtyField.setError(activity.getString(R.string.shopping_item_err_qty))
                    valid = false
                } else {
                    qtyField.setError(null)
                }

                when {
                    cleanUnit.isBlank() -> {
                        unitField.setError(activity.getString(R.string.shopping_item_err_unit))
                        valid = false
                    }
                    cleanUnit.length > ShoppingLogic.MAX_UNIT_LENGTH -> {
                        unitField.setError(
                            activity.getString(R.string.shopping_item_err_unit_long, ShoppingLogic.MAX_UNIT_LENGTH)
                        )
                        valid = false
                    }
                    else -> unitField.setError(null)
                }

                var resolvedPrice: Long? = null
                when (parsedPrice) {
                    is ShoppingLogic.ParsedOptionalPrice.Unknown -> {
                        priceField.setError(null)
                    }
                    is ShoppingLogic.ParsedOptionalPrice.Invalid -> {
                        priceField.setError(activity.getString(R.string.shopping_item_err_price))
                        valid = false
                    }
                    is ShoppingLogic.ParsedOptionalPrice.Known -> {
                        if (parsedQty != null && ShoppingLogic.calculateLineEstimate(parsedQty, parsedPrice.amount) == null) {
                            priceField.setError(activity.getString(R.string.shopping_item_err_overflow))
                            valid = false
                        } else {
                            priceField.setError(null)
                            resolvedPrice = parsedPrice.amount
                        }
                    }
                }

                if (!valid || parsedQty == null) {
                    showMessage(activity.getString(R.string.ui_text_74))
                } else {
                    saveBtn.isEnabled = false
                    val resolvedSource = ShoppingLogic.resolveEstimateSource(
                        productName = cleanName,
                        unit = cleanUnit,
                        parsedPrice = resolvedPrice,
                        historySource = draft.historySourceLabel(),
                        historyName = draft.historyName,
                        historyUnit = draft.historyUnit,
                        historyPrice = draft.historyUnitPrice,
                        existingSource = draft.existingSource,
                        existingName = draft.existingName,
                        existingUnit = draft.existingUnit,
                        existingPrice = draft.existingPrice
                    )
                    val row = existing?.let { old ->
                        BasketItem().apply {
                            this.id = old.id
                            this.owner = old.owner
                            this.basketId = old.basketId
                            this.name = cleanName
                            this.quantityMilli = parsedQty
                            this.unit = cleanUnit
                            this.estimate = resolvedPrice
                            this.source = resolvedSource
                            this.checked = old.checked
                        }
                    } ?: BasketItem().apply {
                        this.id = newId()
                        this.owner = draft.owner
                        this.basketId = basket.id
                        this.name = cleanName
                        this.quantityMilli = parsedQty
                        this.unit = cleanUnit
                        this.estimate = resolvedPrice
                        this.source = resolvedSource
                        this.checked = false
                    }
                    if (existing == null) {
                        mutate(
                            { ws -> ws.dao.insertBasketItem(row) },
                            {
                                itemDraft = null
                                flushCurrentDraftInputs = null
                                basketDetail(basket.id)
                            },
                            {
                                saveBtn.isEnabled = true
                            }
                        )
                    } else {
                        workAction(
                            { ws -> ws.updateBasketItemSafely(row) },
                            {
                                itemDraft = null
                                flushCurrentDraftInputs = null
                                basketDetail(basket.id)
                            },
                            { err ->
                                saveBtn.isEnabled = true
                                showMessage(
                                    if (err is ProtectedBasketItemException) {
                                        activity.getString(R.string.shopping_item_protected_edit_desc)
                                    } else {
                                        activity.getString(R.string.ui_text_185)
                                    }
                                )
                            }
                        )
                    }
                }
            }
        }

        activity.surfaceCard(b, R.color.surface, R.color.outline, 20, 16, 16, 12) { formCard ->
            nameField = activity.formField(
                formCard,
                activity.getString(R.string.ui_text_31),
                draft.name,
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
                helperText = activity.getString(R.string.shopping_item_name_helper),
                imeOptions = EditorInfo.IME_ACTION_NEXT,
                boxBgColorRes = R.color.card,
                gapDp = 12,
                clearable = true
            )

            val qtyUnitRow = activity.horizontal()
            qtyField = activity.formField(
                formCard,
                activity.getString(R.string.ui_text_78),
                draft.quantityText,
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
                helperText = activity.getString(R.string.shopping_item_qty_helper),
                imeOptions = EditorInfo.IME_ACTION_NEXT,
                boxBgColorRes = R.color.card,
                addToContainer = false
            )
            unitField = activity.formField(
                formCard,
                activity.getString(R.string.ui_text_77),
                draft.unit,
                InputType.TYPE_CLASS_TEXT,
                helperText = activity.getString(R.string.shopping_item_unit_helper),
                imeOptions = EditorInfo.IME_ACTION_NEXT,
                boxBgColorRes = R.color.card,
                addToContainer = false
            )
            qtyUnitRow.addView(qtyField.layout, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(6) })
            qtyUnitRow.addView(unitField.layout, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = activity.dp(6) })
            activity.addTo(formCard, qtyUnitRow, 12)

            priceField = activity.formField(
                formCard,
                activity.getString(R.string.ui_text_76),
                draft.priceText,
                InputType.TYPE_CLASS_NUMBER,
                helperText = activity.getString(R.string.shopping_item_price_helper),
                imeOptions = EditorInfo.IME_ACTION_DONE,
                boxBgColorRes = R.color.card,
                gapDp = 4,
                clearable = true,
                onImeDone = attemptSave
            )
        }

        // Live line summary & source attribution preview card
        activity.surfaceCard(b, R.color.surface, R.color.outline, 16, 14, 12, 12) { previewCard ->
            activity.addTo(
                previewCard,
                activity.eyebrowText(activity.getString(R.string.shopping_item_preview_eyebrow), R.color.accent_mint),
                4
            )
            previewSubtotalTv = activity.labelText("", 14, true, R.color.text)
            activity.addTo(previewCard, previewSubtotalTv, 2)
            previewSourceTv = activity.labelText("", 12, false, R.color.muted)
            previewCard.addView(previewSourceTv)
        }

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                syncDraftFromFields()
                updatePreview()
            }
            override fun afterTextChanged(s: Editable?) {}
        }
        nameField.edit.addTextChangedListener(watcher)
        qtyField.edit.addTextChangedListener(watcher)
        unitField.edit.addTextChangedListener(watcher)
        priceField.edit.addTextChangedListener(watcher)

        flushCurrentDraftInputs = { syncDraftFromFields() }
        updatePreview()

        saveBtn = activity.primaryButton(activity.getString(R.string.ui_text_75), R.color.mint) {
            attemptSave()
        }
        activity.addTo(b, saveBtn, 12)
    }

    fun handleBackFromItemEditor() {
        val draft = itemDraft
        if (draft == null) {
            showTab()
            return
        }
        flushCurrentDraftInputs?.invoke()
        val exit: () -> Unit = {
            val basketId = draft.basketId
            itemDraft = null
            flushCurrentDraftInputs = null
            if (dataProvider()?.baskets?.any { it.id == basketId } == true) {
                basketDetail(basketId)
            } else {
                switchToShoppingTab()
                renderShoppingHome()
            }
        }
        if (!draft.dirty) {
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

    fun openHistoryPicker(basket: Basket) {
        activeBasketId = basket.id
        historyQuery = ""
        renderHistoryPicker(basket)
    }

    fun handleBackFromHistoryPicker() {
        val basketId = activeBasketId
        historyQuery = ""
        flushCurrentDraftInputs = null
        if (basketId != null && dataProvider()?.baskets?.any { it.id == basketId } == true) {
            basketDetail(basketId)
        } else {
            switchToShoppingTab()
            renderShoppingHome()
        }
    }

    fun verifiedHistoryEntries(): List<ShoppingHistoryEntry> {
        val d = dataProvider() ?: return emptyList()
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
        ).map { obs ->
            ShoppingHistoryEntry(
                name = obs.name,
                quantityMilli = obs.quantityMilli,
                unit = obs.unit,
                amount = obs.amount,
                unitPrice = obs.unitPrice,
                merchant = obs.merchant,
                date = obs.date
            )
        }
    }

    private fun renderHistoryPicker(basket: Basket) {
        activeBasketId = basket.id
        setPage("basketHistory")
        val b = frameProvider(
            activity.getString(R.string.shopping_history_title),
            activity.getString(R.string.shopping_history_subtitle),
            true
        ) {
            handleBackFromHistoryPicker()
        }

        activity.statusBanner(
            b,
            R.drawable.ic_info,
            R.color.accent_mint,
            R.color.mint,
            activity.getString(R.string.shopping_history_disclaimer_title),
            activity.getString(R.string.shopping_history_disclaimer_desc),
            12
        )

        val entries = verifiedHistoryEntries()
        if (entries.isEmpty()) {
            activity.surfaceCard(b, R.color.surface, R.color.outline, 20, 20, 20, 8) { ev ->
                ev.gravity = Gravity.CENTER_HORIZONTAL
                ev.addView(
                    activity.iconTile(R.drawable.ic_price_radar, R.color.accent_mint, R.color.mint, 48, 24),
                    LinearLayout.LayoutParams(activity.dp(48), activity.dp(48)).apply { bottomMargin = activity.dp(10) }
                )
                activity.addTo(ev, activity.labelText(activity.getString(R.string.shopping_history_empty_title), 17, true).apply {
                    gravity = Gravity.CENTER
                }, 4)
                activity.addTo(ev, activity.labelText(activity.getString(R.string.shopping_history_empty_desc), 13, false, R.color.muted).apply {
                    gravity = Gravity.CENTER
                }, 14)
                ev.addView(
                    activity.primaryButton(activity.getString(R.string.shopping_history_manual_cta), R.color.mint, R.drawable.ic_add) {
                        if (!isBusy()) openItemEditor(basket, existing = null, history = null)
                    },
                    LinearLayout.LayoutParams(-1, -2)
                )
            }
            return
        }

        val searchField = activity.formField(
            b,
            activity.getString(R.string.shopping_history_search_hint),
            historyQuery,
            InputType.TYPE_CLASS_TEXT,
            imeOptions = EditorInfo.IME_ACTION_SEARCH,
            boxBgColorRes = R.color.surface,
            gapDp = 10,
            leadingIconRes = R.drawable.ic_search,
            clearable = true
        )

        val emptyResultsContainer = activity.column()
        activity.addTo(b, emptyResultsContainer, 0)

        val recycler = RecyclerView(activity).apply {
            layoutManager = LinearLayoutManager(activity)
            isNestedScrollingEnabled = false
        }
        val adapter = ShoppingSupport.ShoppingHistoryAdapter(formatMoney) { entry ->
            if (!isBusy()) openItemEditor(basket, existing = null, history = entry)
        }
        recycler.adapter = adapter
        activity.addTo(b, recycler, 10)

        fun applyFilter() {
            val q = searchField.text().lowercase(Locale.ROOT)
            historyQuery = searchField.text()
            val filtered = if (q.isBlank()) {
                entries.take(100)
            } else {
                entries.filter {
                    it.name.lowercase(Locale.ROOT).contains(q) ||
                        it.merchant.lowercase(Locale.ROOT).contains(q) ||
                        it.unit.lowercase(Locale.ROOT).contains(q)
                }.take(100)
            }
            adapter.rows = filtered
            adapter.notifyDataSetChanged()
            emptyResultsContainer.removeAllViews()
            if (filtered.isEmpty()) {
                recycler.visibility = View.GONE
                emptyResultsContainer.visibility = View.VISIBLE
                activity.surfaceCard(emptyResultsContainer, R.color.surface, R.color.outline, 20, 18, 18, 10) { ev ->
                    ev.gravity = Gravity.CENTER_HORIZONTAL
                    activity.addTo(ev, activity.labelText(activity.getString(R.string.shopping_history_no_results_title), 16, true).apply {
                        gravity = Gravity.CENTER
                    }, 4)
                    activity.addTo(ev, activity.labelText(activity.getString(R.string.shopping_history_no_results_desc), 13, false, R.color.muted).apply {
                        gravity = Gravity.CENTER
                    }, 12)
                    activity.addTo(
                        ev,
                        activity.primaryButton(activity.getString(R.string.shopping_history_manual_cta), R.color.mint, R.drawable.ic_add) {
                            if (!isBusy()) openItemEditor(basket, existing = null, history = null)
                        },
                        8
                    )
                    ev.addView(
                        activity.outlinedButton(activity.getString(R.string.shopping_history_reset_cta), R.color.outline, R.color.text) {
                            historyQuery = ""
                            searchField.edit.setText("")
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

        flushCurrentDraftInputs = { historyQuery = searchField.text() }
        searchField.edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { applyFilter() }
            override fun afterTextChanged(s: Editable?) {}
        })
        applyFilter()
    }
}
