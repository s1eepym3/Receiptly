package id.receiptly.app.domain

import kotlin.math.abs

/** Reassembles fragments that ML Kit returned in separate text blocks. */
internal object ReceiptOcrRows {
    data class Fragment(
        val text: String,
        val left: Double,
        val right: Double,
        val centerY: Double,
        val height: Double,
        val slope: Double
    ) {
        val centerX: Double get() = (left + right) / 2
    }

    fun parse(raw: String, fragments: List<Fragment>): ReceiptLogic.Parsed {
        val original = ReceiptLogic.parse(raw)
        if (fragments.size > 500 || fragments.size < 2) return original
        val reconstructed = reconstruct(fragments) ?: return original
        val aligned = ReceiptLogic.parse(reconstructed)

        fun ReceiptLogic.Parsed.completeRows(): Int = items.count {
            it.quantityMilli != null && it.unit != null && it.unitPrice != null && it.amount != null
        }

        // Keep the regular reading order unless geometry recovers additional complete items.
        return if (aligned.completeRows() > original.completeRows() && aligned.items.size >= original.items.size) {
            aligned.copy(
                merchant = original.merchant.ifBlank { aligned.merchant },
                merchantUncertain = if (original.merchant.isBlank()) aligned.merchantUncertain else original.merchantUncertain,
                date = original.date ?: aligned.date,
                ambiguousDates = if (original.date == null && aligned.date == null) {
                    (original.ambiguousDates + aligned.ambiguousDates).distinct()
                } else emptyList()
            )
        } else original
    }

    private fun reconstruct(fragments: List<Fragment>): String? {
        val rows = mutableListOf<MutableList<Fragment>>()
        for (fragment in fragments.sortedBy { it.left }) {
            val possibleRows = rows.mapNotNull { row ->
                val previous = row.last()
                if (previous.right > fragment.left) return@mapNotNull null

                // Average the local slopes across the gap so a curved receipt can have
                // different baselines on the left and right of a single printed row.
                val expectedY = previous.centerY +
                    (fragment.centerX - previous.centerX) * (previous.slope + fragment.slope) / 2
                val distance = abs(fragment.centerY - expectedY)
                val tolerance = 0.65 * minOf(previous.height, fragment.height)
                if (distance > tolerance) null else row to distance
            }.sortedBy { it.second }

            val closest = possibleRows.firstOrNull()
            val runnerUp = possibleRows.getOrNull(1)
            if (closest != null && runnerUp != null && runnerUp.second - closest.second < fragment.height / 4) {
                return null
            }
            if (closest == null) rows.add(mutableListOf(fragment)) else closest.first.add(fragment)
        }

        if (rows.size == fragments.size) return null
        return rows.sortedBy { it.first().centerY }
            .joinToString("\n") { row -> row.joinToString(" ") { it.text } }
    }
}
