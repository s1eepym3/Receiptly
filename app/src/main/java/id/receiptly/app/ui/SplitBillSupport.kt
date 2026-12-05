package id.receiptly.app.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import id.receiptly.app.R
import id.receiptly.app.data.Bill
import id.receiptly.app.data.Person
import id.receiptly.app.ui.ReceiptlyUi.color
import id.receiptly.app.ui.ReceiptlyUi.dp
import id.receiptly.app.ui.ReceiptlyUi.tinted
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class SplitItemDraft(
    var name: String,
    var amountText: String,
    var selected: MutableSet<Int>
)

data class SplitAdjustmentDraft(
    var label: String,
    var amountText: String,
    var isDiscount: Boolean
)

data class SplitDraft(
    val draftId: String,
    val owner: String,
    var step: String,
    val sourceReceiptId: String?,
    val sourceMerchantSnapshot: String,
    val sourceDateSnapshot: String,
    val sourceTotalSnapshot: Long?,
    val returnReceiptId: String?,
    var title: String,
    var date: String,
    var totalText: String,
    val participants: MutableList<String>,
    var mode: String,
    val itemLines: MutableList<SplitItemDraft>,
    val adjustments: MutableList<SplitAdjustmentDraft>,
    val customAmounts: MutableList<String>,
    var sourceItemsSeeded: Boolean,
    var dirty: Boolean,
    var savedBillId: String? = null
) {
    fun addParticipant(name: String) {
        participants.add(name)
        customAmounts.add("")
        dirty = true
    }

    fun removeParticipantAt(index: Int) {
        if (index !in participants.indices) return
        participants.removeAt(index)
        if (index in customAmounts.indices) {
            customAmounts.removeAt(index)
        }
        itemLines.forEach { line ->
            val updated = line.selected
                .filter { it != index }
                .map { if (it > index) it - 1 else it }
                .toMutableSet()
            line.selected = updated
        }
        dirty = true
    }

    fun syncCustomSize() {
        while (customAmounts.size < participants.size) customAmounts.add("")
        while (customAmounts.size > participants.size) customAmounts.removeAt(customAmounts.lastIndex)
    }

    fun toJson(): String = JSONObject().apply {
        put("draftId", draftId)
        put("owner", owner)
        put("step", step)
        put("sourceReceiptId", sourceReceiptId.orEmpty())
        put("sourceMerchantSnapshot", sourceMerchantSnapshot)
        put("sourceDateSnapshot", sourceDateSnapshot)
        if (sourceTotalSnapshot != null) put("sourceTotalSnapshot", sourceTotalSnapshot)
        put("returnReceiptId", returnReceiptId.orEmpty())
        put("title", title)
        put("date", date)
        put("totalText", totalText)
        put("participants", JSONArray(participants))
        put("mode", mode)
        put("sourceItemsSeeded", sourceItemsSeeded)
        put("dirty", dirty)
        put("savedBillId", savedBillId.orEmpty())
        put("itemLines", JSONArray().apply {
            itemLines.forEach { line ->
                put(JSONObject().apply {
                    put("name", line.name)
                    put("amountText", line.amountText)
                    put("selected", JSONArray(line.selected.sorted()))
                })
            }
        })
        put("adjustments", JSONArray().apply {
            adjustments.forEach { adj ->
                put(JSONObject().apply {
                    put("label", adj.label)
                    put("amountText", adj.amountText)
                    put("isDiscount", adj.isDiscount)
                })
            }
        })
        put("customAmounts", JSONArray(customAmounts))
    }.toString()

    companion object {
        fun fromJson(raw: String): SplitDraft? = runCatching {
            val obj = JSONObject(raw)
            val owner = obj.optString("owner")
            if (owner.isBlank()) return null
            val participantsArr = obj.optJSONArray("participants") ?: JSONArray()
            val participants = mutableListOf<String>()
            for (i in 0 until participantsArr.length()) {
                val n = participantsArr.optString(i).trim()
                if (n.isNotBlank()) participants.add(n)
            }
            val linesArr = obj.optJSONArray("itemLines") ?: JSONArray()
            val itemLines = mutableListOf<SplitItemDraft>()
            for (i in 0 until linesArr.length()) {
                val itObj = linesArr.getJSONObject(i)
                val selArr = itObj.optJSONArray("selected") ?: JSONArray()
                val sel = mutableSetOf<Int>()
                for (j in 0 until selArr.length()) {
                    val idx = selArr.optInt(j, -1)
                    if (idx in participants.indices) sel.add(idx)
                }
                itemLines.add(
                    SplitItemDraft(
                        name = itObj.optString("name"),
                        amountText = itObj.optString("amountText"),
                        selected = sel
                    )
                )
            }
            val adjArr = obj.optJSONArray("adjustments") ?: JSONArray()
            val adjustments = mutableListOf<SplitAdjustmentDraft>()
            for (i in 0 until adjArr.length()) {
                val aObj = adjArr.getJSONObject(i)
                adjustments.add(
                    SplitAdjustmentDraft(
                        label = aObj.optString("label"),
                        amountText = aObj.optString("amountText"),
                        isDiscount = aObj.optBoolean("isDiscount", false)
                    )
                )
            }
            val customArr = obj.optJSONArray("customAmounts") ?: JSONArray()
            val customAmounts = mutableListOf<String>()
            for (i in 0 until customArr.length()) {
                customAmounts.add(customArr.optString(i))
            }
            val draft = SplitDraft(
                draftId = obj.optString("draftId"),
                owner = owner,
                step = obj.optString("step", "setup"),
                sourceReceiptId = obj.optString("sourceReceiptId").takeIf { it.isNotBlank() },
                sourceMerchantSnapshot = obj.optString("sourceMerchantSnapshot"),
                sourceDateSnapshot = obj.optString("sourceDateSnapshot"),
                sourceTotalSnapshot = if (obj.has("sourceTotalSnapshot") && !obj.isNull("sourceTotalSnapshot")) {
                    obj.optLong("sourceTotalSnapshot")
                } else null,
                returnReceiptId = obj.optString("returnReceiptId").takeIf { it.isNotBlank() },
                title = obj.optString("title"),
                date = obj.optString("date"),
                totalText = obj.optString("totalText"),
                participants = participants,
                mode = obj.optString("mode", "Equal"),
                itemLines = itemLines,
                adjustments = adjustments,
                customAmounts = customAmounts,
                sourceItemsSeeded = obj.optBoolean("sourceItemsSeeded", false),
                dirty = obj.optBoolean("dirty", false),
                savedBillId = obj.optString("savedBillId").takeIf { it.isNotBlank() }
            )
            draft.syncCustomSize()
            draft
        }.getOrNull()
    }
}

object SplitBillSupport {

    data class SnapshotItem(
        val name: String,
        val amount: Long,
        val participantIndices: List<Int>,
        val allocations: List<Long>
    )

    data class SnapshotAdjustment(
        val label: String,
        val amountSigned: Long
    )

    data class ParsedSnapshot(
        val sourceMerchant: String,
        val sourceDate: String,
        val sourceTotal: Long?,
        val items: List<SnapshotItem>,
        val adjustments: List<SnapshotAdjustment>
    )

    fun buildSnapshotJson(
        sourceMerchant: String,
        sourceDate: String,
        sourceTotal: Long?,
        items: List<SnapshotItem> = emptyList(),
        adjustments: List<SnapshotAdjustment> = emptyList(),
        feeAllocations: List<List<Long>> = emptyList()
    ): JSONObject {
        val feeSum = adjustments.filter { it.amountSigned > 0 }.sumOf { it.amountSigned }
        val discountSum = adjustments.filter { it.amountSigned < 0 }.sumOf { -it.amountSigned }
        return JSONObject().apply {
            put("version", 1)
            put("sourceMerchant", sourceMerchant)
            put("sourceDate", sourceDate)
            if (sourceTotal != null) put("sourceTotal", sourceTotal)
            put("fee", feeSum)
            put("discount", discountSum)
            put("items", JSONArray().apply {
                items.forEach { item ->
                    put(JSONObject().apply {
                        put("name", item.name)
                        put("amount", item.amount)
                        put("participants", JSONArray(item.participantIndices))
                        put("allocations", JSONArray(item.allocations))
                    })
                }
            })
            put("adjustmentsList", JSONArray().apply {
                adjustments.forEach { adj ->
                    put(JSONObject().apply {
                        put("label", adj.label)
                        put("amountSigned", adj.amountSigned)
                    })
                }
            })
            put("adjustments", JSONArray(feeAllocations.map { JSONArray(it) }))
        }
    }

    fun parseSnapshot(context: Context, raw: String): ParsedSnapshot {
        if (raw.isBlank()) return ParsedSnapshot("", "", null, emptyList(), emptyList())
        return runCatching {
            val obj = JSONObject(raw)
            val sourceMerchant = obj.optString("sourceMerchant")
            val sourceDate = obj.optString("sourceDate")
            val sourceTotal = if (obj.has("sourceTotal") && !obj.isNull("sourceTotal")) {
                obj.optLong("sourceTotal")
            } else null

            val itemsArr = obj.optJSONArray("items") ?: JSONArray()
            val items = mutableListOf<SnapshotItem>()
            for (i in 0 until itemsArr.length()) {
                val itObj = itemsArr.getJSONObject(i)
                val allocArr = itObj.optJSONArray("allocations") ?: JSONArray()
                val allocations = mutableListOf<Long>()
                for (j in 0 until allocArr.length()) allocations.add(allocArr.optLong(j))

                val partArr = itObj.optJSONArray("participants")
                val participants = mutableListOf<Int>()
                if (partArr != null) {
                    for (j in 0 until partArr.length()) participants.add(partArr.optInt(j))
                } else {
                    allocations.forEachIndexed { idx, amt -> if (amt > 0L) participants.add(idx) }
                }
                items.add(
                    SnapshotItem(
                        name = itObj.optString("name"),
                        amount = itObj.optLong("amount"),
                        participantIndices = participants,
                        allocations = allocations
                    )
                )
            }

            val adjListArr = obj.optJSONArray("adjustmentsList")
            val adjustments = mutableListOf<SnapshotAdjustment>()
            if (adjListArr != null) {
                for (i in 0 until adjListArr.length()) {
                    val aObj = adjListArr.getJSONObject(i)
                    adjustments.add(
                        SnapshotAdjustment(
                            label = aObj.optString("label"),
                            amountSigned = aObj.optLong("amountSigned")
                        )
                    )
                }
            } else {
                val fee = obj.optLong("fee", 0L)
                val discount = obj.optLong("discount", 0L)
                if (fee > 0L) adjustments.add(SnapshotAdjustment(context.getString(R.string.split_legacy_fee), fee))
                if (discount > 0L) adjustments.add(SnapshotAdjustment(context.getString(R.string.split_adj_default_discount), -discount))
            }
            ParsedSnapshot(sourceMerchant, sourceDate, sourceTotal, items, adjustments)
        }.getOrElse { ParsedSnapshot("", "", null, emptyList(), emptyList()) }
    }

    fun modeDisplayName(context: Context, mode: String): String = when (mode.lowercase(Locale.ROOT)) {
        "item" -> context.getString(R.string.split_mode_item)
        "custom" -> context.getString(R.string.split_mode_custom)
        else -> context.getString(R.string.split_mode_equal)
    }

    fun initialsOf(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return when {
            parts.isEmpty() -> "?"
            parts.size == 1 -> parts[0].take(2).uppercase(Locale.ROOT)
            else -> (parts[0].take(1) + parts[1].take(1)).uppercase(Locale.ROOT)
        }
    }

    private val PALETTE_FILLS = intArrayOf(
        R.color.lavender,
        R.color.gold,
        R.color.mint,
        R.color.coral
    )
    private val PALETTE_ACCENTS = intArrayOf(
        R.color.accent_lavender,
        R.color.accent_gold,
        R.color.accent_mint,
        R.color.accent_coral
    )

    fun avatarBadge(
        context: Context,
        name: String,
        index: Int,
        paid: Boolean? = null,
        sizeDp: Int = 38
    ): TextView = TextView(context).apply {
        val fillRes = when (paid) {
            true -> R.color.mint
            false -> R.color.lavender
            null -> PALETTE_FILLS[index % PALETTE_FILLS.size]
        }
        val textRes = when (paid) {
            true -> R.color.accent_mint
            false -> R.color.accent_lavender
            null -> PALETTE_ACCENTS[index % PALETTE_ACCENTS.size]
        }
        text = initialsOf(name)
        textSize = 12f
        setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        setTextColor(context.color(textRes))
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(context.tinted(fillRes, 44))
            setStroke(context.dp(1), context.tinted(fillRes, 110))
        }
        val px = context.dp(sizeDp)
        layoutParams = ViewGroup.LayoutParams(px, px)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun initialsChipDrawable(context: Context, name: String, index: Int): Drawable {
        val fillColor = context.color(PALETTE_FILLS[index % PALETTE_FILLS.size])
        val textColor = ContextCompat.getColor(context, R.color.ink)
        val sizePx = context.dp(22)
        val label = initialsOf(name)
        return object : Drawable() {
            private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ColorUtils.setAlphaComponent(fillColor, 220)
            }
            private val txtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = textColor
                textSize = context.dp(10).toFloat()
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }

            override fun getIntrinsicWidth(): Int = sizePx
            override fun getIntrinsicHeight(): Int = sizePx

            override fun draw(canvas: Canvas) {
                val cx = bounds.exactCenterX()
                val cy = bounds.exactCenterY()
                val radius = minOf(bounds.width(), bounds.height()) / 2f
                canvas.drawCircle(cx, cy, radius, bgPaint)
                val fm = txtPaint.fontMetrics
                val textY = cy - (fm.ascent + fm.descent) / 2f
                canvas.drawText(label, cx, textY, txtPaint)
            }

            override fun setAlpha(alpha: Int) {
                bgPaint.alpha = alpha
                txtPaint.alpha = alpha
            }

            override fun setColorFilter(colorFilter: ColorFilter?) {
                bgPaint.colorFilter = colorFilter
                txtPaint.colorFilter = colorFilter
            }

            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        }
    }

    fun formatShareText(
        context: Context,
        bill: Bill,
        people: List<Person>,
        formatMoney: (Long) -> String
    ): String {
        val modeName = modeDisplayName(context, bill.mode)
        val paidBadge = context.getString(R.string.split_detail_paid_badge)
        val unpaidBadge = context.getString(R.string.split_detail_unpaid_badge)
        val header = context.getString(R.string.split_share_header, bill.title)
        val meta = context.getString(R.string.split_share_meta, bill.date, modeName)
        val totalLine = context.getString(R.string.split_share_total, formatMoney(bill.total), people.size)
        val rows = people.joinToString("\n") { p ->
            context.getString(
                R.string.split_share_row,
                p.name,
                formatMoney(p.amount),
                if (p.paid) paidBadge else unpaidBadge
            )
        }
        val footer = context.getString(R.string.split_share_footer)
        return context.getString(R.string.split_share_message, header, meta, totalLine, rows, footer)
    }

    class BillAdapter(
        private val formatMoney: (Long) -> String,
        private val onClick: (Bill) -> Unit
    ) : RecyclerView.Adapter<BillAdapter.Holder>() {

        var rows: List<Pair<Bill, List<Person>>> = emptyList()

        class Holder(v: View) : RecyclerView.ViewHolder(v) {
            val title: TextView = v.findViewById(R.id.bill_row_title)
            val subtitle: TextView = v.findViewById(R.id.bill_row_subtitle)
            val amount: TextView = v.findViewById(R.id.bill_row_amount)
            val status: TextView = v.findViewById(R.id.bill_row_status)
            val progress: ProgressBar = v.findViewById(R.id.bill_row_progress)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.row_bill, parent, false)
            return Holder(view)
        }

        override fun getItemCount(): Int = rows.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val ctx = holder.itemView.context
            val (bill, people) = rows[position]
            val totalCount = people.size
            val paidCount = people.count { it.paid }

            holder.title.text = bill.title
            holder.subtitle.text = ctx.getString(
                R.string.split_row_subtitle,
                bill.date,
                totalCount,
                paidCount,
                modeDisplayName(ctx, bill.mode)
            )
            holder.amount.text = formatMoney(bill.total)

            val (statusLabel, fgRes, bgRes) = when {
                totalCount > 0 && paidCount == totalCount -> Triple(
                    ctx.getString(R.string.split_status_paid),
                    R.color.accent_mint,
                    R.color.mint
                )
                paidCount > 0 -> Triple(
                    ctx.getString(R.string.split_status_partial),
                    R.color.accent_gold,
                    R.color.gold
                )
                else -> Triple(
                    ctx.getString(R.string.split_status_unpaid),
                    R.color.accent_coral,
                    R.color.coral
                )
            }

            holder.status.text = statusLabel
            holder.status.setTextColor(ctx.color(fgRes))
            holder.status.background = GradientDrawable().apply {
                setColor(ctx.tinted(bgRes, 34))
                cornerRadius = ctx.dp(8).toFloat()
            }

            holder.progress.max = maxOf(1, totalCount)
            holder.progress.progress = paidCount
            holder.progress.progressTintList = ColorStateList.valueOf(
                ctx.color(
                    when {
                        totalCount > 0 && paidCount == totalCount -> R.color.mint
                        paidCount > 0 -> R.color.gold
                        else -> R.color.lavender
                    }
                )
            )
            holder.progress.progressBackgroundTintList = ColorStateList.valueOf(
                ctx.tinted(R.color.outline, 90)
            )

            holder.itemView.setOnClickListener { onClick(bill) }
        }
    }
}
