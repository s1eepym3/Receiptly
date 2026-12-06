package id.receiptly.app

import id.receiptly.app.domain.ReceiptLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IndonesianReceiptParserTest {
    @Test
    fun parsesFivePriceFirstItemsAndSeparatesReceiptSummary() {
        // Manually transcribed format. This fixture does not represent ML Kit output.
        val receipt = ReceiptLogic.parse(
            """
            ARIFA MART
            Tgl: 04-12-26 17:53:01
            Gery Snack&Sereal 22gr Keju
            2.500,00 x 1,00 BKS = 2.500,00
            Oishi Sponge 22gr Chocolate
            2.000,00 x 1,00 BKS = 2.000,00
            Lazery Stick 15g Mangga
            2.000,00 x 1,00 PCS = 2.000,00
            Vixal KuatHarum 160ml Green
            5.000,00 x 1,00 BTL = 5.000,00
            Downy 6x22ml FreshBouquet
            6.500,00 x 1,00 RENTE = 6.500,00
            BRS=5 QTY=5,00 18.000,00
            TUNAI=20.000,00
            KEMBALI=2.000,00
            """.trimIndent()
        )
        assertEquals("ARIFA MART", receipt.merchant)
        assertEquals("2026-12-04", receipt.date)
        assertEquals(18000L, receipt.total)
        assertNull(receipt.derivedTotal)
        assertEquals(20000L, receipt.paid)
        assertEquals(2000L, receipt.change)
        assertEquals(
            listOf(
                "Gery Snack&Sereal 22gr Keju",
                "Oishi Sponge 22gr Chocolate",
                "Lazery Stick 15g Mangga",
                "Vixal KuatHarum 160ml Green",
                "Downy 6x22ml FreshBouquet"
            ),
            receipt.items.map { it.name }
        )
        assertEquals(List(5) { 1000L }, receipt.items.map { it.quantityMilli })
        assertEquals(listOf("bks", "bks", "pcs", "btl", "rente"), receipt.items.map { it.unit })
        val prices = listOf(2500L, 2000L, 2000L, 5000L, 6500L)
        assertEquals(prices, receipt.items.map { it.unitPrice })
        assertEquals(prices, receipt.items.map { it.amount })
    }

    @Test
    fun priceFirstAcceptsDecimalQuantityAndCompactOperators() {
        val item = ReceiptLogic.parse("TOKO\nPewangi 6x22ml Rp8.000,00×1,50renteng=12.000,00").items.single()
        assertEquals("Pewangi 6x22ml", item.name)
        assertEquals(1500L, item.quantityMilli)
        assertEquals("renteng", item.unit)
        assertEquals(8000L, item.unitPrice)
        assertEquals(12000L, item.amount)
    }

    @Test
    fun reconstructsWrappedNameAndAdjacentArithmeticFragments() {
        val receipt = ReceiptLogic.parse(
            "TOKO\n04/12/2026\nSabun Cair\nLemon 160ml\n5.000,00\nx 1,00 BTL\n=5.000,00\nBRS = 1 QTY = 1,00\n5.000,00"
        )
        val item = receipt.items.single()
        assertEquals("Sabun Cair Lemon 160ml", item.name)
        assertEquals("Sabun Cair | Lemon 160ml | 5.000,00 | x 1,00 BTL | =5.000,00", item.rawLine)
        assertEquals(1000L, item.quantityMilli)
        assertEquals("btl", item.unit)
        assertEquals(5000L, item.unitPrice)
        assertEquals(5000L, receipt.total)
    }

    @Test
    fun preservesQuantityFirstAndPackageSize() {
        val item = ReceiptLogic.parse("TOKO\nSusu 6x22ml 2 PCS x 2.500=5.000").items.single()
        assertEquals("Susu 6x22ml", item.name)
        assertEquals(2000L, item.quantityMilli)
        assertEquals("pcs", item.unit)
        assertEquals(2500L, item.unitPrice)
        assertEquals(5000L, item.amount)
    }

    @Test
    fun distinguishesDerivedTotalFromPrintedAmountsAndAdjustments() {
        val raw = "TOKO\nRoti 5.000,00x1,00 BKS=5.000,00\nBRS=1 QTY=1,00\nPPN 500\nDISKON 1.000\nTUNAI 10.000\nKEMBALI 5.500"
        val receipt = ReceiptLogic.parse(raw)
        assertNull(receipt.total)
        assertEquals(4500L, receipt.derivedTotal)
        assertEquals(500L, receipt.taxOrFee)
        assertEquals(1000L, receipt.discount)
        assertEquals(10000L, receipt.paid)
        assertEquals(5500L, receipt.change)
        assertEquals(1, receipt.items.size)
        assertNull(ReceiptLogic.parse(raw.replace("5.500", "5.000")).derivedTotal)
        assertNull(ReceiptLogic.parse(raw.replace("PPN 500", "PPN")).derivedTotal)
    }

    @Test
    fun leavesIncompleteAndConflictingValuesForReview() {
        val incomplete = ReceiptLogic.parse(
            "TOKO\nSusu 5.000,00x1,00 BTL\nBRS=1 QTY=1,00 5.000,00\nTUNAI 10.000\nKEMBALI 5.000"
        )
        val item = incomplete.items.single()
        assertEquals(5000L, item.derivedAmount)
        assertNull(item.amount)
        assertNull(incomplete.total)
        assertNull(incomplete.derivedTotal)

        val conflict = ReceiptLogic.parse(
            "TOKO\nSusu 5.000,00x1,00 BTL=5.000,00\nBRS=1 QTY=1,00 4.000,00\nTUNAI 10.000\nKEMBALI 5.000"
        )
        assertNull(conflict.total)
        assertNull(conflict.derivedTotal)
        assertEquals(5000L, conflict.items.single().amount)
    }
}
