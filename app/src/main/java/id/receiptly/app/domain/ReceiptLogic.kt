package id.receiptly.app.domain

import java.math.BigInteger
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.ResolverStyle
import java.time.temporal.ChronoField
import java.util.Locale

object ReceiptLogic {
    const val MAX_MONEY = 1_000_000_000_000L

    private val MONTH_MAP = mapOf(
        "jan" to 1, "januari" to 1, "january" to 1,
        "feb" to 2, "februari" to 2, "february" to 2,
        "mar" to 3, "maret" to 3, "march" to 3,
        "apr" to 4, "april" to 4,
        "mei" to 5, "may" to 5,
        "jun" to 6, "juni" to 6, "june" to 6,
        "jul" to 7, "juli" to 7, "july" to 7,
        "agu" to 8, "ags" to 8, "agustus" to 8, "aug" to 8, "august" to 8,
        "sep" to 9, "sept" to 9, "september" to 9,
        "okt" to 10, "oktober" to 10, "oct" to 10, "october" to 10,
        "nov" to 11, "november" to 11,
        "des" to 12, "desember" to 12, "dec" to 12, "december" to 12
    )

    private val UNIT_WORDS = "pcs|pc|bh|buah|bks|bungkus|btl|botol|ktk|kotak|box|pak|pack|sak|kg|gr|g|ons|ltr|liter|l|ml|porsi|cup|gls|gelas|piring|mangkok|lsn|lusin|dus|krt|karton|sachet|sct|strip|tablet|tab|roll|lembar|lbr|set|unit|rente|renteng"

    fun money(text: String): Long? {
        val clean = text.trim()
            .replace(Regex("(?i)^(?:rp\\.?|idr)\\s*"), "")
            .replace(Regex("\\s*(?:,-|/-)\\s*$"), "")
            .trim()
        val isPlain = clean.matches(Regex("[0-9]+"))
        val isDotGrouped = clean.matches(Regex("[0-9]{1,3}(\\.[0-9]{3})+(,00)?"))
        val isCommaGrouped = clean.matches(Regex("[0-9]{1,3}(,[0-9]{3})+(\\.00)?"))
        val isPlainDecimals = clean.matches(Regex("[0-9]+(?:,00|\\.00)"))
        if (!isPlain && !isDotGrouped && !isCommaGrouped && !isPlainDecimals) return null
        val normalized = when {
            isDotGrouped -> clean.removeSuffix(",00").replace(".", "")
            isCommaGrouped -> clean.removeSuffix(".00").replace(",", "")
            isPlainDecimals -> clean.dropLast(3)
            else -> clean
        }
        return normalized.toLongOrNull()?.takeIf { it in 0..MAX_MONEY }
    }

    fun quantity(text: String): Long? = runCatching {
        val trimmed = text.trim()
        require(trimmed.matches(Regex("[0-9]+([.,][0-9]{1,3})?")))
        trimmed.replace(',', '.').toBigDecimal().movePointRight(3).longValueExact()
            .also { require(it in 1..1_000_000_000L) }
    }.getOrNull()

    fun estimate(quantityMilli: Long, price: Long): Long =
        BigInteger.valueOf(quantityMilli)
            .multiply(BigInteger.valueOf(price))
            .add(BigInteger.valueOf(500))
            .divide(BigInteger.valueOf(1000))
            .longValueExact()

    fun date(text: String): String? {
        val trimmed = text.trim()
        val timeSuffix = Regex(
            "(?:\\s+|T)(?:jam\\s+|pukul\\s+)?(?:[01]?\\d|2[0-3])[:.][0-5]\\d(?:[:.][0-5]\\d)?(?:\\s*(?:WIB|WITA|WIT|AM|PM))?$",
            RegexOption.IGNORE_CASE
        )
        val clean = trimmed.replace(timeSuffix, "").trim()
        if (clean.isEmpty()) return null

        val fourDigitFormats = listOf("uuuu-MM-dd", "d/M/uuuu", "d-M-uuuu", "d.M.uuuu")
        fourDigitFormats.firstNotNullOfOrNull { pattern ->
            runCatching {
                LocalDate.parse(
                    clean,
                    DateTimeFormatter.ofPattern(pattern).withResolverStyle(ResolverStyle.STRICT)
                ).toString()
            }.getOrNull()
        }?.let { return it }

        val twoDigitSeparators = listOf('/', '-', '.')
        twoDigitSeparators.firstNotNullOfOrNull { sep ->
            runCatching {
                val formatter = DateTimeFormatterBuilder()
                    .appendPattern("d${sep}M${sep}")
                    .appendValueReduced(ChronoField.YEAR, 2, 2, 2000)
                    .toFormatter()
                    .withResolverStyle(ResolverStyle.STRICT)
                LocalDate.parse(clean, formatter).toString()
            }.getOrNull()
        }?.let { return it }

        val namedMatch = Regex("^(\\d{1,2})[\\s.-]+([A-Za-z]{3,10})[\\s.,-]+(\\d{2,4})$").matchEntire(clean)
        if (namedMatch != null) {
            val day = namedMatch.groupValues[1].toIntOrNull() ?: return null
            val month = MONTH_MAP[namedMatch.groupValues[2].lowercase(Locale.ROOT)] ?: return null
            val rawYear = namedMatch.groupValues[3]
            val year = rawYear.toIntOrNull()?.let { if (rawYear.length == 2) 2000 + it else it } ?: return null
            return runCatching { LocalDate.of(year, month, day).toString() }.getOrNull()
        }
        return null
    }

    data class Candidate(
        val name: String,
        val amount: Long?,
        val quantityMilli: Long? = null,
        val unit: String? = null,
        val unitPrice: Long? = null,
        val rawLine: String = "",
        val derivedAmount: Long? = null
    )

    data class Parsed(
        val merchant: String,
        val date: String?,
        val total: Long?,
        val items: List<Candidate>,
        val subtotal: Long? = null,
        val taxOrFee: Long? = null,
        val discount: Long? = null,
        val paid: Long? = null,
        val change: Long? = null,
        val ambiguousTotals: List<Long> = emptyList(),
        val ambiguousDates: List<String> = emptyList(),
        val merchantUncertain: Boolean = false,
        val derivedTotal: Long? = null
    )

    private fun stripBorders(line: String): String =
        line.trim().replace(Regex("^[=*_~\\-+|#\\s]+|[=*_~\\-+|#\\s]+$"), "").trim()

    private fun extractAllDatesFromLine(line: String): List<String> {
        val found = mutableListOf<String>()
        val numericCandidates = Regex("\\b(?:\\d{4}-\\d{2}-\\d{2}|\\d{1,2}[/.-]\\d{1,2}[/.-](?:\\d{4}|\\d{2}))\\b")
        numericCandidates.findAll(line).forEach { match ->
            date(match.value)?.let { if (it !in found) found.add(it) }
        }
        val namedCandidates = Regex("\\b\\d{1,2}[\\s.-]+[A-Za-z]{3,10}[\\s.,-]+(?:\\d{4}|\\d{2})\\b")
        namedCandidates.findAll(line).forEach { match ->
            date(match.value)?.let { if (it !in found) found.add(it) }
        }
        return found
    }

    private fun extractDateFromLine(line: String): String? =
        extractAllDatesFromLine(line).firstOrNull()

    private fun extractTrailingMoney(
        line: String,
        requireMinHundredWithoutCurrency: Boolean = false,
        allowExplicitZero: Boolean = false
    ): Pair<Int, Long>? {
        val regex = Regex(
            "(?:^|[\\s:=])((?:Rp\\.?|IDR)\\s*)?([0-9]{1,3}(?:\\.[0-9]{3})+(?:,00)?|[0-9]{1,3}(?:,[0-9]{3})+(?:\\.00)?|[0-9]+(?:[.,]00)?)(?:\\s*(?:,-|/-))?\\s*$",
            RegexOption.IGNORE_CASE
        )
        val match = regex.find(line) ?: return null
        val hasCurrency = match.groupValues[1].isNotBlank()
        val rawNum = match.groupValues[2]
        // Guard against phone numbers (leading 0 with multiple digits) and ungrouped barcodes/reference IDs
        if (!hasCurrency) {
            val plainDigitsOnly = rawNum.all(Char::isDigit)
            if (plainDigitsOnly) {
                if (rawNum.length > 1 && rawNum.startsWith('0')) return null
                if (rawNum.length >= 10) return null
            }
        }
        val value = money(rawNum) ?: return null
        if (requireMinHundredWithoutCurrency && !hasCurrency && value < 100L) {
            if (!(allowExplicitZero && value == 0L)) return null
        }
        return match.range.first to value
    }

    private fun extractSignedOrDiscountMagnitude(line: String): Long? {
        val cleaned = line
            .replace(Regex("[(]([^)]+)[)]"), "$1")
            .replace(Regex("(?i)(?:^|\\s)-\\s*(?:(?:Rp\\.?|IDR)\\s*)?"), " ")
        return extractTrailingMoney(cleaned)?.second
    }

    private fun isPureMoneyLine(line: String): Long? {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return null
        val hasCurrency = Regex("(?i)^(?:Rp\\.?|IDR)\\s*").containsMatchIn(trimmed)
        if (!hasCurrency && trimmed.all(Char::isDigit)) {
            if (trimmed.length > 1 && trimmed.startsWith('0')) return null
            if (trimmed.length >= 10) return null
        }
        return money(trimmed)
    }

    private fun safeDerivedAmount(quantityMilli: Long?, unitPrice: Long?): Long? {
        if (quantityMilli == null || unitPrice == null || quantityMilli <= 0L || unitPrice < 0L) return null
        return runCatching {
            estimate(quantityMilli, unitPrice).takeIf { it in 0..MAX_MONEY }
        }.getOrNull()
    }

    private fun amountsPlausiblyConsistent(quantityMilli: Long, unitPrice: Long, lineTotal: Long): Boolean {
        val derived = safeDerivedAmount(quantityMilli, unitPrice) ?: return false
        val tolerance = maxOf(50L, lineTotal / 100L)
        return kotlin.math.abs(derived - lineTotal) <= tolerance
    }

    private const val MONEY_TOKEN =
        "(?:(?:Rp\\.?|IDR)\\s*)?(?:[0-9]{1,3}(?:\\.[0-9]{3})+(?:,00)?|[0-9]{1,3}(?:,[0-9]{3})+(?:\\.00)?|[0-9]+(?:[.,]00)?)(?:\\s*(?:,-|/-))?"

    private val priceFirstExpression = Regex(
        "^(?:(.+?)\\s+)?($MONEY_TOKEN)\\s*[x×*]\\s*([0-9]+(?:[.,][0-9]{1,3})?)" +
            "(?:\\s*($UNIT_WORDS)\\b)?(?:\\s*=\\s*($MONEY_TOKEN)|\\s+($MONEY_TOKEN))?$",
        RegexOption.IGNORE_CASE
    )
    private val expressionBreak = Regex("(?i)[x×*=]\\s*$")
    private val expressionContinuation = Regex("(?i)^\\s*(?:[x×*](?=\\s*\\d)|=)")

    private fun priceFirstCandidate(expression: String): Candidate? {
        val match = priceFirstExpression.matchEntire(expression) ?: return null
        val (name, priceText, quantityText, unit, explicitTotal, spacedTotal) = match.destructured
        val price = money(priceText) ?: return null
        val count = quantity(quantityText) ?: return null
        val printed = explicitTotal.ifEmpty { spacedTotal }.takeIf(String::isNotEmpty)?.let {
            money(it) ?: return null
        }
        if (unit.isEmpty()) {
            // Without a unit after the quantity, a valid quantity-first reading takes precedence.
            if (quantity(priceText) != null || printed == null ||
                safeDerivedAmount(count, price) != printed
            ) return null
        } else if (spacedTotal.isNotEmpty() && safeDerivedAmount(count, price) != printed) {
            return null
        }
        val cleanName = name.trimEnd(':', '-', ' ')
        if (name.isNotEmpty() && cleanName.count(Char::isLetter) < 2) return null
        return Candidate(
            name = cleanName.take(150),
            amount = printed,
            quantityMilli = count,
            unit = unit.lowercase(Locale.ROOT).ifEmpty { null },
            unitPrice = price,
            derivedAmount = if (printed == null) safeDerivedAmount(count, price) else null
        )
    }

    fun parse(raw: String): Parsed {
        val lines = raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(500)
            .toList()

        val separatorLine = Regex("^[^\\p{L}\\p{N}]+$")
        val receiptHeadingLabel = Regex("(?i)^(?:struk(?:\\s+(?:belanja|pembayaran|penjualan|kasir|pembelian|transaksi|order))?|nota(?:\\s+(?:belanja|pembayaran|penjualan|pembelian|kontan|transaksi))?|bukti\\s+(?:pembayaran|transaksi|pembelian)|receipt|sales\\s+receipt|invoice|faktur|kwitansi|kuitansi|bill|check|salinan\\s+struk|copy\\s+receipt|reprint|customer\\s+copy|merchant\\s+copy)\\b")
        val branchLocationLabel = Regex("(?i)^(?:cabang|cab\\.?|outlet|store\\s*(?:no\\.?|#|:)|gerai|toko\\s*no\\.?|kode\\s+toko|branch|area|region|wilayah)\\b")
        val addressContactLabel = Regex("(?i)^(?:alamat|alm\\.?|jl\\.?(?:\\s|$)|jln\\.?(?:\\s|$)|jalan\\b|gang\\b|gg\\.?\\s|komp\\.?|komplek\\b|perum\\.?|ruko\\b|mall\\b|plaza\\b|gedung\\b|lantai\\b|lt\\.?\\s*\\d|rt\\.?\\s*\\d|rw\\.?\\s*\\d|kec\\.?|kel\\.?|kab\\.?|kota\\b|kode\\s*pos|telp\\.?|tlp\\.?|tel\\.?|phone|ph\\.?|hp\\.?|fax|wa\\b|whatsapp|email|e-mail|ig\\b|instagram|fb\\b|tiktok|www\\.|https?://|@[\\p{L}\\p{N}_.]+)")
        val phoneNumberLine = Regex("^(?:\\+?62|0)[0-9\\s()\\-]{7,15}$")
        val cityPostalLine = Regex("(?i)^[a-z\\s.,-]+\\b\\d{5}\\b$")
        val subtotalLabel = Regex("(?i)^(?:sub\\s*[- ]?\\s*total|subtotal)\\b")
        val registerCount = Regex("(?i)\\b(?:brs\\s*[:=]\\s*\\d+|qty\\s*[:=]\\s*\\d+(?:[.,]\\d{1,3})?)(?=[\\s,/|]|$)")
        val registerRowCount = Regex("(?i)\\bbrs\\s*[:=]\\s*(\\d+)\\b")
        val totalCountLabel = Regex("(?i)^(?:total\\s*[:\\-]?\\s*(?:\\d+\\s*(?:item|items|qty|barang|produk|pcs|pc|bh|buah|unit|porsi|cup)|(?:item|items|qty|barang|produk|unit|kuantitas|jenis|pcs|porsi))\\b|qty\\s*total|jml\\s*item|jumlah\\s*(?:item|barang|qty))\\b")
        val discountLabel = Regex("(?i)^(?:diskon|discount|disc\\.?|potongan|hemat|anda\\s+hemat|total\\s+hemat|voucher|promo|cashback)\\b")
        val paidLabel = Regex("(?i)^(?:total\\s+(?:tunai|bayar\\s+tunai)|bayar\\s+tunai|tunai|cash|uang\\s*tunai|bayar|dibayar|nominal\\s*bayar|pembayaran|qris|gopay|ovo|dana|shopeepay|linkaja|debit|kredit|kartu|edc|transfer|non\\s*tunai|e-wallet)\\b")
        val grandTotalLabel = Regex("(?i)^(?:grand\\s*total|total\\s*(?:bayar|belanja|akhir|tagihan|pembayaran|pembelian|harga|keseluruhan)|jumlah\\s*(?:bayar|total|tagihan)|net\\s*total|nett?\\s*total)\\b")
        val plainTotalLabel = Regex("(?i)^total\\b")
        val changeLabel = Regex("(?i)^(?:kembali(?:an)?|change|uang\\s*kembali)\\b")
        val taxFeeLabel = Regex("(?i)^(?:pajak|ppn(?:\\s*\\d+%?)?|pb1(?:\\s*\\d+%?)?|tax|vat|service(?:\\s*charge)?|biaya\\s*(?:layanan|admin|kemasan|pengiriman|aplikasi|kirim|bungkus|tambahan)|ongkir|ongkos\\s*kirim|pembulatan|rounding)\\b")
        val taxBreakdownMetaLabel = Regex("(?i)^(?:dpp|harga\\s+jual|nilai\\s+lain)\\b")
        val trxMetaLabel = Regex("(?i)^(?:no\\.?\\s*(?:struk|nota|bon|trx|transaksi|ref|referensi|faktur|inv|invoice|order|antrian|meja|telp|hp|pelanggan|member|kartu|approval|batch|trace)?\\b|trx\\s*(?:id|no)?\\b|order\\s*(?:id|no)?\\b|ref(?:\\s*no)?\\b|meja\\b|table\\b|tangga(?:[l|i1](?=$|[^\\p{L}])|$)|tgl\\.?\\b|date\\b|waktu|time\\b|jam\\b|kasir|cashier|operator|pelayan|waiter|server|staff|petugas|shift\\b|mode\\b|tipe\\b|type\\b|layanan\\b|jenis\\s+(?:order|pesanan)\\b|order\\s*type\\b|pos\\b|terminal\\b|member\\b|pel\\b|pelanggan|customer\\b|tamu|guest\\b|pax\\b|dine\\s*in\\b|take\\s*away\\b|takeaway\\b|delivery\\b|queue\\b|antrian\\b|npwp\\b)")
        val standaloneCountMeta = Regex("(?i)^\\d+\\s*(?:item|items|barang|produk|menu|jenis|pcs|porsi)\\s*$")
        val footerPromoLabel = Regex("(?i)^(?:terima\\s*kasih|thank\\s*you|thanks\\b|selamat\\s+(?:datang|menikmati|berbelanja)|sampai\\s+jumpa|please\\s+come\\s+again|follow\\s+(?:us|ig)|saran\\s*(?:&|dan)\\s*kritik|kritik\\s*(?:&|dan)\\s*saran|layanan\\s+konsumen|call\\s+center|hotline|barang\\s+yang\\s+sudah\\s+dibeli|harga\\s+sudah\\s+termasuk|simpan\\s+struk|berlaku\\s+s/?d|wifi\\b|password\\b|kunjungi\\b|powered\\s+by\\b)")
        val promoDateLine = Regex("(?i)\\b(?:berlaku|promo|exp|expired|kadaluarsa|periode|undian|s/d|s\\.d\\.|hingga)\\b")
        val labeledDateLine = Regex("(?i)^(?:tangga(?:[l|i1](?=$|[^\\p{L}])|$)|tgl\\.?|date|waktu|tgl\\.?\\s*trx|trx\\s*date)\\b")

        val twoLineQtyPrice = Regex(
            "^\\s*([0-9]+(?:[.,][0-9]{1,3})?)\\s*(?:($UNIT_WORDS)\\b)?\\s*(?:[xX*]\\s*@?\\s*|@\\s*)(?:(?:Rp\\.?|IDR)\\s*)?([0-9]{1,3}(?:[.,][0-9]{3})+(?:[.,]00)?|[0-9]+(?:[.,]00)?)(?:\\s*(?:,-|/-))?(?:\\s*=?\\s*(?:(?:Rp\\.?|IDR)\\s*)?([0-9]{1,3}(?:[.,][0-9]{3})+(?:[.,]00)?|[0-9]+(?:[.,]00)?)(?:\\s*(?:,-|/-))?)?\\s*$",
            RegexOption.IGNORE_CASE
        )
        val twoLineSpaceQtyPriceTotal = Regex(
            "^\\s*([0-9]+(?:[.,][0-9]{1,3})?)\\s*(?:($UNIT_WORDS)\\b)?\\s+(?:(?:Rp\\.?|IDR)\\s*)?([0-9]{1,3}(?:[.,][0-9]{3})+(?:[.,]00)?|[0-9]{3,}(?:[.,]00)?)(?:\\s*(?:,-|/-))?\\s+(?:(?:Rp\\.?|IDR)\\s*)?([0-9]{1,3}(?:[.,][0-9]{3})+(?:[.,]00)?|[0-9]{3,}(?:[.,]00)?)(?:\\s*(?:,-|/-))?\\s*$",
            RegexOption.IGNORE_CASE
        )
        val twoLineSpaceQtyPriceOnly = Regex(
            "^\\s*([0-9]+(?:[.,][0-9]{1,3})?)\\s*(?:($UNIT_WORDS)\\b)?\\s+(?:(?:Rp\\.?|IDR)\\s*)?([0-9]{1,3}(?:[.,][0-9]{3})+(?:[.,]00)?|[0-9]{3,}(?:[.,]00)?)(?:\\s*(?:,-|/-))?\\s*$",
            RegexOption.IGNORE_CASE
        )
        val inlineQtyPriceEnd = Regex(
            "^(.+?)\\s+([0-9]+(?:[.,][0-9]{1,3})?)\\s*(?:($UNIT_WORDS)\\b)?\\s*(?:[xX*]\\s*@?\\s*|@\\s*)(?:(?:Rp\\.?|IDR)\\s*)?([0-9]{1,3}(?:[.,][0-9]{3})+(?:[.,]00)?|[0-9]+(?:[.,]00)?)(?:\\s*(?:,-|/-))?(?:\\s*=?\\s*(?:(?:Rp\\.?|IDR)\\s*)?([0-9]{1,3}(?:[.,][0-9]{3})+(?:[.,]00)?|[0-9]+(?:[.,]00)?)(?:\\s*(?:,-|/-))?)?\\s*$",
            RegexOption.IGNORE_CASE
        )
        val inlineSpaceQtyPriceTotalEnd = Regex(
            "^(.+?)\\s+([0-9]+(?:[.,][0-9]{1,3})?)\\s*(?:($UNIT_WORDS)\\b)?\\s+(?:(?:Rp\\.?|IDR)\\s*)?([0-9]{1,3}(?:[.,][0-9]{3})+(?:[.,]00)?|[0-9]{3,}(?:[.,]00)?)(?:\\s*(?:,-|/-))?\\s+(?:(?:Rp\\.?|IDR)\\s*)?([0-9]{1,3}(?:[.,][0-9]{3})+(?:[.,]00)?|[0-9]{3,}(?:[.,]00)?)(?:\\s*(?:,-|/-))?\\s*$",
            RegexOption.IGNORE_CASE
        )
        val leadingQtyName = Regex(
            "^([0-9]+(?:[.,][0-9]{1,3})?)\\s*(?:[xX]\\s*(?:($UNIT_WORDS)\\b)?|($UNIT_WORDS)\\b)\\s+(.+)$",
            RegexOption.IGNORE_CASE
        )
        val trailingQtyMarker = Regex(
            "^(.+?)\\s+[xX]\\s*([0-9]+(?:[.,][0-9]{1,3})?)\\s*$"
        )

        fun isMetadataLine(stripped: String): Boolean =
            stripped.startsWith(":") ||
                receiptHeadingLabel.containsMatchIn(stripped) ||
                branchLocationLabel.containsMatchIn(stripped) ||
                addressContactLabel.containsMatchIn(stripped) ||
                phoneNumberLine.matches(stripped) ||
                cityPostalLine.matches(stripped) ||
                taxBreakdownMetaLabel.containsMatchIn(stripped) ||
                trxMetaLabel.containsMatchIn(stripped) ||
                standaloneCountMeta.matches(stripped) ||
                footerPromoLabel.containsMatchIn(stripped)

        val grandTotals = mutableListOf<Long>()
        val plainTotals = mutableListOf<Long>()
        val subtotals = mutableListOf<Long>()
        val summaryAmounts = mutableListOf<Long>()
        val summaryRowCounts = mutableListOf<Int>()
        var hasRegisterSummary = false
        var hasUnresolvedSummary = false
        var hasUnresolvedAdjustment = false
        var taxFeeSum = 0L
        var hasTaxFee = false
        var discountSum = 0L
        var hasDiscount = false
        val paidValues = mutableSetOf<Long>()
        val changeValues = mutableSetOf<Long>()
        val labeledDates = mutableListOf<String>()
        val unlabeledDates = mutableListOf<String>()
        val consumedIndices = mutableSetOf<Int>()
        var firstTotalOrPaymentIdx = Int.MAX_VALUE

        for (i in lines.indices) {
            if (i in consumedIndices) continue
            val line = lines[i]
            val stripped = stripBorders(line)

            if (!promoDateLine.containsMatchIn(line)) {
                val datesOnLine = extractAllDatesFromLine(line)
                if (datesOnLine.isNotEmpty()) {
                    if (labeledDateLine.containsMatchIn(stripped)) {
                        datesOnLine.forEach { if (it !in labeledDates) labeledDates.add(it) }
                    } else {
                        datesOnLine.forEach { if (it !in unlabeledDates) unlabeledDates.add(it) }
                    }
                }
            }

            if (stripped.isEmpty() || separatorLine.matches(line)) {
                consumedIndices.add(i)
                continue
            }

            fun resolveLineAmount(extractDiscount: Boolean = false): Long? {
                val direct = if (extractDiscount) extractSignedOrDiscountMagnitude(line) else extractTrailingMoney(line)?.second
                if (direct != null) return direct
                if (i + 1 < lines.size && (i + 1) !in consumedIndices) {
                    val nextLine = lines[i + 1]
                    val nextVal = if (extractDiscount) {
                        isPureMoneyLine(nextLine.replace("(", "").replace(")", "").removePrefix("-").trim())
                    } else {
                        isPureMoneyLine(nextLine)
                    }
                    if (nextVal != null) {
                        consumedIndices.add(i + 1)
                        return nextVal
                    }
                }
                return null
            }

            when {
                subtotalLabel.containsMatchIn(stripped) -> {
                    consumedIndices.add(i)
                    firstTotalOrPaymentIdx = minOf(firstTotalOrPaymentIdx, i)
                    resolveLineAmount()?.let { subtotals.add(it) }
                }
                registerCount.find(stripped)?.range?.first == 0 -> {
                    consumedIndices.add(i)
                    firstTotalOrPaymentIdx = minOf(firstTotalOrPaymentIdx, i)
                    hasRegisterSummary = true
                    registerRowCount.find(stripped)?.groupValues?.get(1)
                        ?.toIntOrNull()?.let(summaryRowCounts::add)
                    val remainder = stripped.replace(registerCount, "").trim(' ', ',', '/', '|', ':', '=')
                    if (remainder.isEmpty()) {
                        val nextIndex = i + 1
                        if (nextIndex in lines.indices && nextIndex !in consumedIndices) {
                            isPureMoneyLine(lines[nextIndex])?.let {
                                summaryAmounts.add(it)
                                consumedIndices.add(nextIndex)
                            }
                        }
                    } else {
                        val printed = isPureMoneyLine(remainder)
                        if (printed == null) hasUnresolvedSummary = true else summaryAmounts.add(printed)
                    }
                }
                totalCountLabel.containsMatchIn(stripped) -> {
                    consumedIndices.add(i)
                    firstTotalOrPaymentIdx = minOf(firstTotalOrPaymentIdx, i)
                }
                discountLabel.containsMatchIn(stripped) -> {
                    consumedIndices.add(i)
                    firstTotalOrPaymentIdx = minOf(firstTotalOrPaymentIdx, i)
                    resolveLineAmount(extractDiscount = true)?.let {
                        hasDiscount = true
                        discountSum = (discountSum + it).coerceAtMost(MAX_MONEY)
                    } ?: run { hasUnresolvedAdjustment = true }
                }
                taxFeeLabel.containsMatchIn(stripped) -> {
                    consumedIndices.add(i)
                    firstTotalOrPaymentIdx = minOf(firstTotalOrPaymentIdx, i)
                    resolveLineAmount()?.let {
                        hasTaxFee = true
                        taxFeeSum = (taxFeeSum + it).coerceAtMost(MAX_MONEY)
                    } ?: run { hasUnresolvedAdjustment = true }
                }
                changeLabel.containsMatchIn(stripped) -> {
                    consumedIndices.add(i)
                    firstTotalOrPaymentIdx = minOf(firstTotalOrPaymentIdx, i)
                    resolveLineAmount()?.let(changeValues::add)
                }
                grandTotalLabel.containsMatchIn(stripped) -> {
                    consumedIndices.add(i)
                    firstTotalOrPaymentIdx = minOf(firstTotalOrPaymentIdx, i)
                    resolveLineAmount()?.let { grandTotals.add(it) }
                }
                paidLabel.containsMatchIn(stripped) -> {
                    consumedIndices.add(i)
                    firstTotalOrPaymentIdx = minOf(firstTotalOrPaymentIdx, i)
                    resolveLineAmount()?.let(paidValues::add)
                }
                plainTotalLabel.containsMatchIn(stripped) -> {
                    consumedIndices.add(i)
                    firstTotalOrPaymentIdx = minOf(firstTotalOrPaymentIdx, i)
                    resolveLineAmount()?.let { plainTotals.add(it) }
                }
                isMetadataLine(stripped) || (
                    i + 1 < lines.size &&
                        lines[i + 1].trim().startsWith(":") &&
                        extractTrailingMoney(stripped, requireMinHundredWithoutCurrency = true) == null
                    ) -> {
                    consumedIndices.add(i)
                }
            }
        }

        val (detectedDate, ambiguousDates) = when {
            labeledDates.size == 1 -> labeledDates.first() to emptyList<String>()
            labeledDates.size > 1 -> null to labeledDates
            unlabeledDates.size == 1 -> unlabeledDates.first() to emptyList<String>()
            unlabeledDates.size > 1 -> null to unlabeledDates
            else -> null to emptyList()
        }

        val distinctGrand = grandTotals.distinct()
        val distinctPlain = plainTotals.distinct()
        val (resolvedTotal, ambiguous) = when {
            distinctGrand.size == 1 -> distinctGrand.first() to emptyList()
            distinctGrand.size > 1 -> null to distinctGrand
            distinctPlain.size == 1 -> distinctPlain.first() to emptyList()
            distinctPlain.size > 1 -> null to distinctPlain
            else -> null to emptyList()
        }

        val priceFirstRows = mutableMapOf<Int, Pair<Candidate, Int>>()
        val priceFirstFragments = mutableSetOf<Int>()
        var row = 0
        while (row < minOf(lines.size, firstTotalOrPaymentIdx)) {
            if (row in consumedIndices || extractDateFromLine(lines[row]) != null) {
                row++
                continue
            }
            var expression = lines[row]
            var end = row
            var candidate = priceFirstCandidate(expression)
            val lastFragment = minOf(row + 2, lines.lastIndex, firstTotalOrPaymentIdx - 1)
            for (nextIndex in row + 1..lastFragment) {
                if (candidate?.amount != null) break
                val next = lines[nextIndex]
                if (nextIndex in consumedIndices || extractDateFromLine(next) != null) break
                if (!expressionBreak.containsMatchIn(expression) && !expressionContinuation.containsMatchIn(next)) break
                expression += " $next"
                priceFirstCandidate(expression)?.let {
                    candidate = it
                    end = nextIndex
                }
            }
            candidate?.let {
                priceFirstRows[row] = it.copy(rawLine = lines.subList(row, end + 1).joinToString(" | ")) to end
                priceFirstFragments.addAll(row + 1..end)
                row = end
            }
            row++
        }

        fun isContinuationQtyLine(idx: Int): Boolean {
            if (idx !in lines.indices || idx in consumedIndices) return false
            val line = lines[idx]
            if (priceFirstRows[idx]?.first?.name?.isEmpty() == true) return true
            if (twoLineQtyPrice.matches(line)) return true
            val spaceTwo = twoLineSpaceQtyPriceTotal.matchEntire(line)
            if (spaceTwo != null) {
                val q = quantity(spaceTwo.groupValues[1])
                val p = money(spaceTwo.groupValues[3])
                val t = money(spaceTwo.groupValues[4])
                if (q != null && p != null && t != null && amountsPlausiblyConsistent(q, p, t)) return true
            }
            if (idx + 1 in lines.indices && (idx + 1) !in consumedIndices && isPureMoneyLine(lines[idx + 1]) != null) {
                val spaceOne = twoLineSpaceQtyPriceOnly.matchEntire(line)
                if (spaceOne != null) {
                    val q = quantity(spaceOne.groupValues[1])
                    val p = money(spaceOne.groupValues[3])
                    val t = isPureMoneyLine(lines[idx + 1])
                    if (q != null && p != null && t != null && amountsPlausiblyConsistent(q, p, t)) return true
                }
            }
            return false
        }

        fun looksLikeItemStart(idx: Int): Boolean {
            if (idx !in lines.indices || idx in consumedIndices) return false
            val line = lines[idx]
            if (extractDateFromLine(line) != null) return false
            if (isPureMoneyLine(line) != null) return true
            if (isContinuationQtyLine(idx) || idx in priceFirstRows) return true
            if (inlineQtyPriceEnd.matches(line)) return true
            val spaceInline = inlineSpaceQtyPriceTotalEnd.matchEntire(line)
            if (spaceInline != null) {
                val q = quantity(spaceInline.groupValues[2])
                val p = money(spaceInline.groupValues[4])
                val t = money(spaceInline.groupValues[5])
                if (q != null && p != null && t != null && amountsPlausiblyConsistent(q, p, t)) return true
            }
            if (extractTrailingMoney(line, requireMinHundredWithoutCurrency = true, allowExplicitZero = true) != null) return true
            if (idx + 1 in lines.indices && isContinuationQtyLine(idx + 1) &&
                extractTrailingMoney(line, requireMinHundredWithoutCurrency = true) == null && line.any(Char::isLetter)
            ) return true
            return false
        }

        val firstItemIdx = lines.indices.firstOrNull { looksLikeItemStart(it) } ?: lines.size
        val headerBoundary = minOf(firstItemIdx, firstTotalOrPaymentIdx)

        var sawBranchOrLocationHeader = false
        val merchantIndex = (0 until headerBoundary).firstOrNull { idx ->
            val rawLine = lines[idx]
            val stripped = stripBorders(rawLine)
            if (idx in consumedIndices) {
                if (branchLocationLabel.containsMatchIn(stripped)) sawBranchOrLocationHeader = true
                return@firstOrNull false
            }
            if (stripped.count(Char::isLetter) < 2) return@firstOrNull false
            if (!stripped.contains(' ') && stripped.count(Char::isDigit) >= 4) return@firstOrNull false
            if (extractDateFromLine(stripped) != null) return@firstOrNull false
            if (isPureMoneyLine(stripped) != null) return@firstOrNull false
            if (isContinuationQtyLine(idx) || isContinuationQtyLine(idx + 1)) return@firstOrNull false
            if (idx + 1 < lines.size && (idx + 1) !in consumedIndices && isPureMoneyLine(lines[idx + 1]) != null) return@firstOrNull false
            if (extractTrailingMoney(stripped, requireMinHundredWithoutCurrency = true, allowExplicitZero = true) != null) return@firstOrNull false
            true
        }
        val merchant = merchantIndex?.let { stripBorders(lines[it]).take(100) }.orEmpty()
        val merchantUncertain = merchant.isEmpty() || sawBranchOrLocationHeader
        if (merchantIndex != null) consumedIndices.add(merchantIndex)

        val items = mutableListOf<Candidate>()
        var idx = 0
        while (idx < lines.size && items.size < 100) {
            if (idx in consumedIndices) {
                idx++
                continue
            }
            val line = lines[idx]
            if (extractDateFromLine(line) != null) {
                idx++
                continue
            }
            if (idx in priceFirstFragments) {
                idx++
                continue
            }

            // Price-first details can be on the name row, the next row, or after a wrapped name.
            val directPriceRow = priceFirstRows[idx]
            val nextPriceRow = priceFirstRows[idx + 1]
            val followingPriceRow = priceFirstRows[idx + 2]
            fun canBeNamePart(index: Int): Boolean =
                index in lines.indices && index !in consumedIndices && index !in priceFirstFragments &&
                    index !in priceFirstRows && lines[index].count(Char::isLetter) >= 2 &&
                    extractDateFromLine(lines[index]) == null &&
                    extractTrailingMoney(lines[index], requireMinHundredWithoutCurrency = true) == null &&
                    !isContinuationQtyLine(index)

            val priceRow = when {
                directPriceRow?.first?.name?.isNotEmpty() == true -> idx to directPriceRow
                canBeNamePart(idx) && nextPriceRow != null -> idx + 1 to nextPriceRow
                canBeNamePart(idx) && canBeNamePart(idx + 1) && followingPriceRow?.first?.name?.isEmpty() == true ->
                    idx + 2 to followingPriceRow
                else -> null
            }
            if (priceRow != null) {
                val (detailIndex, details) = priceRow
                val (candidate, endIndex) = details
                val name = (lines.subList(idx, detailIndex) + candidate.name)
                    .joinToString(" ").trim().trimEnd(':', '-', ' ').take(150)
                items.add(candidate.copy(name = name, rawLine = lines.subList(idx, endIndex + 1).joinToString(" | ")))
                idx = endIndex + 1
                continue
            }

            if (isPureMoneyLine(line) != null || isContinuationQtyLine(idx)) {
                idx++
                continue
            }

            fun resolveThreeLinePrintedTotal(nextIdx: Int): Pair<Long?, Int> {
                if (nextIdx in lines.indices && nextIdx !in consumedIndices) {
                    val pure = isPureMoneyLine(lines[nextIdx])
                    if (pure != null) {
                        return pure to nextIdx
                    }
                }
                return null to -1
            }

            // 1. Check 2-line / 3-line pattern with explicit qty * price [= total]
            if (idx + 1 < lines.size && (idx + 1) !in consumedIndices) {
                val qtyMatch = twoLineQtyPrice.matchEntire(lines[idx + 1])
                if (qtyMatch != null && extractTrailingMoney(line, requireMinHundredWithoutCurrency = true) == null && line.any(Char::isLetter)) {
                    val qtyVal = quantity(qtyMatch.groupValues[1])
                    val unitVal = qtyMatch.groupValues[2].takeIf { it.isNotBlank() }?.lowercase(Locale.ROOT)
                    val unitPriceVal = money(qtyMatch.groupValues[3])
                    var totalVal = qtyMatch.groupValues[4].takeIf { it.isNotBlank() }?.let(::money)
                    var extraConsumedIdx = -1
                    if (totalVal == null) {
                        val (threeVal, threeIdx) = resolveThreeLinePrintedTotal(idx + 2)
                        if (threeVal != null) {
                            totalVal = threeVal
                            extraConsumedIdx = threeIdx
                        }
                    }
                    val derivedVal = if (totalVal == null) safeDerivedAmount(qtyVal, unitPriceVal) else null
                    val cleanName = line.trimEnd(':', '-', ' ').take(150)
                    if (cleanName.length >= 2) {
                        val rawJoined = if (extraConsumedIdx >= 0) {
                            "$line | ${lines[idx + 1]} | ${lines[extraConsumedIdx]}"
                        } else {
                            "$line | ${lines[idx + 1]}"
                        }
                        items.add(
                            Candidate(
                                name = cleanName,
                                amount = totalVal,
                                quantityMilli = qtyVal,
                                unit = unitVal,
                                unitPrice = unitPriceVal,
                                rawLine = rawJoined,
                                derivedAmount = derivedVal
                            )
                        )
                        consumedIndices.add(idx)
                        consumedIndices.add(idx + 1)
                        if (extraConsumedIdx >= 0) {
                            consumedIndices.add(extraConsumedIdx)
                            idx = extraConsumedIdx + 1
                        } else {
                            idx += 2
                        }
                        continue
                    }
                }

                // 1b. Check 2-line space-separated: "<Name>" / "<qty> [unit] <unitPrice> <lineTotal>"
                val spaceTwoMatch = twoLineSpaceQtyPriceTotal.matchEntire(lines[idx + 1])
                if (spaceTwoMatch != null && extractTrailingMoney(line, requireMinHundredWithoutCurrency = true) == null && line.any(Char::isLetter)) {
                    val qtyVal = quantity(spaceTwoMatch.groupValues[1])
                    val unitVal = spaceTwoMatch.groupValues[2].takeIf { it.isNotBlank() }?.lowercase(Locale.ROOT)
                    val unitPriceVal = money(spaceTwoMatch.groupValues[3])
                    val totalVal = money(spaceTwoMatch.groupValues[4])
                    val cleanName = line.trimEnd(':', '-', ' ').take(150)
                    if (qtyVal != null && unitPriceVal != null && totalVal != null &&
                        amountsPlausiblyConsistent(qtyVal, unitPriceVal, totalVal) && cleanName.length >= 2
                    ) {
                        items.add(
                            Candidate(
                                name = cleanName,
                                amount = totalVal,
                                quantityMilli = qtyVal,
                                unit = unitVal,
                                unitPrice = unitPriceVal,
                                rawLine = "$line | ${lines[idx + 1]}"
                            )
                        )
                        consumedIndices.add(idx)
                        consumedIndices.add(idx + 1)
                        idx += 2
                        continue
                    }
                }

                // 1c. Check 3-line space-separated: "<Name>" / "<qty> [unit] <unitPrice>" / "<lineTotal>"
                val spacePriceOnlyMatch = twoLineSpaceQtyPriceOnly.matchEntire(lines[idx + 1])
                if (spacePriceOnlyMatch != null && idx + 2 < lines.size && (idx + 2) !in consumedIndices &&
                    extractTrailingMoney(line, requireMinHundredWithoutCurrency = true) == null && line.any(Char::isLetter)
                ) {
                    val qtyVal = quantity(spacePriceOnlyMatch.groupValues[1])
                    val unitVal = spacePriceOnlyMatch.groupValues[2].takeIf { it.isNotBlank() }?.lowercase(Locale.ROOT)
                    val unitPriceVal = money(spacePriceOnlyMatch.groupValues[3])
                    val totalVal = isPureMoneyLine(lines[idx + 2])
                    val cleanName = line.trimEnd(':', '-', ' ').take(150)
                    if (qtyVal != null && unitPriceVal != null && totalVal != null &&
                        amountsPlausiblyConsistent(qtyVal, unitPriceVal, totalVal) && cleanName.length >= 2
                    ) {
                        items.add(
                            Candidate(
                                name = cleanName,
                                amount = totalVal,
                                quantityMilli = qtyVal,
                                unit = unitVal,
                                unitPrice = unitPriceVal,
                                rawLine = "$line | ${lines[idx + 1]} | ${lines[idx + 2]}"
                            )
                        )
                        consumedIndices.add(idx)
                        consumedIndices.add(idx + 1)
                        consumedIndices.add(idx + 2)
                        idx += 3
                        continue
                    }
                }
            }

            // 2. Check inline qty * price [= total]: "ROTI TAWAR 2 x 12.500 = 25.000"
            val inlineQP = inlineQtyPriceEnd.matchEntire(line)
            if (inlineQP != null) {
                val rawName = inlineQP.groupValues[1].trim().trimEnd(':', '-', ' ')
                val qtyVal = quantity(inlineQP.groupValues[2])
                val unitVal = inlineQP.groupValues[3].takeIf { it.isNotBlank() }?.lowercase(Locale.ROOT)
                val unitPriceVal = money(inlineQP.groupValues[4])
                val totalVal = inlineQP.groupValues[5].takeIf { it.isNotBlank() }?.let(::money)
                val derivedVal = if (totalVal == null) safeDerivedAmount(qtyVal, unitPriceVal) else null
                if (rawName.length >= 2 && rawName.any(Char::isLetter)) {
                    items.add(
                        Candidate(
                            name = rawName.take(150),
                            amount = totalVal,
                            quantityMilli = qtyVal,
                            unit = unitVal,
                            unitPrice = unitPriceVal,
                            rawLine = line,
                            derivedAmount = derivedVal
                        )
                    )
                    consumedIndices.add(idx)
                    idx++
                    continue
                }
            }

            // 2b. Check inline space-separated "<Name> <qty> [unit] <unitPrice> <lineTotal>"
            val inlineSpaceQP = inlineSpaceQtyPriceTotalEnd.matchEntire(line)
            if (inlineSpaceQP != null) {
                val rawName = inlineSpaceQP.groupValues[1].trim().trimEnd(':', '-', ' ')
                val qtyVal = quantity(inlineSpaceQP.groupValues[2])
                val unitVal = inlineSpaceQP.groupValues[3].takeIf { it.isNotBlank() }?.lowercase(Locale.ROOT)
                val unitPriceVal = money(inlineSpaceQP.groupValues[4])
                val totalVal = money(inlineSpaceQP.groupValues[5])
                if (rawName.length >= 2 && rawName.any(Char::isLetter) &&
                    qtyVal != null && unitPriceVal != null && totalVal != null &&
                    amountsPlausiblyConsistent(qtyVal, unitPriceVal, totalVal)
                ) {
                    items.add(
                        Candidate(
                            name = rawName.take(150),
                            amount = totalVal,
                            quantityMilli = qtyVal,
                            unit = unitVal,
                            unitPrice = unitPriceVal,
                            rawLine = line
                        )
                    )
                    consumedIndices.add(idx)
                    idx++
                    continue
                }
            }

            // 3. Check trailing money on single line (including explicit Rp 0 / 0 items)
            val moneyHit = extractTrailingMoney(line, requireMinHundredWithoutCurrency = true, allowExplicitZero = true)
            if (moneyHit != null) {
                var namePart = line.substring(0, moneyHit.first).trim().trimEnd(':', '-', ' ').trim()
                val addressOrCodeTail = Regex("(?i)\\b(?:no\\.?|rt|rw|lt|lantai|blok|kav|km|kode)\\s*$")
                if (moneyHit.second == 0L && addressOrCodeTail.containsMatchIn(namePart)) {
                    idx++
                    continue
                }
                var qtyVal: Long? = null
                var unitVal: String? = null

                val leadMatch = leadingQtyName.matchEntire(namePart)
                if (leadMatch != null) {
                    val parsedQty = quantity(leadMatch.groupValues[1])
                    val parsedUnit = (leadMatch.groupValues[2].ifBlank { leadMatch.groupValues[3] })
                        .takeIf { it.isNotBlank() }?.lowercase(Locale.ROOT)
                    val remainingName = leadMatch.groupValues[4].trim()
                    if (parsedQty != null && remainingName.length >= 2 && remainingName.any(Char::isLetter)) {
                        qtyVal = parsedQty
                        unitVal = parsedUnit
                        namePart = remainingName
                    }
                } else {
                    val trailMatch = trailingQtyMarker.matchEntire(namePart)
                    if (trailMatch != null) {
                        val parsedQty = quantity(trailMatch.groupValues[2])
                        val remainingName = trailMatch.groupValues[1].trim()
                        if (parsedQty != null && remainingName.length >= 2 && remainingName.any(Char::isLetter)) {
                            qtyVal = parsedQty
                            namePart = remainingName
                        }
                    }
                }

                if (namePart.length >= 2 && namePart.any(Char::isLetter) && extractDateFromLine(namePart) == null) {
                    items.add(
                        Candidate(
                            name = namePart.take(150),
                            amount = moneyHit.second,
                            quantityMilli = qtyVal,
                            unit = unitVal,
                            unitPrice = null,
                            rawLine = line
                        )
                    )
                    consumedIndices.add(idx)
                    idx++
                    continue
                }
            }

            // 4. Multi-line product descriptions (continuation into next item line) or incomplete item line
            val isInsideBodyBeforeTotals = (items.isNotEmpty() || idx > headerBoundary || merchantIndex != null) && idx < firstTotalOrPaymentIdx
            if (isInsideBodyBeforeTotals && line.count(Char::isLetter) >= 2) {
                // Check if this line wraps into the next unconsumed line that forms an item
                if (idx + 1 < lines.size && (idx + 1) !in consumedIndices) {
                    val nextLine = lines[idx + 1]
                    val nextIsInlineItem = inlineQtyPriceEnd.matches(nextLine) ||
                        inlineSpaceQtyPriceTotalEnd.matches(nextLine) ||
                        extractTrailingMoney(nextLine, requireMinHundredWithoutCurrency = true, allowExplicitZero = true) != null
                    val nextHasThreeLine = idx + 2 < lines.size && (idx + 2) !in consumedIndices &&
                        isContinuationQtyLine(idx + 2) &&
                        extractTrailingMoney(nextLine, requireMinHundredWithoutCurrency = true) == null &&
                        nextLine.any(Char::isLetter)
                    if (nextIsInlineItem || nextHasThreeLine) {
                        val merged = "${line.trim()} ${nextLine.trim()}".take(150)
                        // Merge line into nextLine slot virtually by parsing nextLine with merged name
                        if (nextHasThreeLine) {
                            val qtyMatch = twoLineQtyPrice.matchEntire(lines[idx + 2])
                            val spaceTwoMatch = if (qtyMatch == null) twoLineSpaceQtyPriceTotal.matchEntire(lines[idx + 2]) else null
                            if (qtyMatch != null) {
                                val qtyVal = quantity(qtyMatch.groupValues[1])
                                val unitVal = qtyMatch.groupValues[2].takeIf { it.isNotBlank() }?.lowercase(Locale.ROOT)
                                val unitPriceVal = money(qtyMatch.groupValues[3])
                                var totalVal = qtyMatch.groupValues[4].takeIf { it.isNotBlank() }?.let(::money)
                                var extraConsumedIdx = -1
                                if (totalVal == null) {
                                    val (threeVal, threeIdx) = resolveThreeLinePrintedTotal(idx + 3)
                                    if (threeVal != null) {
                                        totalVal = threeVal
                                        extraConsumedIdx = threeIdx
                                    }
                                }
                                val derivedVal = if (totalVal == null) safeDerivedAmount(qtyVal, unitPriceVal) else null
                                items.add(
                                    Candidate(
                                        name = merged.trimEnd(':', '-', ' ').take(150),
                                        amount = totalVal,
                                        quantityMilli = qtyVal,
                                        unit = unitVal,
                                        unitPrice = unitPriceVal,
                                        rawLine = "$line | $nextLine | ${lines[idx + 2]}",
                                        derivedAmount = derivedVal
                                    )
                                )
                                consumedIndices.add(idx)
                                consumedIndices.add(idx + 1)
                                consumedIndices.add(idx + 2)
                                if (extraConsumedIdx >= 0) {
                                    consumedIndices.add(extraConsumedIdx)
                                    idx = extraConsumedIdx + 1
                                } else {
                                    idx += 3
                                }
                                continue
                            } else if (spaceTwoMatch != null) {
                                val qtyVal = quantity(spaceTwoMatch.groupValues[1])
                                val unitVal = spaceTwoMatch.groupValues[2].takeIf { it.isNotBlank() }?.lowercase(Locale.ROOT)
                                val unitPriceVal = money(spaceTwoMatch.groupValues[3])
                                val totalVal = money(spaceTwoMatch.groupValues[4])
                                if (qtyVal != null && unitPriceVal != null && totalVal != null &&
                                    amountsPlausiblyConsistent(qtyVal, unitPriceVal, totalVal)
                                ) {
                                    items.add(
                                        Candidate(
                                            name = merged.trimEnd(':', '-', ' ').take(150),
                                            amount = totalVal,
                                            quantityMilli = qtyVal,
                                            unit = unitVal,
                                            unitPrice = unitPriceVal,
                                            rawLine = "$line | $nextLine | ${lines[idx + 2]}"
                                        )
                                    )
                                    consumedIndices.add(idx)
                                    consumedIndices.add(idx + 1)
                                    consumedIndices.add(idx + 2)
                                    idx += 3
                                    continue
                                }
                            }
                        } else if (nextIsInlineItem) {
                            // Try inline patterns on nextLine, prepending line to name
                            val nInlineQP = inlineQtyPriceEnd.matchEntire(nextLine)
                            val nSpaceQP = if (nInlineQP == null) inlineSpaceQtyPriceTotalEnd.matchEntire(nextLine) else null
                            val nMoneyHit = if (nInlineQP == null && nSpaceQP == null) {
                                extractTrailingMoney(nextLine, requireMinHundredWithoutCurrency = true, allowExplicitZero = true)
                            } else null
                            if (nInlineQP != null) {
                                val subName = nInlineQP.groupValues[1].trim().trimEnd(':', '-', ' ')
                                val qtyVal = quantity(nInlineQP.groupValues[2])
                                val unitVal = nInlineQP.groupValues[3].takeIf { it.isNotBlank() }?.lowercase(Locale.ROOT)
                                val unitPriceVal = money(nInlineQP.groupValues[4])
                                val totalVal = nInlineQP.groupValues[5].takeIf { it.isNotBlank() }?.let(::money)
                                val derivedVal = if (totalVal == null) safeDerivedAmount(qtyVal, unitPriceVal) else null
                                items.add(
                                    Candidate(
                                        name = "${line.trim()} $subName".trim().take(150),
                                        amount = totalVal,
                                        quantityMilli = qtyVal,
                                        unit = unitVal,
                                        unitPrice = unitPriceVal,
                                        rawLine = "$line | $nextLine",
                                        derivedAmount = derivedVal
                                    )
                                )
                                consumedIndices.add(idx)
                                consumedIndices.add(idx + 1)
                                idx += 2
                                continue
                            } else if (nSpaceQP != null) {
                                val subName = nSpaceQP.groupValues[1].trim().trimEnd(':', '-', ' ')
                                val qtyVal = quantity(nSpaceQP.groupValues[2])
                                val unitVal = nSpaceQP.groupValues[3].takeIf { it.isNotBlank() }?.lowercase(Locale.ROOT)
                                val unitPriceVal = money(nSpaceQP.groupValues[4])
                                val totalVal = money(nSpaceQP.groupValues[5])
                                if (qtyVal != null && unitPriceVal != null && totalVal != null &&
                                    amountsPlausiblyConsistent(qtyVal, unitPriceVal, totalVal)
                                ) {
                                    items.add(
                                        Candidate(
                                            name = "${line.trim()} $subName".trim().take(150),
                                            amount = totalVal,
                                            quantityMilli = qtyVal,
                                            unit = unitVal,
                                            unitPrice = unitPriceVal,
                                            rawLine = "$line | $nextLine"
                                        )
                                    )
                                    consumedIndices.add(idx)
                                    consumedIndices.add(idx + 1)
                                    idx += 2
                                    continue
                                }
                            } else if (nMoneyHit != null) {
                                val subName = nextLine.substring(0, nMoneyHit.first).trim().trimEnd(':', '-', ' ').trim()
                                if (subName.any(Char::isLetter) && extractDateFromLine(subName) == null) {
                                    items.add(
                                        Candidate(
                                            name = "${line.trim()} $subName".trim().take(150),
                                            amount = nMoneyHit.second,
                                            quantityMilli = null,
                                            unit = null,
                                            unitPrice = null,
                                            rawLine = "$line | $nextLine"
                                        )
                                    )
                                    consumedIndices.add(idx)
                                    consumedIndices.add(idx + 1)
                                    idx += 2
                                    continue
                                }
                            }
                        }
                    }
                }

                // Otherwise emit as incomplete item line if inside item list (after >=1 parsed item, before totals/footer)
                if (items.isNotEmpty()) {
                    val cleanIncomplete = line.trimEnd(':', '-', ' ').take(150)
                    if (cleanIncomplete.length >= 2) {
                        items.add(
                            Candidate(
                                name = cleanIncomplete,
                                amount = null,
                                quantityMilli = null,
                                unit = null,
                                unitPrice = null,
                                rawLine = line
                            )
                        )
                        consumedIndices.add(idx)
                    }
                }
            }
            idx++
        }

        // An unlabeled summary amount needs corroboration from the item ledger.
        // Use cash less change only when both were read, and never override a labeled total.
        val itemSum = items.takeIf { it.isNotEmpty() && it.all { item -> item.amount != null } }
            ?.sumOf { requireNotNull(it.amount) }
        val paymentUnambiguous = paidValues.size <= 1 && changeValues.size <= 1
        val cashLessChange = paidValues.singleOrNull()?.let { paid -> changeValues.singleOrNull()?.let { paid - it } }
        val ledgerTotal = itemSum?.takeIf { sum ->
            !hasUnresolvedAdjustment && summaryRowCounts.all { it == items.size } &&
                subtotals.all { it == sum } && items.all { item ->
                    item.quantityMilli == null || item.unitPrice == null ||
                        amountsPlausiblyConsistent(item.quantityMilli, item.unitPrice, requireNotNull(item.amount))
                }
        }?.let { it + taxFeeSum - discountSum }?.takeIf { it in 0..MAX_MONEY }
        val summaryTotal = summaryAmounts.distinct().singleOrNull()?.takeIf {
            !hasUnresolvedSummary && paymentUnambiguous && it == ledgerTotal &&
                (cashLessChange == null || it == cashLessChange)
        }
        val derivedTotal = ledgerTotal?.takeIf {
            resolvedTotal == null && ambiguous.isEmpty() && hasRegisterSummary &&
                !hasUnresolvedSummary && summaryAmounts.isEmpty() && it == cashLessChange
        }

        return Parsed(
            merchant = merchant,
            date = detectedDate,
            total = resolvedTotal ?: summaryTotal.takeIf { ambiguous.isEmpty() },
            items = items,
            subtotal = subtotals.lastOrNull(),
            taxOrFee = if (hasTaxFee) taxFeeSum else null,
            discount = if (hasDiscount) discountSum else null,
            paid = paidValues.firstOrNull(),
            change = changeValues.firstOrNull(),
            ambiguousTotals = ambiguous,
            ambiguousDates = ambiguousDates,
            merchantUncertain = merchantUncertain,
            derivedTotal = derivedTotal
        )
    }

    fun normalize(name: String): String =
        name.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .replace(Regex("(?<=\\d)\\s+(?=[a-z])"), "")
}

object SplitEngine {
    const val MIN_PARTICIPANTS = 2
    const val MAX_PARTICIPANTS = 50
    const val MAX_LINES = 100
    const val MAX_FEES = 20

    fun distribute(total: Long, weights: List<Long>): List<Long> {
        require(weights.isNotEmpty() && weights.all { it >= 0 })
        require(total in -ReceiptLogic.MAX_MONEY..ReceiptLogic.MAX_MONEY)
        val sum = weights.fold(BigInteger.ZERO) { a, b -> a + BigInteger.valueOf(b) }
        require(sum.signum() > 0)
        val absolute = BigInteger.valueOf(total).abs()
        val qr = weights.map { absolute.multiply(BigInteger.valueOf(it)).divideAndRemainder(sum) }
        val result = qr.map { it[0].longValueExact() }.toMutableList()
        val left = absolute.longValueExact() - result.sum()
        qr.indices.sortedWith(compareByDescending<Int> { qr[it][1] }.thenBy { it })
            .take(left.toInt())
            .forEach { result[it]++ }
        return if (total < 0) result.map { -it } else result
    }

    fun equal(total: Long, count: Int): List<Long> {
        require(count in MIN_PARTICIPANTS..MAX_PARTICIPANTS && total in 1..ReceiptLogic.MAX_MONEY)
        return distribute(total, List(count) { 1L })
    }

    fun custom(total: Long, obligations: List<Long>): List<Long> {
        require(obligations.size in MIN_PARTICIPANTS..MAX_PARTICIPANTS && total in 1..ReceiptLogic.MAX_MONEY)
        require(obligations.all { it in 0..ReceiptLogic.MAX_MONEY })
        require(obligations.sum() == total) { "Total nominal peserta harus sama dengan tagihan." }
        return obligations
    }

    data class Line(val amount: Long, val selected: Set<Int>)
    data class Result(
        val obligations: List<Long>,
        val itemAllocations: List<List<Long>>,
        val feeAllocations: List<List<Long>>
    )

    fun calculate(total: Long, count: Int, lines: List<Line>, fees: List<Long>): Result {
        require(count in MIN_PARTICIPANTS..MAX_PARTICIPANTS && total in 1..ReceiptLogic.MAX_MONEY && lines.isNotEmpty() && lines.size <= MAX_LINES)
        require(lines.all { it.amount in 0..ReceiptLogic.MAX_MONEY && it.selected.isNotEmpty() && it.selected.all { i -> i in 0 until count } })
        require(fees.size <= MAX_FEES && fees.all { it in -ReceiptLogic.MAX_MONEY..ReceiptLogic.MAX_MONEY })
        require(lines.sumOf { it.amount } + fees.sum() == total) { "Total barang dan penyesuaian harus sama dengan tagihan." }
        val allocations = lines.map { l -> distribute(l.amount, List(count) { if (it in l.selected) 1L else 0L }) }
        val base = List(count) { i -> allocations.sumOf { it[i] } }
        val adjustments = fees.map { if (it == 0L) List(count) { 0L } else distribute(it, base) }
        val result = List(count) { i -> base[i] + adjustments.sumOf { it[i] } }
        require(result.all { it >= 0 } && result.sum() == total) { "Pembagian tidak valid." }
        return Result(result, allocations, adjustments)
    }
}
