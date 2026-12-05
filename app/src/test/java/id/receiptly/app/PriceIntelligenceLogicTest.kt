package id.receiptly.app

import id.receiptly.app.domain.PriceIntelligenceLogic
import id.receiptly.app.domain.PriceIntelligenceLogic.ProductAssignmentRecord
import id.receiptly.app.domain.PriceIntelligenceLogic.ProductGroupRecord
import id.receiptly.app.domain.PriceIntelligenceLogic.RadarEntry
import id.receiptly.app.domain.PriceIntelligenceLogic.ReceiptLineRecord
import id.receiptly.app.domain.PriceIntelligenceLogic.ReceiptRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PriceIntelligenceLogicTest {

    @Test
    fun excludesUnverifiedAndInvalidLinesWhileRetainingExplicitZeroPrice() {
        val receipts = listOf(
            ReceiptRecord("r1", "u1", "Toko A", "2026-12-01", 100L)
        )
        val items = mapOf(
            "r1" to listOf(
                ReceiptLineRecord("i1", "u1", "r1", "Sample Gratis", 1000L, "pcs", 0L, verified = true),
                ReceiptLineRecord("i2", "u1", "r1", "Belum Verifikasi", 1000L, "pcs", 10000L, verified = false),
                ReceiptLineRecord("i3", "u1", "r1", "Qty Nol", 0L, "pcs", 10000L, verified = true),
                ReceiptLineRecord("i4", "u1", "r1", "   ", 1000L, "pcs", 10000L, verified = true),
                ReceiptLineRecord("i5", "u1", "r1", "Unit Kosong", 1000L, "", 10000L, verified = true),
                ReceiptLineRecord("i6", "u1", "r1", "Nominal Negatif", 1000L, "pcs", -500L, verified = true)
            )
        )
        val obs = PriceIntelligenceLogic.deriveObservations("u1", receipts, items)
        assertEquals(1, obs.size)
        assertEquals("i1", obs[0].receiptItemId)
        assertEquals(0L, obs[0].unitPrice)
        assertTrue(obs[0].isZeroPrice)
    }

    @Test
    fun deterministicLatestOrderingAcrossSameDateCreatedAndTieBreakers() {
        val receipts = listOf(
            ReceiptRecord("r-b", "u1", "Toko B", "2026-12-05", 500L),
            ReceiptRecord("r-a", "u1", "Toko A", "2026-12-05", 500L),
            ReceiptRecord("r-newer", "u1", "Toko C", "2026-12-05", 900L),
            ReceiptRecord("r-old", "u1", "Toko D", "2026-12-01", 9999L)
        )
        val items = mapOf(
            "r-b" to listOf(ReceiptLineRecord("ib", "u1", "r-b", "Gula", 1000L, "kg", 15000L, true)),
            "r-a" to listOf(
                ReceiptLineRecord("ia2", "u1", "r-a", "Gula", 1000L, "kg", 16000L, true),
                ReceiptLineRecord("ia1", "u1", "r-a", "Gula", 1000L, "kg", 17000L, true)
            ),
            "r-newer" to listOf(ReceiptLineRecord("ic", "u1", "r-newer", "Gula", 1000L, "kg", 18000L, true)),
            "r-old" to listOf(ReceiptLineRecord("id", "u1", "r-old", "Gula", 1000L, "kg", 14000L, true))
        )

        val obs = PriceIntelligenceLogic.deriveObservations("u1", receipts, items)
        assertEquals(listOf("ic", "ia1", "ia2", "ib", "id"), obs.map { it.receiptItemId })
    }

    @Test
    fun exactRatioUnitPriceComparisonResolvesRoundedTies() {
        val receipts = listOf(
            ReceiptRecord("r1", "u1", "Toko A", "2026-12-01", 100L),
            ReceiptRecord("r2", "u1", "Toko B", "2026-12-02", 200L)
        )
        // 10000 / 3 = 3333.333... (display 3333)
        // 6667 / 2 = 3333.5 (display 3334)
        // Now test 10000/3 (3333.33) vs 3333/1 (3333.00) -> both round/floor near 3333, exact ratio differs!
        val items = mapOf(
            "r1" to listOf(ReceiptLineRecord("i1", "u1", "r1", "Sabun", 3000L, "pcs", 10000L, true)),
            "r2" to listOf(ReceiptLineRecord("i2", "u1", "r2", "Sabun", 1000L, "pcs", 3333L, true))
        )
        val obs = PriceIntelligenceLogic.deriveObservations("u1", receipts, items)
        assertEquals(3333L, obs[0].unitPrice)
        assertEquals(3333L, obs[1].unitPrice)
        assertTrue(PriceIntelligenceLogic.compareExactUnitPrices(obs[0], obs[1]) < 0) // i2 (3333/1) < i1 (10000/3)

        val grp = ProductGroupRecord("g1", "u1", "Sabun", "", "", "", "pcs", 1L)
        val assigns = listOf(
            ProductAssignmentRecord("a1", "u1", "g1", "r1", "i1"),
            ProductAssignmentRecord("a2", "u1", "g1", "r2", "i2")
        )
        val entries = PriceIntelligenceLogic.buildRadarEntries("u1", obs, listOf(grp), assigns)
        assertEquals(1, entries.size)
        val groupEntry = entries[0] as RadarEntry.ConfirmedGroup
        assertEquals("i2", groupEntry.lowest.receiptItemId)
        assertEquals("i1", groupEntry.highest.receiptItemId)
    }

    @Test
    fun unconfirmedItemsRemainSingleObservationsAndNeverAutoMerge() {
        val receipts = listOf(
            ReceiptRecord("r1", "u1", "Toko A", "2026-12-01", 100L),
            ReceiptRecord("r2", "u1", "Toko B", "2026-12-02", 200L)
        )
        val items = mapOf(
            "r1" to listOf(ReceiptLineRecord("i1", "u1", "r1", "Beras Pandan 5kg", 1000L, "sak", 70000L, true)),
            "r2" to listOf(ReceiptLineRecord("i2", "u1", "r2", "Beras Pandan 5kg", 1000L, "sak", 72000L, true))
        )
        val obs = PriceIntelligenceLogic.deriveObservations("u1", receipts, items)
        val entries = PriceIntelligenceLogic.buildRadarEntries("u1", obs, emptyList(), emptyList())
        assertEquals(2, entries.size)
        assertTrue(entries.all { it is RadarEntry.SingleObservation })
        assertTrue(entries.none { it is RadarEntry.ConfirmedGroup })
    }

    @Test
    fun confirmedGroupComputesStoreComparisonAndSingleObsGroupIsMarkedInsufficient() {
        val receipts = listOf(
            ReceiptRecord("r1", "u1", "Indomaret", "2026-12-01", 100L),
            ReceiptRecord("r2", "u1", "Alfamart", "2026-12-03", 200L),
            ReceiptRecord("r3", "u1", "Indomaret", "2026-12-04", 300L)
        )
        val items = mapOf(
            "r1" to listOf(ReceiptLineRecord("i1", "u1", "r1", "Minyak Goreng 2L", 1000L, "btl", 34000L, true)),
            "r2" to listOf(ReceiptLineRecord("i2", "u1", "r2", "Minyak Goreng 2L", 1000L, "btl", 36000L, true)),
            "r3" to listOf(ReceiptLineRecord("i3", "u1", "r3", "Minyak Goreng 2L", 1000L, "btl", 35000L, true))
        )
        val obs = PriceIntelligenceLogic.deriveObservations("u1", receipts, items)
        val grp = ProductGroupRecord("g1", "u1", "Minyak Goreng", "Bimoli", "", "2L", "btl", 500L)
        val assigns = listOf(
            ProductAssignmentRecord("a1", "u1", "g1", "r1", "i1"),
            ProductAssignmentRecord("a2", "u1", "g1", "r2", "i2"),
            ProductAssignmentRecord("a3", "u1", "g1", "r3", "i3")
        )
        val entries = PriceIntelligenceLogic.buildRadarEntries("u1", obs, listOf(grp), assigns)
        assertEquals(1, entries.size)
        val g = entries[0] as RadarEntry.ConfirmedGroup
        assertTrue(g.hasComparableHistory)
        assertEquals("i3", g.latest.receiptItemId)
        assertEquals("i1", g.lowest.receiptItemId)
        assertEquals("i2", g.highest.receiptItemId)
        // Store comparison keeps latest per merchant: Indomaret -> i3 (35000), Alfamart -> i2 (36000)
        assertEquals(2, g.storeComparisons.size)
        assertEquals(35000L, g.storeComparisons.first { it.merchant == "Indomaret" }.observation.unitPrice)

        // Single observation in confirmed group -> hasComparableHistory == false
        val singleGroupEntries = PriceIntelligenceLogic.buildRadarEntries(
            "u1", obs, listOf(grp), listOf(ProductAssignmentRecord("a1", "u1", "g1", "r1", "i1"))
        )
        val sg = singleGroupEntries.first { it is RadarEntry.ConfirmedGroup } as RadarEntry.ConfirmedGroup
        assertFalse(sg.hasComparableHistory)
    }

    @Test
    fun conservativeCandidatesExcludeDifferentUnitsConflictingSizesAndAssignedItems() {
        val receipts = listOf(
            ReceiptRecord("r1", "u1", "Toko A", "2026-12-01", 100L),
            ReceiptRecord("r2", "u1", "Toko B", "2026-12-02", 200L),
            ReceiptRecord("r3", "u1", "Toko C", "2026-12-03", 300L),
            ReceiptRecord("r4", "u1", "Toko D", "2026-12-04", 400L)
        )
        val items = mapOf(
            "r1" to listOf(ReceiptLineRecord("anchor", "u1", "r1", "Susu UHT 1L", 1000L, "kotak", 18000L, true)),
            "r2" to listOf(ReceiptLineRecord("match", "u1", "r2", "Susu UHT Coklat 1L", 1000L, "kotak", 19000L, true)),
            "r3" to listOf(ReceiptLineRecord("diffSize", "u1", "r3", "Susu UHT 250ml", 1000L, "kotak", 6000L, true)),
            "r4" to listOf(ReceiptLineRecord("diffUnit", "u1", "r4", "Susu UHT 1L", 1000L, "btl", 18000L, true))
        )
        val obs = PriceIntelligenceLogic.deriveObservations("u1", receipts, items)
        val anchor = obs.first { it.receiptItemId == "anchor" }

        val candidates = PriceIntelligenceLogic.findCandidateObservations(anchor, obs, setOf("anchor"))
        assertEquals(listOf("match"), candidates.map { it.observation.receiptItemId })

        val noneWhenAssigned = PriceIntelligenceLogic.findCandidateObservations(anchor, obs, setOf("anchor", "match"))
        assertTrue(noneWhenAssigned.isEmpty())
    }

    @Test
    fun searchAndFiltersWorkAcrossGroupsAndSingleObservations() {
        val receipts = listOf(
            ReceiptRecord("r1", "u1", "Toko Pagi", "2026-12-01", 100L),
            ReceiptRecord("r2", "u1", "Toko Sore", "2026-12-02", 200L),
            ReceiptRecord("r3", "u1", "Pasar Baru", "2026-12-03", 300L)
        )
        val items = mapOf(
            "r1" to listOf(ReceiptLineRecord("i1", "u1", "r1", "Beras Ramos", 2000L, "kg", 30000L, true)),
            "r2" to listOf(ReceiptLineRecord("i2", "u1", "r2", "Beras Ramos", 1000L, "kg", 16000L, true)),
            "r3" to listOf(ReceiptLineRecord("i3", "u1", "r3", "Telur Ayam", 1000L, "kg", 28000L, true))
        )
        val obs = PriceIntelligenceLogic.deriveObservations("u1", receipts, items)
        val grp = ProductGroupRecord("g1", "u1", "Beras Ramos", "Cap Bunga", "", "5kg", "kg", 500L)
        val assigns = listOf(
            ProductAssignmentRecord("a1", "u1", "g1", "r1", "i1"),
            ProductAssignmentRecord("a2", "u1", "g1", "r2", "i2")
        )
        val entries = PriceIntelligenceLogic.buildRadarEntries("u1", obs, listOf(grp), assigns)
        assertEquals(2, entries.size)
        assertEquals(1, entries.count { it is RadarEntry.ConfirmedGroup })
        assertEquals(1, entries.count { it is RadarEntry.SingleObservation })
        assertTrue(entries.any { it is RadarEntry.ConfirmedGroup && it.group.brand.contains("Bunga", true) })
    }

    @Test
    fun comparabilityRejectsSameUnitWithConflictingPackageSizesBrandsOrVariants() {
        val receipts = listOf(
            ReceiptRecord("r1", "u1", "Toko A", "2026-12-01", 100L),
            ReceiptRecord("r2", "u1", "Toko B", "2026-12-02", 200L),
            ReceiptRecord("r3", "u1", "Toko C", "2026-12-03", 300L),
            ReceiptRecord("r4", "u1", "Toko D", "2026-12-04", 400L),
            ReceiptRecord("r5", "u1", "Toko E", "2026-12-05", 500L),
            ReceiptRecord("r6", "u1", "Toko F", "2026-12-06", 600L)
        )
        val items = mapOf(
            "r1" to listOf(ReceiptLineRecord("s1", "u1", "r1", "Susu UHT Coklat 1L", 1000L, "btl", 18000L, true)),
            "r2" to listOf(ReceiptLineRecord("s2", "u1", "r2", "Susu UHT Coklat 250ml", 1000L, "btl", 6000L, true)),
            "r3" to listOf(ReceiptLineRecord("s3", "u1", "r3", "Susu UHT Stroberi 1L", 1000L, "btl", 18500L, true)),
            "r4" to listOf(ReceiptLineRecord("m1", "u1", "r4", "Minyak Goreng Bimoli 2L", 1000L, "btl", 34000L, true)),
            "r5" to listOf(ReceiptLineRecord("m2", "u1", "r5", "Minyak Goreng Tropical 2L", 1000L, "btl", 35000L, true)),
            "r6" to listOf(ReceiptLineRecord("m3", "u1", "r6", "Minyak Goreng 2L", 1000L, "btl", 33000L, true))
        )
        val obs = PriceIntelligenceLogic.deriveObservations("u1", receipts, items).associateBy { it.receiptItemId }

        // Same unit ("btl"), different explicit package sizes -> rejected
        assertTrue(
            PriceIntelligenceLogic.validateGroupComparability(
                "btl", "", "", "", listOf(obs["s1"]!!, obs["s2"]!!)
            ) != null
        )
        // Same unit + same size ("1l"), conflicting variants ("coklat" vs "stroberi") -> rejected
        assertTrue(
            PriceIntelligenceLogic.validateGroupComparability(
                "btl", "", "", "1L", listOf(obs["s1"]!!, obs["s3"]!!)
            ) != null
        )
        // Same unit + same size ("2l"), conflicting brands ("bimoli" vs "tropical") -> rejected
        assertTrue(
            PriceIntelligenceLogic.validateGroupComparability(
                "btl", "", "", "2L", listOf(obs["m1"]!!, obs["m2"]!!)
            ) != null
        )
        // Missing brand on line ("Minyak Goreng 2L") is NOT invented -> compatible with Bimoli group
        assertEquals(
            null,
            PriceIntelligenceLogic.validateGroupComparability(
                "btl", "Bimoli", "", "2L", listOf(obs["m1"]!!, obs["m3"]!!)
            )
        )
        // Group metadata conflict (setting packageSize = 500ml for 1L observation) -> rejected
        assertTrue(
            PriceIntelligenceLogic.validateGroupComparability(
                "btl", "", "", "500ml", listOf(obs["s1"]!!)
            ) != null
        )
    }

    @Test
    fun uncertainPriceBasisSuppressesComparableStatsFlag() {
        val receipts = listOf(
            ReceiptRecord("r1", "u1", "Toko A", "2026-12-01", 100L),
            ReceiptRecord("r2", "u1", "Toko B", "2026-12-02", 200L)
        )
        val items = mapOf(
            "r1" to listOf(ReceiptLineRecord("i1", "u1", "r1", "Susu UHT 1L", 1000L, "kotak", 18000L, true)),
            "r2" to listOf(ReceiptLineRecord("i2", "u1", "r2", "Susu UHT", 1000L, "kotak", 7000L, true))
        )
        val obs = PriceIntelligenceLogic.deriveObservations("u1", receipts, items)
        val assigns = listOf(
            ProductAssignmentRecord("a1", "u1", "g1", "r1", "i1"),
            ProductAssignmentRecord("a2", "u1", "g1", "r2", "i2")
        )

        val unconfirmedSizeGroup = ProductGroupRecord("g1", "u1", "Susu UHT", "", "", "", "kotak", 1L)
        val uncertainEntry = PriceIntelligenceLogic.buildRadarEntries(
            "u1", obs, listOf(unconfirmedSizeGroup), assigns
        ).first() as RadarEntry.ConfirmedGroup
        assertTrue(uncertainEntry.hasUncertainPriceBasis)
        assertFalse(uncertainEntry.canShowComparableStats)

        val confirmedSizeGroup = unconfirmedSizeGroup.copy(packageSize = "1L")
        val certainEntry = PriceIntelligenceLogic.buildRadarEntries(
            "u1", obs, listOf(confirmedSizeGroup), assigns
        ).first() as RadarEntry.ConfirmedGroup
        assertFalse(certainEntry.hasUncertainPriceBasis)
        assertTrue(certainEntry.canShowComparableStats)
    }
}
