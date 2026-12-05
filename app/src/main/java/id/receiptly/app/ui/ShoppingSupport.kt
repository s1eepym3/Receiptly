package id.receiptly.app.ui

import android.content.res.ColorStateList
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import id.receiptly.app.R
import id.receiptly.app.data.Basket
import id.receiptly.app.data.BasketItem
import id.receiptly.app.domain.ReconciliationLogic
import id.receiptly.app.domain.ShoppingLogic
import id.receiptly.app.ui.ReceiptlyUi.color
import id.receiptly.app.ui.ReceiptlyUi.dp
import id.receiptly.app.ui.ReceiptlyUi.tinted
import org.json.JSONObject

data class ShoppingHistoryEntry(
    val name: String,
    val quantityMilli: Long,
    val unit: String,
    val amount: Long,
    val unitPrice: Long,
    val merchant: String,
    val date: String
)

data class ShoppingListDraft(
    val owner: String,
    val basketId: String?,
    var name: String,
    var dirty: Boolean,
    val returnToDetail: Boolean
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("owner", owner)
        put("basketId", basketId.orEmpty())
        put("name", name)
        put("dirty", dirty)
        put("returnToDetail", returnToDetail)
    }

    companion object {
        fun fromJson(obj: JSONObject?): ShoppingListDraft? {
            if (obj == null) return null
            val owner = obj.optString("owner")
            if (owner.isBlank()) return null
            return ShoppingListDraft(
                owner = owner,
                basketId = obj.optString("basketId").takeIf { it.isNotBlank() },
                name = obj.optString("name"),
                dirty = obj.optBoolean("dirty", false),
                returnToDetail = obj.optBoolean("returnToDetail", false)
            )
        }
    }
}

data class ShoppingItemDraft(
    val owner: String,
    val basketId: String,
    val itemId: String?,
    var name: String,
    var quantityText: String,
    var unit: String,
    var priceText: String,
    val historyMerchant: String?,
    val historyDate: String?,
    val historyName: String?,
    val historyUnit: String?,
    val historyUnitPrice: Long?,
    val existingSource: String?,
    val existingName: String?,
    val existingUnit: String?,
    val existingPrice: Long?,
    var dirty: Boolean
) {
    fun historySourceLabel(): String? {
        if (historyMerchant == null && historyDate == null) return null
        return ShoppingLogic.formatHistoricalSource(historyMerchant.orEmpty(), historyDate.orEmpty())
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("owner", owner)
        put("basketId", basketId)
        put("itemId", itemId.orEmpty())
        put("name", name)
        put("quantityText", quantityText)
        put("unit", unit)
        put("priceText", priceText)
        put("historyMerchant", historyMerchant.orEmpty())
        put("historyDate", historyDate.orEmpty())
        put("historyName", historyName.orEmpty())
        put("historyUnit", historyUnit.orEmpty())
        if (historyUnitPrice != null) put("historyUnitPrice", historyUnitPrice)
        put("existingSource", existingSource.orEmpty())
        put("existingName", existingName.orEmpty())
        put("existingUnit", existingUnit.orEmpty())
        if (existingPrice != null) put("existingPrice", existingPrice)
        put("dirty", dirty)
    }

    companion object {
        fun fromJson(obj: JSONObject?): ShoppingItemDraft? {
            if (obj == null) return null
            val owner = obj.optString("owner")
            val basketId = obj.optString("basketId")
            if (owner.isBlank() || basketId.isBlank()) return null
            val hasHistory = obj.has("historyUnitPrice") && !obj.isNull("historyUnitPrice")
            val hasExistingPrice = obj.has("existingPrice") && !obj.isNull("existingPrice")
            return ShoppingItemDraft(
                owner = owner,
                basketId = basketId,
                itemId = obj.optString("itemId").takeIf { it.isNotBlank() },
                name = obj.optString("name"),
                quantityText = obj.optString("quantityText"),
                unit = obj.optString("unit"),
                priceText = obj.optString("priceText"),
                historyMerchant = obj.optString("historyMerchant").takeIf { it.isNotBlank() },
                historyDate = obj.optString("historyDate").takeIf { it.isNotBlank() },
                historyName = obj.optString("historyName").takeIf { it.isNotBlank() },
                historyUnit = obj.optString("historyUnit").takeIf { it.isNotBlank() },
                historyUnitPrice = if (hasHistory) obj.optLong("historyUnitPrice") else null,
                existingSource = obj.optString("existingSource").takeIf { it.isNotBlank() },
                existingName = obj.optString("existingName").takeIf { it.isNotBlank() },
                existingUnit = obj.optString("existingUnit").takeIf { it.isNotBlank() },
                existingPrice = if (hasExistingPrice) obj.optLong("existingPrice") else null,
                dirty = obj.optBoolean("dirty", false)
            )
        }
    }
}

data class ShoppingStateSnapshot(
    val owner: String,
    val step: String,
    val filter: String,
    val activeBasketId: String?,
    val detailScrollY: Int,
    val historyQuery: String,
    val listDraft: ShoppingListDraft?,
    val itemDraft: ShoppingItemDraft?
) {
    fun toJson(): String = JSONObject().apply {
        put("owner", owner)
        put("step", step)
        put("filter", filter)
        put("activeBasketId", activeBasketId.orEmpty())
        put("detailScrollY", detailScrollY)
        put("historyQuery", historyQuery)
        listDraft?.let { put("listDraft", it.toJson()) }
        itemDraft?.let { put("itemDraft", it.toJson()) }
    }.toString()

    companion object {
        fun fromJson(raw: String): ShoppingStateSnapshot? = runCatching {
            val obj = JSONObject(raw)
            val owner = obj.optString("owner")
            if (owner.isBlank()) return null
            ShoppingStateSnapshot(
                owner = owner,
                step = obj.optString("step", "shopping"),
                filter = obj.optString("filter", ShoppingCoordinator.FILTER_ACTIVE),
                activeBasketId = obj.optString("activeBasketId").takeIf { it.isNotBlank() },
                detailScrollY = obj.optInt("detailScrollY", 0).coerceAtLeast(0),
                historyQuery = obj.optString("historyQuery"),
                listDraft = ShoppingListDraft.fromJson(obj.optJSONObject("listDraft")),
                itemDraft = ShoppingItemDraft.fromJson(obj.optJSONObject("itemDraft"))
            )
        }.getOrNull()
    }
}

object ShoppingSupport {

    data class ShoppingListRow(
        val basket: Basket,
        val summary: ShoppingLogic.ShoppingSummary
    )

    class ShoppingListAdapter(
        private val formatMoney: (Long) -> String,
        private val onClick: (Basket) -> Unit
    ) : RecyclerView.Adapter<ShoppingListAdapter.Holder>() {

        var rows: List<ShoppingListRow> = emptyList()

        class Holder(v: View) : RecyclerView.ViewHolder(v) {
            val title: TextView = v.findViewById(R.id.shopping_row_title)
            val status: TextView = v.findViewById(R.id.shopping_row_status)
            val subtitle: TextView = v.findViewById(R.id.shopping_row_subtitle)
            val estimate: TextView = v.findViewById(R.id.shopping_row_estimate)
            val progress: ProgressBar = v.findViewById(R.id.shopping_row_progress)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.row_shopping_list, parent, false)
            return Holder(view)
        }

        override fun getItemCount(): Int = rows.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val ctx = holder.itemView.context
            val row = rows[position]
            val basket = row.basket
            val summary = row.summary

            holder.title.text = basket.name

            val statusLabel = ctx.getString(
                if (basket.archived) R.string.shopping_status_archived else R.string.shopping_status_active
            )
            val statusFg = if (basket.archived) R.color.muted else R.color.accent_mint
            val statusBg = if (basket.archived) R.color.outline else R.color.mint
            holder.status.text = statusLabel
            holder.status.setTextColor(ctx.color(statusFg))
            holder.status.background = GradientDrawable().apply {
                setColor(ctx.tinted(statusBg, if (basket.archived) 44 else 34))
                cornerRadius = ctx.dp(8).toFloat()
            }

            holder.subtitle.text = if (summary.totalItems == 0) {
                ctx.getString(R.string.shopping_row_empty_items)
            } else {
                ctx.getString(R.string.shopping_row_progress, summary.checkedCount, summary.totalItems)
            }

            when {
                summary.totalItems == 0 -> {
                    holder.estimate.text = ""
                    holder.estimate.visibility = View.GONE
                }
                summary.overflowed -> {
                    holder.estimate.visibility = View.VISIBLE
                    holder.estimate.text = ctx.getString(R.string.shopping_detail_estimate_overflow_headline)
                    holder.estimate.setTextColor(ctx.color(R.color.accent_coral))
                }
                !summary.hasKnownEstimates -> {
                    holder.estimate.visibility = View.VISIBLE
                    holder.estimate.text = ctx.getString(R.string.shopping_row_estimate_unknown)
                    holder.estimate.setTextColor(ctx.color(R.color.muted))
                }
                summary.isPartialEstimate -> {
                    holder.estimate.visibility = View.VISIBLE
                    holder.estimate.text = ctx.getString(
                        R.string.shopping_row_estimate_partial,
                        formatMoney(summary.knownSubtotal!!)
                    )
                    holder.estimate.setTextColor(ctx.color(R.color.accent_mint))
                }
                else -> {
                    holder.estimate.visibility = View.VISIBLE
                    holder.estimate.text = formatMoney(summary.knownSubtotal!!)
                    holder.estimate.setTextColor(ctx.color(R.color.accent_mint))
                }
            }

            holder.progress.max = maxOf(1, summary.totalItems)
            holder.progress.progress = summary.checkedCount
            holder.progress.progressTintList = ColorStateList.valueOf(
                ctx.color(
                    when {
                        basket.archived -> R.color.muted
                        summary.totalItems > 0 && summary.checkedCount == summary.totalItems -> R.color.mint
                        else -> R.color.accent_mint
                    }
                )
            )
            holder.progress.progressBackgroundTintList = ColorStateList.valueOf(
                ctx.tinted(R.color.outline, 90)
            )

            holder.itemView.setOnClickListener { onClick(basket) }
        }
    }

    class ShoppingItemAdapter(
        private val formatMoney: (Long) -> String,
        private val onToggleChecked: (BasketItem, Boolean, Int) -> Unit,
        private val onEdit: (BasketItem) -> Unit,
        private val onDelete: (BasketItem) -> Unit
    ) : RecyclerView.Adapter<ShoppingItemAdapter.Holder>() {

        var rows: MutableList<BasketItem> = mutableListOf()
        var progressByItemId: Map<String, ReconciliationLogic.PlannedItemProgress> = emptyMap()
        var showFulfillmentStatus: Boolean = false

        class Holder(v: View) : RecyclerView.ViewHolder(v) {
            val check: CheckBox = v.findViewById(R.id.shopping_item_check)
            val name: TextView = v.findViewById(R.id.shopping_item_name)
            val meta: TextView = v.findViewById(R.id.shopping_item_meta)
            val source: TextView = v.findViewById(R.id.shopping_item_source)
            val fulfillment: TextView = v.findViewById(R.id.shopping_item_fulfillment)
            val lineTotal: TextView = v.findViewById(R.id.shopping_item_line_total)
            val more: ImageButton = v.findViewById(R.id.shopping_item_more)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.row_shopping_item, parent, false)
            return Holder(view)
        }

        override fun getItemCount(): Int = rows.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val ctx = holder.itemView.context
            val item = rows[position]

            holder.check.setOnCheckedChangeListener(null)
            holder.check.isChecked = item.checked
            holder.check.contentDescription = ctx.getString(R.string.shopping_item_check_desc, item.name)
            holder.check.setOnCheckedChangeListener { _, isChecked ->
                val adapterPos = holder.bindingAdapterPosition
                if (adapterPos != RecyclerView.NO_POSITION) {
                    onToggleChecked(rows[adapterPos], isChecked, adapterPos)
                }
            }

            holder.name.text = item.name
            holder.name.paintFlags = if (item.checked) {
                holder.name.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            } else {
                holder.name.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            }
            holder.name.alpha = if (item.checked) 0.62f else 1.0f

            val qtyText = ShoppingLogic.formatQuantity(item.quantityMilli)
            val unitPriceText = item.estimate?.let { est ->
                ctx.getString(R.string.shopping_item_unit_price_fmt, formatMoney(est), item.unit)
            } ?: ctx.getString(R.string.shopping_item_unknown_price_short)
            holder.meta.text = ctx.getString(R.string.shopping_item_meta_fmt, qtyText, item.unit, unitPriceText)

            if (item.source.isNotBlank()) {
                holder.source.visibility = View.VISIBLE
                holder.source.text = item.source
                holder.source.setTextColor(
                    ctx.color(if (item.source.startsWith("Historis")) R.color.accent_mint else R.color.muted)
                )
            } else {
                holder.source.visibility = View.GONE
            }

            val prog = progressByItemId[item.id]
            if (showFulfillmentStatus && prog != null) {
                holder.fulfillment.visibility = View.VISIBLE
                when (prog.state) {
                    ReconciliationLogic.FulfillmentState.FULFILLED -> {
                        holder.fulfillment.text = ctx.getString(
                            R.string.shopping_fulfillment_badge_fulfilled,
                            ShoppingLogic.formatQuantity(prog.activeMatchedQtyMilli),
                            ShoppingLogic.formatQuantity(item.quantityMilli),
                            item.unit
                        )
                        holder.fulfillment.setTextColor(ctx.color(R.color.accent_mint))
                    }
                    ReconciliationLogic.FulfillmentState.PARTIAL -> {
                        holder.fulfillment.text = ctx.getString(
                            R.string.shopping_fulfillment_badge_partial,
                            ShoppingLogic.formatQuantity(prog.activeMatchedQtyMilli),
                            ShoppingLogic.formatQuantity(item.quantityMilli),
                            item.unit,
                            ShoppingLogic.formatQuantity(prog.remainingQtyMilli)
                        )
                        holder.fulfillment.setTextColor(ctx.color(R.color.accent_mint))
                    }
                    ReconciliationLogic.FulfillmentState.NEEDS_REVIEW -> {
                        holder.fulfillment.text = ctx.getString(
                            R.string.shopping_fulfillment_badge_review,
                            ShoppingLogic.formatQuantity(prog.staleReservedQtyMilli),
                            item.unit
                        )
                        holder.fulfillment.setTextColor(ctx.color(R.color.accent_coral))
                    }
                    ReconciliationLogic.FulfillmentState.UNFULFILLED -> {
                        holder.fulfillment.text = ctx.getString(R.string.shopping_fulfillment_badge_unfulfilled)
                        holder.fulfillment.setTextColor(ctx.color(R.color.muted))
                    }
                }
            } else {
                holder.fulfillment.visibility = View.GONE
            }

            val est = item.estimate
            if (est == null) {
                holder.lineTotal.setText(R.string.shopping_price_placeholder)
                holder.lineTotal.setTextColor(ctx.color(R.color.muted))
            } else {
                val derived = ShoppingLogic.calculateLineEstimate(item.quantityMilli, est)
                if (derived == null) {
                    holder.lineTotal.text = ctx.getString(R.string.shopping_detail_estimate_overflow_headline)
                    holder.lineTotal.setTextColor(ctx.color(R.color.accent_coral))
                } else {
                    holder.lineTotal.text = formatMoney(derived)
                    holder.lineTotal.setTextColor(ctx.color(R.color.text))
                    holder.lineTotal.alpha = if (item.checked) 0.72f else 1.0f
                }
            }

            holder.more.contentDescription = ctx.getString(R.string.shopping_item_more_desc, item.name)
            holder.more.setOnClickListener { anchor ->
                val popup = PopupMenu(ctx, anchor)
                popup.menu.add(0, 1, 0, ctx.getString(R.string.shopping_item_menu_edit))
                popup.menu.add(0, 2, 1, ctx.getString(R.string.shopping_item_menu_delete))
                popup.setOnMenuItemClickListener { menuItem ->
                    when (menuItem.itemId) {
                        1 -> {
                            onEdit(item)
                            true
                        }
                        2 -> {
                            onDelete(item)
                            true
                        }
                        else -> false
                    }
                }
                popup.show()
            }
        }
    }

    class ShoppingHistoryAdapter(
        private val formatMoney: (Long) -> String,
        private val onSelect: (ShoppingHistoryEntry) -> Unit
    ) : RecyclerView.Adapter<ShoppingHistoryAdapter.Holder>() {

        var rows: List<ShoppingHistoryEntry> = emptyList()

        class Holder(v: View) : RecyclerView.ViewHolder(v) {
            val name: TextView = v.findViewById(R.id.history_row_name)
            val meta: TextView = v.findViewById(R.id.history_row_meta)
            val price: TextView = v.findViewById(R.id.history_row_price)
            val unit: TextView = v.findViewById(R.id.history_row_unit)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.row_shopping_history, parent, false)
            return Holder(view)
        }

        override fun getItemCount(): Int = rows.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val ctx = holder.itemView.context
            val entry = rows[position]
            holder.name.text = entry.name
            holder.meta.text = ctx.getString(R.string.shopping_history_meta_fmt, entry.merchant, entry.date)
            holder.price.text = formatMoney(entry.unitPrice)
            holder.unit.text = ctx.getString(R.string.shopping_history_unit_fmt, entry.unit)
            holder.itemView.setOnClickListener { onSelect(entry) }
        }
    }
}
