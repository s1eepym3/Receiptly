package id.receiptly.app.domain

import java.math.BigInteger
import java.util.Locale

object PriceIntelligenceLogic {

    data class ReceiptRecord(
        val id: String,
        val owner: String,
        val merchant: String,
        val date: String,
        val created: Long
    )

    data class ReceiptLineRecord(
        val id: String,
        val owner: String,
        val receiptId: String,
        val name: String,
        val quantityMilli: Long,
        val unit: String,
        val amount: Long,
        val verified: Boolean
    )

    data class Observation(
        val receiptId: String,
        val receiptItemId: String,
        val receiptCreated: Long,
        val date: String,
        val merchant: String,
        val name: String,
        val quantityMilli: Long,
        val unit: String,
        val amount: Long,
        val unitPrice: Long,
        val isZeroPrice: Boolean,
        val normalizedName: String,
        val normalizedUnit: String,
        val sizeTokens: Set<String>,
        val wordTokens: Set<String>
    )

    data class ProductGroupRecord(
        val id: String,
        val owner: String,
        val displayName: String,
        val brand: String,
        val variant: String,
        val packageSize: String,
        val unit: String,
        val updatedAt: Long
    )

    data class ProductAssignmentRecord(
        val id: String,
        val owner: String,
        val groupId: String,
        val receiptId: String,
        val receiptItemId: String
    )

    data class StoreObservation(
        val merchant: String,
        val observation: Observation
    )

    sealed class RadarEntry {
        abstract val latest: Observation
        abstract val entryKey: String

        data class ConfirmedGroup(
            val group: ProductGroupRecord,
            val observations: List<Observation>,
            override val latest: Observation,
            val lowest: Observation,
            val highest: Observation,
            val storeComparisons: List<StoreObservation>
        ) : RadarEntry() {
            override val entryKey: String get() = "group:${group.id}"
            val hasComparableHistory: Boolean get() = observations.size >= 2
            val hasUncertainPriceBasis: Boolean
                get() = group.packageSize.isBlank() &&
                    observations.any { it.sizeTokens.isNotEmpty() } &&
                    observations.any { it.sizeTokens.isEmpty() }
            val canShowComparableStats: Boolean
                get() = hasComparableHistory && !hasUncertainPriceBasis
        }

        data class SingleObservation(
            val observation: Observation
        ) : RadarEntry() {
            override val latest: Observation get() = observation
            override val entryKey: String get() = "obs:${observation.receiptItemId}"
        }
    }

    data class CandidateMatch(
        val observation: Observation,
        val score: Int
    )

    val LATEST_ORDER: Comparator<Observation> = compareByDescending<Observation> { it.date }
        .thenByDescending { it.receiptCreated }
        .thenBy { it.receiptId }
        .thenBy { it.receiptItemId }

    fun compareExactUnitPrices(a: Observation, b: Observation): Int {
        val lhs = BigInteger.valueOf(a.amount).multiply(BigInteger.valueOf(b.quantityMilli))
        val rhs = BigInteger.valueOf(b.amount).multiply(BigInteger.valueOf(a.quantityMilli))
        val ratioCmp = lhs.compareTo(rhs)
        if (ratioCmp != 0) return ratioCmp
        return LATEST_ORDER.compare(a, b)
    }

    fun deriveObservations(
        owner: String,
        receipts: List<ReceiptRecord>,
        itemsByReceipt: Map<String, List<ReceiptLineRecord>>
    ): List<Observation> {
        if (owner.isBlank()) return emptyList()
        val result = mutableListOf<Observation>()
        for (receipt in receipts) {
            if (receipt.owner != owner) continue
            val cleanMerchant = receipt.merchant.trim()
            if (cleanMerchant.isEmpty()) continue
            val validDate = ReceiptLogic.date(receipt.date) ?: continue
            val items = itemsByReceipt[receipt.id].orEmpty()
            for (item in items) {
                if (item.owner != owner || item.receiptId != receipt.id) continue
                if (!item.verified) continue
                val cleanName = item.name.trim()
                val cleanUnit = item.unit.trim()
                if (cleanName.isEmpty() || cleanUnit.isEmpty()) continue
                if (item.quantityMilli !in 1L..ShoppingLogic.MAX_QUANTITY_MILLI) continue
                if (item.amount !in 0L..ReceiptLogic.MAX_MONEY) continue
                val unitPrice = ShoppingLogic.unitPriceFromHistory(item.amount, item.quantityMilli)
                    ?: continue

                result.add(
                    Observation(
                        receiptId = receipt.id,
                        receiptItemId = item.id,
                        receiptCreated = receipt.created,
                        date = validDate,
                        merchant = cleanMerchant,
                        name = cleanName,
                        quantityMilli = item.quantityMilli,
                        unit = cleanUnit,
                        amount = item.amount,
                        unitPrice = unitPrice,
                        isZeroPrice = item.amount == 0L,
                        normalizedName = ReceiptLogic.normalize(cleanName),
                        normalizedUnit = cleanUnit.lowercase(Locale.ROOT),
                        sizeTokens = ReconciliationLogic.extractSizeTokens(cleanName),
                        wordTokens = ReconciliationLogic.extractWordTokens(cleanName)
                    )
                )
            }
        }
        return result.sortedWith(LATEST_ORDER)
    }

    fun buildRadarEntries(
        owner: String,
        observations: List<Observation>,
        groups: List<ProductGroupRecord>,
        assignments: List<ProductAssignmentRecord>
    ): List<RadarEntry> {
        if (owner.isBlank()) return emptyList()
        val obsByItemId = observations.associateBy { it.receiptItemId }
        val groupById = groups.filter { it.owner == owner }.associateBy { it.id }

        val assignedItemToGroup = linkedMapOf<String, String>()
        val itemsByGroup = linkedMapOf<String, MutableList<Observation>>()

        for (assignment in assignments) {
            if (assignment.owner != owner) continue
            val group = groupById[assignment.groupId] ?: continue
            val obs = obsByItemId[assignment.receiptItemId] ?: continue
            if (obs.receiptId != assignment.receiptId) continue
            if (!obs.normalizedUnit.equals(group.unit.trim(), ignoreCase = true)) continue
            if (obs.receiptItemId in assignedItemToGroup) continue
            assignedItemToGroup[obs.receiptItemId] = group.id
            itemsByGroup.getOrPut(group.id) { mutableListOf() }.add(obs)
        }

        val entries = mutableListOf<RadarEntry>()

        for ((groupId, rawGroupObs) in itemsByGroup) {
            val group = groupById[groupId] ?: continue
            val sortedObs = rawGroupObs.sortedWith(LATEST_ORDER)
            if (sortedObs.isEmpty()) continue
            val latest = sortedObs.first()
            val lowest = sortedObs.minWith { a, b -> compareExactUnitPrices(a, b) }
            val highest = sortedObs.maxWith { a, b ->
                val cmp = compareExactUnitPrices(a, b)
                if (cmp != 0) cmp else LATEST_ORDER.compare(b, a)
            }
            val storeMap = linkedMapOf<String, StoreObservation>()
            for (obs in sortedObs) {
                val merchantKey = obs.merchant.trim().lowercase(Locale.ROOT)
                if (merchantKey !in storeMap) {
                    storeMap[merchantKey] = StoreObservation(obs.merchant, obs)
                }
            }
            entries.add(
                RadarEntry.ConfirmedGroup(
                    group = group,
                    observations = sortedObs,
                    latest = latest,
                    lowest = lowest,
                    highest = highest,
                    storeComparisons = storeMap.values.toList()
                )
            )
        }

        for (obs in observations) {
            if (obs.receiptItemId !in assignedItemToGroup) {
                entries.add(RadarEntry.SingleObservation(obs))
            }
        }

        return entries.sortedWith { a, b -> LATEST_ORDER.compare(a.latest, b.latest) }
    }

    private val VARIANT_SYNONYMS: Map<String, String> = mapOf(
        "coklat" to "coklat", "cokelat" to "coklat", "chocolate" to "coklat", "choco" to "coklat",
        "stroberi" to "stroberi", "strawberry" to "stroberi",
        "vanila" to "vanila", "vanilla" to "vanila",
        "plain" to "plain", "tawar" to "plain",
        "original" to "original", "ori" to "original",
        "full cream" to "full cream", "fullcream" to "full cream",
        "low fat" to "low fat", "lowfat" to "low fat", "rendah lemak" to "low fat",
        "skim" to "skim",
        "kopi" to "kopi", "coffee" to "kopi",
        "mocca" to "mocca", "moka" to "mocca",
        "matcha" to "matcha", "green tea" to "matcha", "greentea" to "matcha", "teh hijau" to "matcha",
        "madu" to "madu", "honey" to "madu",
        "melon" to "melon",
        "jeruk" to "jeruk", "orange" to "jeruk",
        "apel" to "apel", "apple" to "apel",
        "anggur" to "anggur", "grape" to "anggur",
        "leci" to "leci", "lychee" to "leci",
        "mangga" to "mangga", "mango" to "mangga",
        "pisang" to "pisang", "banana" to "pisang",
        "taro" to "taro",
        "alpukat" to "alpukat", "avocado" to "alpukat",
        "kelapa" to "kelapa", "coconut" to "kelapa",
        "karamel" to "karamel", "caramel" to "karamel",
        "keju" to "keju", "cheese" to "keju",
        "pandan" to "pandan",
        "blueberry" to "blueberry",
        "lemon" to "lemon",
        "mint" to "mint",
        "pedas" to "pedas", "spicy" to "pedas",
        "extra pedas" to "extra pedas",
        "balado" to "balado",
        "barbeque" to "bbq", "bbq" to "bbq",
        "sapi panggang" to "sapi panggang",
        "ayam bawang" to "ayam bawang",
        "ayam spesial" to "ayam spesial",
        "soto" to "soto",
        "kari" to "kari", "curry" to "kari",
        "rendang" to "rendang",
        "goreng" to "goreng",
        "kuah" to "kuah", "rebus" to "kuah",
        "manis" to "manis",
        "asin" to "asin",
        "gurih" to "gurih",
        "less sugar" to "less sugar",
        "tanpa gula" to "sugar free", "sugar free" to "sugar free", "zero sugar" to "sugar free",
        "gula aren" to "gula aren",
        "refill" to "refill", "isi ulang" to "refill",
        "pouch" to "pouch",
        "botol" to "botol",
        "kaleng" to "kaleng",
        "sachet" to "sachet",
        "tube" to "tube"
    )

    private val KNOWN_BRANDS: Map<String, String> = mapOf(
        "ultra milk" to "ultramilk", "ultramilk" to "ultramilk",
        "frisian flag" to "frisian flag",
        "indomilk" to "indomilk",
        "greenfields" to "greenfields",
        "bear brand" to "bear brand",
        "dancow" to "dancow",
        "milo" to "milo",
        "ovaltine" to "ovaltine",
        "indomie" to "indomie",
        "mie sedaap" to "sedaap", "sedaap" to "sedaap",
        "sarimi" to "sarimi",
        "supermi" to "supermi",
        "bimoli" to "bimoli",
        "tropical" to "tropical",
        "sania" to "sania",
        "filma" to "filma",
        "sunco" to "sunco",
        "fortune" to "fortune",
        "kunci mas" to "kunci mas",
        "abc" to "abc",
        "bango" to "bango",
        "indofood" to "indofood",
        "sasa" to "sasa",
        "royco" to "royco",
        "masako" to "masako",
        "gulaku" to "gulaku",
        "rose brand" to "rose brand",
        "kapal api" to "kapal api",
        "luwak" to "luwak",
        "nescafe" to "nescafe",
        "torabika" to "torabika",
        "good day" to "good day",
        "teh botol" to "teh botol", "sosro" to "sosro",
        "pucuk harum" to "pucuk harum",
        "frestea" to "frestea",
        "ichi ocha" to "ichi ocha",
        "aqua" to "aqua",
        "le minerale" to "le minerale",
        "vit" to "vit",
        "ades" to "ades",
        "cleo" to "cleo",
        "pristine" to "pristine",
        "lifebuoy" to "lifebuoy",
        "lux" to "lux",
        "dove" to "dove",
        "nuvo" to "nuvo",
        "dettol" to "dettol",
        "biore" to "biore",
        "shinzui" to "shinzui",
        "giv" to "giv",
        "rinso" to "rinso",
        "attack" to "attack",
        "daia" to "daia",
        "so klin" to "soklin", "soklin" to "soklin",
        "molto" to "molto",
        "downy" to "downy",
        "sunlight" to "sunlight",
        "mama lemon" to "mama lemon",
        "wipol" to "wipol",
        "vixal" to "vixal",
        "baygon" to "baygon",
        "hit" to "hit",
        "paseo" to "paseo",
        "nice" to "nice",
        "tessa" to "tessa",
        "jolly" to "jolly",
        "livi" to "livi",
        "pepsodent" to "pepsodent",
        "ciptadent" to "ciptadent",
        "closeup" to "closeup",
        "sensodyne" to "sensodyne",
        "pantene" to "pantene",
        "sunsilk" to "sunsilk",
        "clear" to "clear",
        "rejoice" to "rejoice",
        "zinc" to "zinc"
    )

    private val CAP_BRAND_REGEX = Regex("\\bcap\\s+([a-z0-9]+)\\b", RegexOption.IGNORE_CASE)

    private fun extractMappedTokens(text: String, mapping: Map<String, String>): Set<String> {
        val norm = ReceiptLogic.normalize(text)
        if (norm.isBlank()) return emptySet()
        val found = linkedSetOf<String>()
        for ((phrase, canonical) in mapping) {
            val escaped = Regex.escape(phrase).replace("\\ ", "\\s+")
            if (Regex("(?:^|\\s)$escaped(?:\\s|$)").containsMatchIn(norm)) {
                found.add(canonical)
            }
        }
        return found
    }

    fun extractVariantTokens(text: String): Set<String> = extractMappedTokens(text, VARIANT_SYNONYMS)

    fun extractBrandTokens(text: String): Set<String> {
        val found = linkedSetOf<String>()
        found.addAll(extractMappedTokens(text, KNOWN_BRANDS))
        val norm = ReceiptLogic.normalize(text)
        CAP_BRAND_REGEX.findAll(norm).forEach { m ->
            found.add("cap ${m.groupValues[1].lowercase(Locale.ROOT)}")
        }
        return found
    }

    fun validateGroupComparability(
        groupUnit: String,
        groupBrand: String,
        groupVariant: String,
        groupPackageSize: String,
        observations: List<Observation>
    ): String? {
        val cleanUnit = groupUnit.trim()
        if (cleanUnit.isEmpty()) return "Satuan grup wajib diisi."
        if (observations.any { !it.unit.equals(cleanUnit, ignoreCase = true) }) {
            return "Satuan observasi harus sama dengan satuan grup ($cleanUnit)."
        }

        val groupSizeTokens = ReconciliationLogic.extractSizeTokens(groupPackageSize)
        val groupBrands = if (groupBrand.isNotBlank()) {
            extractBrandTokens(groupBrand).ifEmpty { setOf(ReceiptLogic.normalize(groupBrand)) }
        } else emptySet()
        val groupVariants = if (groupVariant.isNotBlank()) {
            extractVariantTokens(groupVariant).ifEmpty { setOf(ReceiptLogic.normalize(groupVariant)) }
        } else emptySet()

        var anchorSizes: Set<String>? = null
        var anchorBrands: Set<String>? = null
        var anchorVariants: Set<String>? = null

        for (obs in observations) {
            if (groupSizeTokens.isNotEmpty() && obs.sizeTokens.isNotEmpty() && obs.sizeTokens != groupSizeTokens) {
                return "Ukuran kemasan observasi (${obs.sizeTokens.joinToString(", ")}) tidak kompatibel dengan grup ($groupPackageSize)."
            }
            if (obs.sizeTokens.isNotEmpty()) {
                val existingSizes = anchorSizes
                if (existingSizes == null) {
                    anchorSizes = obs.sizeTokens
                } else if (existingSizes != obs.sizeTokens) {
                    return "Observasi memiliki ukuran kemasan yang berbeda (${existingSizes.joinToString(", ")} vs ${obs.sizeTokens.joinToString(", ")})."
                }
            }

            val obsBrands = extractBrandTokens(obs.name)
            if (groupBrands.isNotEmpty() && obsBrands.isNotEmpty()) {
                val brandOverlap = obsBrands.any { ob ->
                    groupBrands.any { gb -> gb == ob || gb.contains(ob) || ob.contains(gb) }
                }
                if (!brandOverlap) {
                    return "Merek observasi (${obsBrands.joinToString(", ")}) tidak cocok dengan merek grup ($groupBrand)."
                }
            }
            if (obsBrands.isNotEmpty()) {
                val existingBrands = anchorBrands
                if (existingBrands == null) {
                    anchorBrands = obsBrands
                } else if (existingBrands != obsBrands) {
                    return "Observasi memiliki merek yang berbeda (${existingBrands.joinToString(", ")} vs ${obsBrands.joinToString(", ")})."
                }
            }

            val obsVariants = extractVariantTokens(obs.name)
            if (groupVariants.isNotEmpty() && obsVariants.isNotEmpty()) {
                val variantOverlap = obsVariants.any { ov ->
                    groupVariants.any { gv -> gv == ov || gv.contains(ov) || ov.contains(gv) }
                }
                if (!variantOverlap) {
                    return "Varian observasi (${obsVariants.joinToString(", ")}) tidak cocok dengan varian grup ($groupVariant)."
                }
            }
            if (obsVariants.isNotEmpty()) {
                val existingVariants = anchorVariants
                if (existingVariants == null) {
                    anchorVariants = obsVariants
                } else if (existingVariants != obsVariants) {
                    return "Observasi memiliki varian yang berbeda (${existingVariants.joinToString(", ")} vs ${obsVariants.joinToString(", ")})."
                }
            }
        }
        return null
    }

    fun isRetainedAssignmentValid(
        previousItem: ReceiptLineRecord,
        updatedItem: ReceiptLineRecord,
        receiptMerchant: String,
        receiptDate: String,
        receiptCreated: Long,
        group: ProductGroupRecord,
        otherGroupObservations: List<Observation>
    ): Boolean {
        if (!updatedItem.verified) return false
        if (!updatedItem.unit.trim().equals(previousItem.unit.trim(), ignoreCase = true)) return false
        if (ReceiptLogic.normalize(updatedItem.name) != ReceiptLogic.normalize(previousItem.name)) return false
        if (ReconciliationLogic.extractSizeTokens(updatedItem.name) != ReconciliationLogic.extractSizeTokens(previousItem.name)) return false

        val updatedObs = deriveObservations(
            owner = group.owner,
            receipts = listOf(ReceiptRecord(updatedItem.receiptId, group.owner, receiptMerchant, receiptDate, receiptCreated)),
            itemsByReceipt = mapOf(updatedItem.receiptId to listOf(updatedItem))
        ).firstOrNull() ?: return false

        return validateGroupComparability(
            groupUnit = group.unit,
            groupBrand = group.brand,
            groupVariant = group.variant,
            groupPackageSize = group.packageSize,
            observations = otherGroupObservations + updatedObs
        ) == null
    }

    fun findCandidateObservations(
        anchor: Observation,
        allObservations: List<Observation>,
        assignedItemIds: Set<String>,
        groupContext: ProductGroupRecord? = null,
        existingGroupObservations: List<Observation> = emptyList()
    ): List<CandidateMatch> {
        val candidates = mutableListOf<CandidateMatch>()
        val targetUnit = groupContext?.unit ?: anchor.unit
        val targetBrand = groupContext?.brand.orEmpty()
        val targetVariant = groupContext?.variant.orEmpty()
        val targetPkgSize = groupContext?.packageSize.orEmpty()
        val baseObs = existingGroupObservations.ifEmpty { listOf(anchor) }

        for (obs in allObservations) {
            if (obs.receiptItemId == anchor.receiptItemId) continue
            if (obs.receiptItemId in assignedItemIds) continue
            if (!obs.normalizedUnit.equals(targetUnit.trim(), ignoreCase = true)) continue

            // Different explicit package sizes, brands, or variants are never auto-suggested as comparable
            if (validateGroupComparability(targetUnit, targetBrand, targetVariant, targetPkgSize, baseObs + obs) != null) {
                continue
            }

            val score = when {
                anchor.normalizedName.isNotEmpty() && anchor.normalizedName == obs.normalizedName -> 100
                anchor.wordTokens.isNotEmpty() && obs.wordTokens.isNotEmpty() -> {
                    val intersection = anchor.wordTokens.intersect(obs.wordTokens)
                    if (intersection.isEmpty()) {
                        0
                    } else {
                        val unionSize = anchor.wordTokens.union(obs.wordTokens).size
                        val jaccard = intersection.size.toDouble() / unionSize.toDouble()
                        when {
                            jaccard >= 0.75 -> 85
                            jaccard >= 0.5 -> 70
                            else -> 40
                        }
                    }
                }
                else -> 0
            }

            if (score >= 40) {
                candidates.add(CandidateMatch(obs, score))
            }
        }
        return candidates.sortedWith(
            compareByDescending<CandidateMatch> { it.score }
                .thenComparing { a, b -> LATEST_ORDER.compare(a.observation, b.observation) }
        )
    }
}
