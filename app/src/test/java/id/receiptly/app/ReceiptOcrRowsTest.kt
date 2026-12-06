package id.receiptly.app

import id.receiptly.app.domain.ReceiptLogic
import id.receiptly.app.domain.ReceiptOcrRows
import id.receiptly.app.domain.ReceiptOcrRows.Fragment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReceiptOcrRowsTest {
    @Test
    fun reconstructsSeparatedMlKitColumnsFromSanitizedReceipt() {
        // ML Kit line order and rounded positions from the gallery scan.
        // The fixture omits contact information, identifiers and footer text.
        val fragments = listOf(
            Fragment("ARIFA MART", 41.0, 240.0, 238.00, 44.0, -0.0603),
            Fragment("Pel. : UMUM/CASH", 43.5, 366.5, 638.00, 47.0, 0.0093),
            Fragment("Gery Snack&Sereal 22gr Keju", 35.5, 582.5, 741.50, 44.0, 0.0091),
            Fragment("2.500,00", 34.0, 212.0, 789.00, 46.0, 0.0000),
            Fragment("0ishi Sponge 22gr Chocolate", 52.0, 580.0, 842.00, 52.0, 0.0000),
            Fragment("2.000,00", 31.0, 219.0, 890.50, 49.0, -0.0426),
            Fragment("x1,00 BKS =", 372.0, 692.0, 794.00, 40.0, 0.0000),
            Fragment("6.500,00", 35.0, 211.0, 1194.50, 45.0, -0.0682),
            Fragment("X 1,00", 370.0, 488.0, 889.00, 38.0, 0.0000),
            Fragment("Lazery Stick 15g Mangga", 34.0, 504.0, 940.00, 43.0, -0.0234),
            Fragment("2.000,00", 32.0, 210.0, 995.00, 42.0, 0.0000),
            Fragment("x 1,00", 372.0, 488.0, 983.00, 38.0, 0.0000),
            Fragment("Vixal KuatHarum 160m1 Green", 43.5, 584.5, 1035.00, 43.0, -0.0425),
            Fragment("X 1,00", 377.5, 486.5, 1075.00, 41.0, -0.0459),
            Fragment("5.000,00", 37.0, 209.0, 1094.50, 45.0, -0.0465),
            Fragment("Downy 6x22m1 FreshBouquet", 35.5, 543.5, 1131.50, 42.0, -0.0768),
            Fragment("Kembali", 42.5, 189.5, 1447.00, 41.0, -0.1429),
            Fragment("BKS =", 582.5, 695.5, 885.00, 35.0, 0.0265),
            Fragment("BRS=5, QTY=5,00", 49.0, 393.0, 1283.00, 49.0, -0.1017),
            Fragment("Tunai", 44.0, 144.0, 1347.50, 38.0, -0.1300),
            Fragment("PCS =", 586.0, 700.0, 976.00, 34.0, 0.0000),
            Fragment("BTL =", 586.5, 699.5, 1066.00, 41.0, -0.0442),
            Fragment("x 1,00 RENTE=", 378.0, 704.0, 1163.50, 46.0, -0.0521),
            Fragment("04-12-2026", 809.0, 1028.0, 545.00, 42.0, 0.0000),
            Fragment("17:53:01", 854.0, 1020.0, 599.00, 40.0, 0.0000),
            Fragment("2.500,00", 837.5, 1011.5, 802.00, 36.0, 0.0230),
            Fragment("2.000,00", 841.5, 1009.5, 892.00, 39.0, 0.0179),
            Fragment("2.000,00", 843.0, 1010.0, 982.00, 39.0, 0.0419),
            Fragment("5.000,00", 845.0, 1004.0, 1069.50, 39.0, 0.0377),
            Fragment("6.500,00", 844.0, 1005.0, 1159.50, 39.0, 0.0248),
            Fragment("18.000,00", 837.5, 1003.5, 1248.50, 44.0, 0.0181),
            Fragment("20.000,00", 838.0, 1004.0, 1299.00, 42.0, 0.0000),
            Fragment("2.000,00", 866.0, 1020.0, 1397.00, 42.0, 0.0000)
        )
        val raw = fragments.joinToString("\n") { it.text }
        val parsed = ReceiptOcrRows.parse(raw, fragments)
        assertEquals("ARIFA MART", parsed.merchant)
        assertEquals("2026-12-04", parsed.date)
        assertEquals(18000L, parsed.total)
        assertNull(parsed.derivedTotal)
        assertEquals(20000L, parsed.paid)
        assertEquals(2000L, parsed.change)
        assertEquals(
            listOf(
                "Gery Snack&Sereal 22gr Keju",
                "0ishi Sponge 22gr Chocolate",
                "Lazery Stick 15g Mangga",
                "Vixal KuatHarum 160m1 Green",
                "Downy 6x22m1 FreshBouquet"
            ),
            parsed.items.map { it.name }
        )
        assertEquals(List(5) { 1000L }, parsed.items.map { it.quantityMilli })
        assertEquals(listOf("bks", "bks", "pcs", "btl", "rente"), parsed.items.map { it.unit })
        val prices = listOf(2500L, 2000L, 2000L, 5000L, 6500L)
        assertEquals(prices, parsed.items.map { it.unitPrice })
        assertEquals(prices, parsed.items.map { it.amount })
    }

    @Test
    fun ambiguousGeometryDoesNotAssociateAnAmountWithEitherRow() {
        val fragments = listOf(
            Fragment("TOKO", 0.0, 90.0, 0.0, 12.0, 0.0),
            Fragment("Produk A", 0.0, 90.0, 20.0, 12.0, 0.0),
            Fragment("Produk B", 0.0, 90.0, 34.0, 12.0, 0.0),
            Fragment("5.000,00 x 1,00 PCS =", 120.0, 280.0, 27.0, 12.0, 0.0),
            Fragment("5.000,00", 300.0, 370.0, 27.0, 12.0, 0.0)
        )
        val raw = fragments.joinToString("\n") { it.text }
        assertEquals(ReceiptLogic.parse(raw), ReceiptOcrRows.parse(raw, fragments))
    }
}
