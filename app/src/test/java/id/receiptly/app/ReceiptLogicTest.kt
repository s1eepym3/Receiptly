package id.receiptly.app

import id.receiptly.app.domain.ReceiptLogic
import id.receiptly.app.domain.SplitEngine
import org.junit.Assert.*
import org.junit.Test

class ReceiptLogicTest {

    @Test
    fun parserPrefersGrandTotal() {
        val r = ReceiptLogic.parse("TOKO\n26/11/2026\nROTI 12.500\nTOTAL 12.500\nTUNAI 20.000\nKEMBALI 7.500")
        assertEquals("TOKO", r.merchant)
        assertEquals("2026-11-26", r.date)
        assertEquals(12500L, r.total)
        assertEquals(20000L, r.paid)
        assertEquals(7500L, r.change)
        assertEquals(1, r.items.size)
        assertEquals("ROTI", r.items[0].name)
        assertEquals(12500L, r.items[0].amount)
        assertNull(r.items[0].quantityMilli) // Do not invent missing quantity
    }

    @Test
    fun totalVsSubtotalAndPaymentLines() {
        val raw = """
            WARUNG KOPI 24
            Jl. Merdeka No. 5
            Tgl: 05-12-26 14:30
            ES KOPI SUSU 22.000
            ROTI BAKAR 18.000
            SUBTOTAL 40.000
            PPN 4.000
            DISKON -5.000
            TOTAL BAYAR Rp 39.000,-
            TUNAI Rp 50.000
            KEMBALI Rp 11.000
            TOTAL ITEM 2
        """.trimIndent()
        val r = ReceiptLogic.parse(raw)
        assertEquals("WARUNG KOPI 24", r.merchant)
        assertEquals("2026-12-05", r.date)
        assertEquals(40000L, r.subtotal)
        assertEquals(4000L, r.taxOrFee)
        assertEquals(5000L, r.discount)
        assertEquals(39000L, r.total)
        assertEquals(50000L, r.paid)
        assertEquals(11000L, r.change)
        assertEquals(2, r.items.size)
    }

    @Test
    fun grandTotalOverridesIntermediateTotal() {
        val raw = """
            RESTO NUSANTARA
            NASI GORENG 28.000
            TOTAL 28.000
            SERVICE 2.800
            GRAND TOTAL 30.800
        """.trimIndent()
        val r = ReceiptLogic.parse(raw)
        assertEquals(30800L, r.total)
        assertEquals(2800L, r.taxOrFee)
        assertEquals(1, r.items.size)
    }

    @Test
    fun indonesianAmountSeparators() {
        assertEquals(12500L, ReceiptLogic.money("Rp 12.500"))
        assertEquals(12500L, ReceiptLogic.money("Rp.12.500,-"))
        assertEquals(1250000L, ReceiptLogic.money("IDR 1.250.000,00"))
        assertEquals(12500L, ReceiptLogic.money("12,500"))
        assertEquals(1250000L, ReceiptLogic.money("1,250,000.00"))
        assertNull(ReceiptLogic.money("12.50"))
        assertNull(ReceiptLogic.money("12,50"))
        assertNull(ReceiptLogic.money("-1"))
    }

    @Test
    fun quantityAndLineTotalPatterns() {
        val raw = """
            MINIMARKET HARAPAN
            12 Nov 2026
            INDOMIE GORENG 85G
            3 pcs x 3.500 = 10.500
            AQUA 600ML 4.000
            2x ROTI COKLAT 16.000
            BERAS PANDAN 2 kg x 15.000 30.000
            TOTAL 60.500
        """.trimIndent()
        val r = ReceiptLogic.parse(raw)
        assertEquals("MINIMARKET HARAPAN", r.merchant)
        assertEquals("2026-11-12", r.date)
        assertEquals(60500L, r.total)
        assertEquals(4, r.items.size)

        // 2-line item
        assertEquals("INDOMIE GORENG 85G", r.items[0].name)
        assertEquals(3000L, r.items[0].quantityMilli)
        assertEquals("pcs", r.items[0].unit)
        assertEquals(3500L, r.items[0].unitPrice)
        assertEquals(10500L, r.items[0].amount)

        // Pack size 600ML must NOT become quantity=600
        assertEquals("AQUA 600ML", r.items[1].name)
        assertNull(r.items[1].quantityMilli)
        assertEquals(4000L, r.items[1].amount)

        // Leading qty
        assertEquals("ROTI COKLAT", r.items[2].name)
        assertEquals(2000L, r.items[2].quantityMilli)
        assertEquals(16000L, r.items[2].amount)

        // Inline qty * unitPrice = lineTotal
        assertEquals("BERAS PANDAN", r.items[3].name)
        assertEquals(2000L, r.items[3].quantityMilli)
        assertEquals("kg", r.items[3].unit)
        assertEquals(15000L, r.items[3].unitPrice)
        assertEquals(30000L, r.items[3].amount)
    }

    @Test
    fun discountsAndAdditionalFees() {
        val raw = """
            APOTEK SEHAT
            01 Mei 2026
            VITAMIN C 45.000
            SUBTOTAL 45.000
            BIAYA ADMIN 2.500
            POTONGAN (5.000)
            TOTAL
            Rp 42.500
        """.trimIndent()
        val r = ReceiptLogic.parse(raw)
        assertEquals("APOTEK SEHAT", r.merchant)
        assertEquals("2026-05-01", r.date)
        assertEquals(45000L, r.subtotal)
        assertEquals(2500L, r.taxOrFee)
        assertEquals(5000L, r.discount)
        assertEquals(42500L, r.total)
        assertEquals(1, r.items.size)
    }

    @Test
    fun ambiguousTotal() {
        val r = ReceiptLogic.parse("TOKO\nTOTAL 100\nTOTAL 200")
        assertNull(r.total)
        assertEquals(listOf(100L, 200L), r.ambiguousTotals)
    }

    @Test
    fun missingValuesRemainNullOrEmpty() {
        val r = ReceiptLogic.parse("AIR MINERAL 5.000\nSNACK 10.000")
        assertEquals("", r.merchant)
        assertNull(r.date)
        assertNull(r.total)
        assertEquals(2, r.items.size)
        assertNull(r.items[0].quantityMilli)
        assertNull(r.items[0].unit)
        assertNull(r.items[0].unitPrice)
    }

    @Test
    fun malformedDatesReturnNull() {
        assertNull(ReceiptLogic.date("31/02/2026"))
        assertNull(ReceiptLogic.date("29/02/2025"))
        assertNull(ReceiptLogic.date("13/13/2026"))
        assertNull(ReceiptLogic.date("00-01-2026"))
        assertNull(ReceiptLogic.date("32 Des 2026"))
        assertEquals("2026-08-17", ReceiptLogic.date("17 Ags 2026"))
        assertEquals("2026-10-02", ReceiptLogic.date("2/10/26"))
    }

    @Test
    fun unstructuredAndIncompleteReceipts() {
        val raw = """
            === STRUK BELANJA ===
            Meja 12
            SUSU UHT 1L
            2 x 18.000
            TERIMA KASIH
        """.trimIndent()
        val r = ReceiptLogic.parse(raw)
        assertEquals("", r.merchant)
        assertNull(r.total)
        assertNull(r.date)
        assertEquals(1, r.items.size)
        assertEquals("SUSU UHT 1L", r.items[0].name)
        assertEquals(2000L, r.items[0].quantityMilli)
        assertEquals(18000L, r.items[0].unitPrice)
        assertNull(r.items[0].amount)
    }

    @Test
    fun equalSplit() {
        assertEquals(listOf(34L, 33L, 33L), SplitEngine.distribute(100, listOf(1, 1, 1)))
    }

    @Test
    fun itemSplit() {
        val lines = listOf(
            SplitEngine.Line(25000, setOf(0)),
            SplitEngine.Line(22000, setOf(1)),
            SplitEngine.Line(28000, setOf(2)),
            SplitEngine.Line(15000, setOf(0, 1, 2)),
            SplitEngine.Line(15000, setOf(0, 1, 2))
        )
        assertEquals(
            listOf(38500L, 35200L, 41800L),
            SplitEngine.calculate(115500, 3, lines, listOf(10500)).obligations
        )
    }

    @Test
    fun invalidQuantityAndMoney() {
        assertNull(ReceiptLogic.quantity("0"))
        assertNull(ReceiptLogic.money("-1"))
        assertEquals(152L, ReceiptLogic.estimate(1500, 101))
    }

    @Test
    fun equalSplitWithRemainderDeterministic() {
        val shares = SplitEngine.equal(10000L, 3)
        assertEquals(listOf(3334L, 3333L, 3333L), shares)
        assertEquals(10000L, shares.sum())

        val singleRemainder = SplitEngine.equal(101L, 4)
        assertEquals(listOf(26L, 25L, 25L, 25L), singleRemainder)
        assertEquals(101L, singleRemainder.sum())
    }

    @Test
    fun sharedItemAllocationExact() {
        val lines = listOf(
            SplitEngine.Line(10001L, setOf(0, 1)),
            SplitEngine.Line(15000L, setOf(1, 2))
        )
        val res = SplitEngine.calculate(25001L, 3, lines, emptyList())
        assertEquals(listOf(5001L, 5000L, 0L), res.itemAllocations[0])
        assertEquals(listOf(0L, 7500L, 7500L), res.itemAllocations[1])
        assertEquals(listOf(5001L, 12500L, 7500L), res.obligations)
        assertEquals(25001L, res.obligations.sum())
    }

    @Test
    fun proportionalAdditionalFeesWithRemainder() {
        val lines = listOf(
            SplitEngine.Line(10000L, setOf(0)),
            SplitEngine.Line(20000L, setOf(1)),
            SplitEngine.Line(30000L, setOf(2))
        )
        val res = SplitEngine.calculate(60005L, 3, lines, listOf(5L))
        // weights [10000, 20000, 30000] = 1:2:3; 5 * [1/6, 2/6, 3/6] = [0 r5, 1 r4, 2 r3] -> remainders +1 to 0 and 1
        assertEquals(listOf(1L, 2L, 2L), res.feeAllocations[0])
        assertEquals(listOf(10001L, 20002L, 30002L), res.obligations)
        assertEquals(60005L, res.obligations.sum())
    }

    @Test
    fun proportionalDiscountsIncludingOneRupiahTie() {
        val equalDiscount = SplitEngine.calculate(
            total = 299L,
            count = 3,
            lines = listOf(
                SplitEngine.Line(100L, setOf(0)),
                SplitEngine.Line(100L, setOf(1)),
                SplitEngine.Line(100L, setOf(2))
            ),
            fees = listOf(-1L)
        )
        assertEquals(listOf(-1L, 0L, 0L), equalDiscount.feeAllocations[0])
        assertEquals(listOf(99L, 100L, 100L), equalDiscount.obligations)
        assertEquals(299L, equalDiscount.obligations.sum())

        val weightedDiscount = SplitEngine.calculate(
            total = 45000L,
            count = 2,
            lines = listOf(
                SplitEngine.Line(20000L, setOf(0)),
                SplitEngine.Line(30000L, setOf(1))
            ),
            fees = listOf(-5000L)
        )
        assertEquals(listOf(-2000L, -3000L), weightedDiscount.feeAllocations[0])
        assertEquals(listOf(18000L, 27000L), weightedDiscount.obligations)
        assertEquals(45000L, weightedDiscount.obligations.sum())
    }

    @Test
    fun invalidParticipantSelectionRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            SplitEngine.calculate(10000L, 2, listOf(SplitEngine.Line(10000L, emptySet())), emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            SplitEngine.calculate(10000L, 2, listOf(SplitEngine.Line(10000L, setOf(2))), emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            SplitEngine.calculate(10000L, 1, listOf(SplitEngine.Line(10000L, setOf(0))), emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            SplitEngine.equal(10000L, 51)
        }
    }

    @Test
    fun itemTotalMismatchRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            SplitEngine.calculate(
                total = 50000L,
                count = 2,
                lines = listOf(SplitEngine.Line(20000L, setOf(0)), SplitEngine.Line(25000L, setOf(1))),
                fees = emptyList()
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            SplitEngine.calculate(
                total = 10000L,
                count = 2,
                lines = listOf(SplitEngine.Line(0L, setOf(0)), SplitEngine.Line(0L, setOf(1))),
                fees = listOf(10000L)
            )
        }
    }

    @Test
    fun customSplitValidationAndMismatchRejected() {
        assertEquals(listOf(0L, 50000L), SplitEngine.custom(50000L, listOf(0L, 50000L)))
        assertThrows(IllegalArgumentException::class.java) {
            SplitEngine.custom(50000L, listOf(20000L, 20000L))
        }
        assertThrows(IllegalArgumentException::class.java) {
            SplitEngine.custom(50000L, listOf(-1000L, 51000L))
        }
        assertThrows(IllegalArgumentException::class.java) {
            SplitEngine.custom(50000L, listOf(50000L))
        }
    }

    @Test
    fun negativeFinalObligationRejected() {
        // Base [2, 8], three separate -3 discounts: each rounds -1 to index 0 -> 2 - 3 = -1 < 0
        assertThrows(IllegalArgumentException::class.java) {
            SplitEngine.calculate(
                total = 1L,
                count = 2,
                lines = listOf(SplitEngine.Line(2L, setOf(0)), SplitEngine.Line(8L, setOf(1))),
                fees = listOf(-3L, -3L, -3L)
            )
        }
    }

    @Test
    fun exactFinalSumAcrossCombinedAdjustments() {
        val lines = listOf(
            SplitEngine.Line(33333L, setOf(0, 1)),
            SplitEngine.Line(21750L, setOf(1, 2)),
            SplitEngine.Line(14917L, setOf(0, 2, 3))
        )
        // Subtotal = 70000; +7000 service + 3501 tax - 4500 promo = 76001
        val res = SplitEngine.calculate(76001L, 4, lines, listOf(7000L, 3501L, -4500L))
        assertEquals(76001L, res.obligations.sum())
        assertTrue(res.obligations.all { it >= 0L })
    }

    @Test
    fun largeValidValuesAndInputLimits() {
        val max = ReceiptLogic.MAX_MONEY
        val equalMax = SplitEngine.equal(max, 50)
        assertEquals(50, equalMax.size)
        assertEquals(max, equalMax.sum())

        val hundredLines = List(SplitEngine.MAX_LINES) { SplitEngine.Line(1000L, setOf(it % 50)) }
        val twentyFees = List(SplitEngine.MAX_FEES) { 500L }
        val maxCalc = SplitEngine.calculate(100000L + 10000L, 50, hundredLines, twentyFees)
        assertEquals(110000L, maxCalc.obligations.sum())

        assertThrows(IllegalArgumentException::class.java) {
            SplitEngine.equal(max + 1L, 2)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SplitEngine.calculate(
                101000L,
                2,
                List(SplitEngine.MAX_LINES + 1) { SplitEngine.Line(1000L, setOf(0)) },
                emptyList()
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            SplitEngine.calculate(
                1000L,
                2,
                listOf(SplitEngine.Line(1000L, setOf(0))),
                List(SplitEngine.MAX_FEES + 1) { 0L }
            )
        }
    }

    @Test
    fun merchantExtractionHandlesBordersHeadingsAndCroppedHeaders() {
        val bordered = """
            === HARVIES COFFEE ===
            Cabang Kemang
            Jl. Kemang Raya No. 12
            Jakarta Selatan 12730
            Telp: 08123456789
            No. Struk: TRX-20261201-01
            Kasir: Rina
            Meja: 04
            01-12-2026 14:30
            Double Choco
            2 x 7.000 = 14.000
            TOTAL BAYAR Rp 14.000
            Terima kasih atas kunjungan Anda
        """.trimIndent()
        val parsed = ReceiptLogic.parse(bordered)
        assertEquals("HARVIES COFFEE", parsed.merchant)
        assertEquals("2026-12-01", parsed.date)
        assertEquals(14000L, parsed.total)
        assertEquals(1, parsed.items.size)

        val croppedTopWithOnlyMetadata = """
            STRUK PEMBAYARAN
            Cabang Sudirman
            Jl. Jend. Sudirman Kav. 10
            0812-3456-7890
            Kasir: Budi
            01-12-2026
            Double Choco 14.000
            TOTAL 14.000
        """.trimIndent()
        val cropped = ReceiptLogic.parse(croppedTopWithOnlyMetadata)
        assertEquals("", cropped.merchant)
        assertTrue(cropped.merchantUncertain)
        assertEquals("2026-12-01", cropped.date)
        assertEquals(14000L, cropped.total)
        assertEquals(1, cropped.items.size)
        assertEquals("Double Choco", cropped.items[0].name)
    }

    @Test
    fun dateFormatsWithTimeValidationPromoFilteringAndConflictDetection() {
        assertEquals("2026-12-01", ReceiptLogic.date("2026-12-01"))
        assertEquals("2026-12-01", ReceiptLogic.date("2026-12-01T14:30:00"))
        assertEquals("2026-12-01", ReceiptLogic.date("01/12/2026 09:45"))
        assertEquals("2026-12-01", ReceiptLogic.date("01-12-2026 14.30 WIB"))
        assertEquals("2026-12-01", ReceiptLogic.date("01-12-26 jam 08:15"))
        assertEquals("2026-12-05", ReceiptLogic.date("05 Des 2026 19:00"))
        assertNull(ReceiptLogic.date("30/02/2026 10:00"))
        assertNull(ReceiptLogic.date("2026-12-01 25:99"))

        // Promo expiry date must not override labeled transaction date
        val withPromo = """
            TOKO MAJU
            Tgl: 01-12-2026 10:15
            KOPI 15.000
            TOTAL 15.000
            Promo berlaku s/d 31-12-2026
        """.trimIndent()
        val promoParsed = ReceiptLogic.parse(withPromo)
        assertEquals("2026-12-01", promoParsed.date)
        assertTrue(promoParsed.ambiguousDates.isEmpty())

        // Conflicting plausible transaction dates must not pick one with false confidence
        val conflictingDates = """
            TOKO BINTANG
            01-12-2026
            02-12-2026
            ROTI 10.000
            TOTAL 10.000
        """.trimIndent()
        val conflictParsed = ReceiptLogic.parse(conflictingDates)
        assertNull(conflictParsed.date)
        assertEquals(listOf("2026-12-01", "2026-12-02"), conflictParsed.ambiguousDates)
    }

    @Test
    fun paymentMetadataDppPhoneBarcodesAndCroppedTotalsHandledSafely() {
        val indomaretLike = """
            INDOMARET KEMANG
            8991002101122
            Telp 0217991234
            01-12-2026 17:20
            SUSU UHT 250 ML 6.500
            ROTI TAWAR 15.000
            TOTAL : 2 ITEM
            SUBTOTAL 21.500
            DPP 19.369
            PPN 2.131
            ANDA HEMAT 2.000
            TOTAL BELANJA 21.500
            QRIS BCA 21.500
            KEMBALI 0
        """.trimIndent()
        val parsed = ReceiptLogic.parse(indomaretLike)
        assertEquals("INDOMARET KEMANG", parsed.merchant)
        assertEquals(21500L, parsed.total)
        assertEquals(21500L, parsed.subtotal)
        assertEquals(2131L, parsed.taxOrFee)
        assertEquals(2000L, parsed.discount)
        assertEquals(21500L, parsed.paid)
        assertEquals(0L, parsed.change)
        assertEquals(2, parsed.items.size)
        assertEquals("SUSU UHT 250 ML", parsed.items[0].name)
        assertNull(parsed.items[0].quantityMilli) // 250 ML is package size, not quantity
        assertEquals(6500L, parsed.items[0].amount)

        // Cropped bottom (no total line) + phone number must never become grand total
        val croppedBottom = """
            KEDAI KOPI
            WA 081234567890
            01-12-2026
            KOPI SUSU 18.000
        """.trimIndent()
        val croppedParsed = ReceiptLogic.parse(croppedBottom)
        assertNull(croppedParsed.total)
        assertEquals(1, croppedParsed.items.size)
        assertEquals(18000L, croppedParsed.items[0].amount)
    }

    @Test
    fun lineItemsSpaceColumnsThreeLineMultiLineZeroPriceDerivedAndIncomplete() {
        val complex = """
            TOKO SERBA ADA
            01-12-2026
            Double Choco 2 7.000 14.000
            Minyak Goreng
            1,5 liter x 18.000
            27.000
            Kopi Susu Gula Aren
            Less Sugar 22.000
            Susu UHT 1L
            2 pack x 18.000
            KANTONG PLASTIK Rp 0
            SNACK TANPA HARGA
            TOTAL BELANJA 63.000
        """.trimIndent()
        val parsed = ReceiptLogic.parse(complex)
        assertEquals("TOKO SERBA ADA", parsed.merchant)
        assertEquals(63000L, parsed.total)
        assertEquals(6, parsed.items.size)

        // 1. Space-separated inline qty unitPrice lineTotal
        assertEquals("Double Choco", parsed.items[0].name)
        assertEquals(2000L, parsed.items[0].quantityMilli)
        assertEquals(7000L, parsed.items[0].unitPrice)
        assertEquals(14000L, parsed.items[0].amount)

        // 2. 3-line item with decimal quantity and printed total on 3rd line
        assertEquals("Minyak Goreng", parsed.items[1].name)
        assertEquals(1500L, parsed.items[1].quantityMilli)
        assertEquals("liter", parsed.items[1].unit)
        assertEquals(18000L, parsed.items[1].unitPrice)
        assertEquals(27000L, parsed.items[1].amount)

        // 3. Multi-line product description
        assertEquals("Kopi Susu Gula Aren Less Sugar", parsed.items[2].name)
        assertEquals(22000L, parsed.items[2].amount)

        // 4. Derived amount candidate without printed line total
        assertEquals("Susu UHT 1L", parsed.items[3].name)
        assertEquals(2000L, parsed.items[3].quantityMilli)
        assertEquals("pack", parsed.items[3].unit)
        assertEquals(18000L, parsed.items[3].unitPrice)
        assertNull(parsed.items[3].amount)
        assertEquals(36000L, parsed.items[3].derivedAmount)

        // 5. Explicit zero-price item
        assertEquals("KANTONG PLASTIK", parsed.items[4].name)
        assertEquals(0L, parsed.items[4].amount)

        // 6. Incomplete item line requiring manual review (never dropped, never given fake price)
        assertEquals("SNACK TANPA HARGA", parsed.items[5].name)
        assertNull(parsed.items[5].amount)
        assertNull(parsed.items[5].derivedAmount)
    }

    @Test
    fun syntheticHarviesCoffeeRegressionVariants() {
        // Variant A: Full synthetic Harvies Coffee receipt (2-line space columns)
        val full = """
            HARVIES COFFEE
            01-12-2026
            Double Choco
            2 7.000 14.000
            TOTAL 14.000
        """.trimIndent()
        val fullParsed = ReceiptLogic.parse(full)
        assertEquals("HARVIES COFFEE", fullParsed.merchant)
        assertEquals("2026-12-01", fullParsed.date)
        assertEquals(14000L, fullParsed.total)
        assertEquals(1, fullParsed.items.size)
        assertEquals("Double Choco", fullParsed.items[0].name)
        assertEquals(2000L, fullParsed.items[0].quantityMilli)
        assertEquals(7000L, fullParsed.items[0].unitPrice)
        assertEquals(14000L, fullParsed.items[0].amount)

        // Variant B: Cropped total at bottom with missing printed line total (only 2 x 7.000)
        val cropped = """
            HARVIES COFFEE
            01-12-2026
            Double Choco
            2 x 7.000
        """.trimIndent()
        val croppedParsed = ReceiptLogic.parse(cropped)
        assertEquals("HARVIES COFFEE", croppedParsed.merchant)
        assertEquals("2026-12-01", croppedParsed.date)
        assertNull(croppedParsed.total)
        assertEquals(1, croppedParsed.items.size)
        assertEquals("Double Choco", croppedParsed.items[0].name)
        assertEquals(2000L, croppedParsed.items[0].quantityMilli)
        assertEquals(7000L, croppedParsed.items[0].unitPrice)
        assertNull(croppedParsed.items[0].amount)
        assertEquals(14000L, croppedParsed.items[0].derivedAmount)

        // Variant C: Actual on-device ML Kit text captured from partial photo IMG_9823.JPG
        // (cropped top merchant header, two-column metadata, "2x @7.000", and cropped right-edge totals)
        val realMlKitPartial = """
            Tangga|: 01-12-2026 20: 49
            Jam Masuk : 01-12-2026 20: 49
            No Meja:Quick Service
            Mode
            :DINE IN
            Kasir
            CLKO1202612010236
            2 item
            :Shift Afternoon
            Double Choco
            2x @7.000
            Subtotal:
            rand Total :
            QRIS BSN :
            Thank You -
            14.00
            14.00
            14.0
            14.00
        """.trimIndent()
        val partialParsed = ReceiptLogic.parse(realMlKitPartial)
        assertEquals("", partialParsed.merchant)
        assertTrue(partialParsed.merchantUncertain)
        assertEquals("2026-12-01", partialParsed.date)
        assertNull(partialParsed.total)
        assertEquals(1, partialParsed.items.size)
        assertEquals("Double Choco", partialParsed.items[0].name)
        assertEquals(2000L, partialParsed.items[0].quantityMilli)
        assertEquals(7000L, partialParsed.items[0].unitPrice)
        assertNull(partialParsed.items[0].amount)
        assertEquals(14000L, partialParsed.items[0].derivedAmount)

        // Split-line OCR artifact ("Tangga|" on its own line followed by ":01-12-2026 20:49")
        val splitDateArtifact = """
            Tangga|
            Jam Masuk : 01-12-2026 20:49
            No Meja:Quick Service
            Mode
            Kasir
            CLKO1202612010236
            :01-12-2026 20:49
            2 item
            : DINE IN
            :Shift Afternoon
            Double Choco
            2X @7.000
            Subtotal:
            Grand Total :
            QRIS BSN :
            Thank You -
            14. 00
            14.00
        """.trimIndent()
        val splitParsed = ReceiptLogic.parse(splitDateArtifact)
        assertEquals("", splitParsed.merchant)
        assertTrue(splitParsed.merchantUncertain)
        assertEquals("2026-12-01", splitParsed.date)
        assertNull(splitParsed.total)
        assertEquals(1, splitParsed.items.size)
        assertEquals("Double Choco", splitParsed.items[0].name)
        assertEquals(14000L, splitParsed.items[0].derivedAmount)
    }

    @Test
    fun twoColumnPosMetadataAndAtPriceSyntax() {
        val raw = """
            KEDAI KOPI SENJA
            Mode
            :TAKE AWAY
            Kasir
            :Andi
            2 item
            Kopi Tubruk 2 pcs x @12.500 = 25.000
            TOTAL BAYAR 25.000
        """.trimIndent()
        val r = ReceiptLogic.parse(raw)
        assertEquals("KEDAI KOPI SENJA", r.merchant)
        assertEquals(25000L, r.total)
        assertEquals(1, r.items.size)
        assertEquals("Kopi Tubruk", r.items[0].name)
        assertEquals(2000L, r.items[0].quantityMilli)
        assertEquals("pcs", r.items[0].unit)
        assertEquals(12500L, r.items[0].unitPrice)
        assertEquals(25000L, r.items[0].amount)
    }
}
