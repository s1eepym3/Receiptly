package id.receiptly.app.data

import android.content.Context
import androidx.room.Room
import id.receiptly.app.domain.PriceIntelligenceLogic
import id.receiptly.app.domain.ReconciliationLogic
import java.io.File
import java.security.MessageDigest
import java.util.UUID

fun newId() = UUID.randomUUID().toString()

class ReconciliationConflictException(
    val code: ReconciliationLogic.ValidationErrorCode,
    val detail: String = ""
) : IllegalStateException("Reconciliation rejected: $code $detail")

class ProtectedBasketItemException : IllegalStateException("BasketItem has active or stale allocations")

class ProtectedBasketException : IllegalStateException("Basket has protected reconciliation history")

class ProductGroupConflictException(message: String) : IllegalStateException(message)

class Workspace(
    context: Context,
    val owner: String,
    customDb: ReceiptlyDatabase? = null
) {
    private val app = context.applicationContext
    private val key = MessageDigest.getInstance("SHA-256")
        .digest(owner.toByteArray())
        .joinToString("") { "%02x".format(it.toInt() and 255) }

    val db: ReceiptlyDatabase = customDb ?: Room.databaseBuilder(
        app,
        ReceiptlyDatabase::class.java,
        "receiptly-$key.db"
    )
        .addMigrations(ReceiptlyDatabase.MIGRATION_1_2)
        .build()

    val dao: ReceiptlyDao = db.dao()
    val photos = File(app.filesDir, "receipts/$key").apply { mkdirs() }

    data class Data(
        val receipts: List<Receipt>,
        val items: Map<String, List<ReceiptItem>>,
        val baskets: List<Basket>,
        val basketItems: Map<String, List<BasketItem>>,
        val bills: List<Bill>,
        val people: Map<String, List<Person>>,
        val reconciliations: List<Reconciliation>,
        val reconciliationAllocations: List<ReconciliationAllocation>,
        val productGroups: List<ProductGroup>,
        val productAssignments: List<ProductAssignment>
    )

    fun load(): Data {
        val receipts = dao.receipts(owner)
        val baskets = dao.baskets(owner)
        val bills = dao.bills(owner)
        return Data(
            receipts = receipts,
            items = receipts.associate { it.id to dao.receiptItems(owner, it.id) },
            baskets = baskets,
            basketItems = baskets.associate { it.id to dao.basketItems(owner, it.id) },
            bills = bills,
            people = bills.associate { it.id to dao.persons(owner, it.id) },
            reconciliations = dao.reconciliations(owner),
            reconciliationAllocations = dao.reconciliationAllocations(owner),
            productGroups = dao.productGroups(owner),
            productAssignments = dao.productAssignments(owner)
        )
    }

    fun photo(name: String): File? =
        if (name.matches(Regex("[a-f0-9-]{36}\\.jpg"))) File(photos, name).takeIf { it.isFile } else null

    fun saveReceipt(row: Receipt, items: List<ReceiptItem>, temp: File?) {
        require(row.owner == owner && items.all { it.owner == owner && it.receiptId == row.id && it.id.isNotBlank() })
        require(items.distinctBy { it.id }.size == items.size) { "Duplicate receipt item IDs in submission." }
        if (temp == null && row.image.isNotBlank()) {
            require(row.image.matches(Regex("[a-f0-9-]{36}\\.jpg")))
        }
        val old = dao.receipt(owner, row.id)
        val newPhoto = if (temp != null) File(photos, "${newId()}.jpg") else null
        try {
            if (newPhoto != null) {
                temp!!.copyTo(newPhoto)
                row.image = newPhoto.name
            }
            db.runInTransaction {
                if (old == null) {
                    require(dao.receipt(owner, row.id) == null) { "Receipt ID collision." }
                    dao.insertReceipt(row)
                    for (item in items) {
                        require(dao.receiptItemById(item.id) == null) { "Receipt item ID collision." }
                        dao.insertReceiptItem(item)
                    }
                } else {
                    val existingItems = dao.receiptItems(owner, row.id).associateBy { it.id }
                    for (item in items) {
                        if (item.id !in existingItems) {
                            require(dao.receiptItemById(item.id) == null) {
                                "Submitted item ID belongs to another receipt or owner."
                            }
                        }
                    }

                    val submittedIds = items.mapTo(mutableSetOf()) { it.id }
                    val newFingerprint = ReconciliationLogic.computeReceiptFingerprint(
                        ReconciliationLogic.ReceiptSource(
                            id = row.id,
                            owner = row.owner,
                            merchant = row.merchant,
                            date = row.date,
                            total = row.total,
                            created = row.created
                        ),
                        items.map {
                            ReconciliationLogic.ReceiptLineSource(
                                id = it.id,
                                receiptId = it.receiptId,
                                name = it.name,
                                quantityMilli = it.quantityMilli,
                                unit = it.unit,
                                amount = it.amount,
                                verified = it.verified
                            )
                        }
                    )
                    val activeRec = dao.activeReconciliationForReceipt(owner, row.id)
                    if (activeRec != null && activeRec.status == ReconciliationLogic.STATUS_ACTIVE) {
                        val referencedLineMissing = dao.allocationsForReconciliation(owner, activeRec.id)
                            .any { it.receiptItemId !in submittedIds }
                        if (activeRec.sourceRevision != newFingerprint || referencedLineMissing) {
                            activeRec.status = ReconciliationLogic.STATUS_STALE
                            activeRec.sourceState = ReconciliationLogic.SOURCE_MODIFIED
                            activeRec.updatedAt = System.currentTimeMillis()
                            dao.updateReconciliation(activeRec)
                        }
                    }
                    dao.updateReceipt(row)
                    val touchedGroupIds = mutableSetOf<String>()

                    existingItems.values
                        .filter { it.id !in submittedIds }
                        .forEach { removed ->
                            dao.assignmentForReceiptItem(owner, removed.id)?.let {
                                touchedGroupIds.add(it.groupId)
                            }
                            dao.deleteReceiptItem(owner, removed.id)
                        }

                    val allObsCache by lazy {
                        val receipts = dao.receipts(owner)
                        val itemsByReceipt = receipts.associate { it.id to dao.receiptItems(owner, it.id) }
                        PriceIntelligenceLogic.deriveObservations(
                            owner = owner,
                            receipts = receipts.map {
                                PriceIntelligenceLogic.ReceiptRecord(it.id, it.owner, it.merchant, it.date, it.created)
                            },
                            itemsByReceipt = itemsByReceipt.mapValues { entry ->
                                entry.value.map {
                                    PriceIntelligenceLogic.ReceiptLineRecord(
                                        it.id, it.owner, it.receiptId, it.name, it.quantityMilli, it.unit, it.amount, it.verified
                                    )
                                }
                            }
                        ).associateBy { it.receiptItemId }
                    }

                    for (item in items) {
                        val previous = existingItems[item.id]
                        if (previous == null) {
                            dao.insertReceiptItem(item)
                        } else {
                            val existingAssign = dao.assignmentForReceiptItem(owner, item.id)
                            dao.updateReceiptItem(item)
                            if (existingAssign != null) {
                                val group = dao.productGroup(owner, existingAssign.groupId)
                                if (group == null) {
                                    dao.deleteProductAssignment(owner, existingAssign.id)
                                } else {
                                    val otherObs = dao.assignmentsForGroup(owner, group.id)
                                        .filter { it.receiptItemId != item.id }
                                        .mapNotNull { allObsCache[it.receiptItemId] }
                                    val valid = PriceIntelligenceLogic.isRetainedAssignmentValid(
                                        previousItem = PriceIntelligenceLogic.ReceiptLineRecord(
                                            previous.id, previous.owner, previous.receiptId,
                                            previous.name, previous.quantityMilli, previous.unit,
                                            previous.amount, previous.verified
                                        ),
                                        updatedItem = PriceIntelligenceLogic.ReceiptLineRecord(
                                            item.id, item.owner, item.receiptId,
                                            item.name, item.quantityMilli, item.unit,
                                            item.amount, item.verified
                                        ),
                                        receiptMerchant = row.merchant,
                                        receiptDate = row.date,
                                        receiptCreated = row.created,
                                        group = PriceIntelligenceLogic.ProductGroupRecord(
                                            group.id, group.owner, group.displayName,
                                            group.brand, group.variant, group.packageSize,
                                            group.unit, group.updatedAt
                                        ),
                                        otherGroupObservations = otherObs
                                    )
                                    if (!valid) {
                                        dao.deleteProductAssignment(owner, existingAssign.id)
                                        touchedGroupIds.add(group.id)
                                    }
                                }
                            }
                        }
                    }

                    for (groupId in touchedGroupIds) {
                        if (dao.assignmentsForGroup(owner, groupId).isEmpty()) {
                            dao.deleteProductGroup(owner, groupId)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            newPhoto?.delete()
            throw e
        }
        if (old != null && old.image.isNotBlank() && old.image != row.image) {
            photo(old.image)?.delete()
        }
        temp?.delete()
    }

    fun deleteReceipt(id: String) {
        var deletedImage = ""
        db.runInTransaction {
            val old = dao.receipt(owner, id) ?: return@runInTransaction
            deletedImage = old.image
            val linkedRec = dao.activeReconciliationForReceipt(owner, id)
            if (linkedRec != null) {
                linkedRec.status = ReconciliationLogic.STATUS_STALE
                linkedRec.sourceState = ReconciliationLogic.SOURCE_DELETED
                linkedRec.updatedAt = System.currentTimeMillis()
                dao.updateReconciliation(linkedRec)
            }
            dao.deleteReceipt(owner, id)
        }
        if (deletedImage.isNotBlank()) {
            photo(deletedImage)?.delete()
        }
    }

    fun saveBill(b: Bill, persons: List<Person>) {
        require(b.owner == owner && persons.all { it.owner == owner && it.billId == b.id } && persons.sumOf { it.amount } == b.total)
        db.runInTransaction {
            dao.insertBill(b)
            persons.forEach(dao::insertPerson)
        }
    }

    fun confirmReconciliation(
        basketId: String,
        receiptId: String,
        expectedSourceRevision: String,
        expectedPlanRevision: String,
        decisions: List<ReconciliationLogic.LineDecisionInput>
    ): Reconciliation {
        var created: Reconciliation? = null
        db.runInTransaction {
            val basket = dao.basket(owner, basketId)
                ?: throw ReconciliationConflictException(ReconciliationLogic.ValidationErrorCode.OWNER_MISMATCH, basketId)
            val receipt = dao.receipt(owner, receiptId)
                ?: throw ReconciliationConflictException(ReconciliationLogic.ValidationErrorCode.STALE_SOURCE_REVISION, receiptId)
            if (basket.owner != owner || receipt.owner != owner) {
                throw ReconciliationConflictException(ReconciliationLogic.ValidationErrorCode.OWNER_MISMATCH)
            }

            val allBaskets = dao.baskets(owner)
            val reservedReceipts = mutableSetOf<String>()
            var otherMalformedLegacy = false
            allBaskets.forEach { b ->
                val legacy = ReconciliationLogic.parseLegacyMatches(b.matches)
                reservedReceipts.addAll(legacy.reservedReceiptIds)
                if (b.id != basket.id && legacy.isMalformed) {
                    otherMalformedLegacy = true
                }
            }
            val allOwnerRecs = dao.reconciliations(owner)
            allOwnerRecs.filter {
                it.status == ReconciliationLogic.STATUS_ACTIVE || it.status == ReconciliationLogic.STATUS_STALE
            }.forEach { reservedReceipts.add(it.receiptId) }

            val activeLineIds = dao.reconciliationAllocations(owner)
                .mapNotNull { it.activeLineKey }
                .toSet()

            val receiptItems = dao.receiptItems(owner, receipt.id)
            val basketItems = dao.basketItems(owner, basket.id)
            val basketRecs = allOwnerRecs.filter { it.basketId == basket.id }
            val basketAllocs = dao.allocationsForBasket(owner, basket.id)

            val result = ReconciliationLogic.buildValidatedReconciliationPlan(
                owner = owner,
                basketId = basket.id,
                basketArchived = basket.archived,
                legacyInfo = ReconciliationLogic.parseLegacyMatches(basket.matches),
                receipt = ReconciliationLogic.ReceiptSource(
                    id = receipt.id,
                    owner = receipt.owner,
                    merchant = receipt.merchant,
                    date = receipt.date,
                    total = receipt.total,
                    created = receipt.created
                ),
                receiptItems = receiptItems.map {
                    ReconciliationLogic.ReceiptLineSource(
                        id = it.id,
                        receiptId = it.receiptId,
                        name = it.name,
                        quantityMilli = it.quantityMilli,
                        unit = it.unit,
                        amount = it.amount,
                        verified = it.verified
                    )
                },
                plannedItems = basketItems.map {
                    ReconciliationLogic.PlannedItemSource(
                        id = it.id,
                        basketId = it.basketId,
                        name = it.name,
                        quantityMilli = it.quantityMilli,
                        unit = it.unit,
                        estimateUnitPrice = it.estimate,
                        estimateSource = it.source,
                        checked = it.checked
                    )
                },
                existingReconciliations = basketRecs.map { it.toDomain() },
                existingAllocations = basketAllocs.map { it.toDomain() },
                reservedReceiptIds = reservedReceipts,
                activeLineIds = activeLineIds,
                expectedSourceRevision = expectedSourceRevision,
                expectedPlanRevision = expectedPlanRevision,
                decisions = decisions,
                hasUncertainLegacyReservations = otherMalformedLegacy
            )

            when (result) {
                is ReconciliationLogic.ValidationResult.Invalid -> {
                    throw ReconciliationConflictException(result.code, result.detail)
                }
                is ReconciliationLogic.ValidationResult.Valid -> {
                    val plan = result.plan
                    val now = System.currentTimeMillis()
                    val recId = newId()
                    val rec = Reconciliation().apply {
                        id = recId
                        this.owner = this@Workspace.owner
                        this.basketId = basket.id
                        this.receiptId = receipt.id
                        this.activeReceiptKey = receipt.id
                        this.status = ReconciliationLogic.STATUS_ACTIVE
                        this.sourceState = ReconciliationLogic.SOURCE_CURRENT
                        this.sourceRevision = plan.sourceRevision
                        this.merchantSnapshot = receipt.merchant
                        this.receiptDateSnapshot = receipt.date
                        this.receiptTotalSnapshot = receipt.total
                        this.matchedCount = plan.matchedCount
                        this.matchedActualTotal = plan.matchedActualTotal
                        this.additionalActualTotal = plan.additionalActualTotal
                        this.comparableActualTotal = plan.comparableActualTotal
                        this.comparableEstimateTotal = plan.comparableEstimateTotal
                        this.comparableCount = plan.comparableCount
                        this.excludedLineCount = plan.excludedLines.size
                        this.payload = ReconciliationLogic.buildSnapshotPayloadJson(plan)
                        this.confirmedAt = now
                        this.undoneAt = null
                        this.updatedAt = now
                    }
                    dao.insertReconciliation(rec)
                    plan.allocations.forEach { alloc ->
                        val row = ReconciliationAllocation().apply {
                            id = newId()
                            this.owner = this@Workspace.owner
                            this.reconciliationId = recId
                            this.basketId = basket.id
                            this.basketItemId = alloc.basketItem?.id
                            this.receiptId = receipt.id
                            this.receiptItemId = alloc.receiptItem.id
                            this.activeLineKey = alloc.receiptItem.id
                            this.allocationType = alloc.allocationType
                            this.receiptItemNameSnapshot = alloc.receiptItem.name
                            this.basketItemNameSnapshot = alloc.basketItem?.name.orEmpty()
                            this.unitSnapshot = alloc.receiptItem.unit
                            this.receiptQtyMilliSnapshot = alloc.receiptItem.quantityMilli
                            this.receiptAmountSnapshot = alloc.receiptItem.amount
                            this.matchedQtyMilli = alloc.matchedQtyMilli
                            this.matchedAmount = alloc.matchedAmount
                            this.additionalQtyMilli = alloc.additionalQtyMilli
                            this.additionalAmount = alloc.additionalAmount
                            this.plannedQtyMilliSnapshot = alloc.basketItem?.quantityMilli ?: 0L
                            this.plannedUnitPriceSnapshot = alloc.basketItem?.estimateUnitPrice
                            this.plannedPriceSourceSnapshot = alloc.basketItem?.estimateSource.orEmpty()
                            this.comparableEstimateAmount = alloc.comparableEstimateAmount
                            this.position = alloc.position
                        }
                        dao.insertReconciliationAllocation(row)
                    }
                    created = rec
                }
            }
        }
        return created!!
    }

    fun undoReconciliation(reconciliationId: String) {
        db.runInTransaction {
            val rec = dao.reconciliation(owner, reconciliationId)
                ?: throw IllegalStateException("Rekonsiliasi tidak ditemukan.")
            if (rec.owner != owner) {
                throw ReconciliationConflictException(ReconciliationLogic.ValidationErrorCode.OWNER_MISMATCH)
            }
            if (rec.status == ReconciliationLogic.STATUS_UNDONE) {
                throw IllegalStateException("Rekonsiliasi sudah dibatalkan.")
            }
            val now = System.currentTimeMillis()
            rec.status = ReconciliationLogic.STATUS_UNDONE
            rec.activeReceiptKey = null
            rec.undoneAt = now
            rec.updatedAt = now
            dao.updateReconciliation(rec)

            dao.allocationsForReconciliation(owner, reconciliationId).forEach { alloc ->
                alloc.activeLineKey = null
                dao.updateReconciliationAllocation(alloc)
            }
        }
    }

    fun updateBasketItemSafely(updated: BasketItem) {
        require(updated.owner == owner)
        db.runInTransaction {
            val existing = dao.basketItem(owner, updated.id)
                ?: throw IllegalStateException("Barang tidak ditemukan.")
            val isProtected = dao.countProtectedAllocationsForBasketItem(owner, updated.id) > 0
            if (isProtected) {
                val protectedFieldChanged = existing.name != updated.name ||
                    existing.unit != updated.unit ||
                    existing.quantityMilli != updated.quantityMilli ||
                    existing.estimate != updated.estimate ||
                    existing.source != updated.source
                if (protectedFieldChanged) {
                    throw ProtectedBasketItemException()
                }
            }
            dao.updateBasketItem(updated)
        }
    }

    fun deleteBasketItemSafely(basketItemId: String) {
        db.runInTransaction {
            val existing = dao.basketItem(owner, basketItemId) ?: return@runInTransaction
            if (existing.owner != owner) throw IllegalStateException("Owner mismatch")
            if (dao.countProtectedAllocationsForBasketItem(owner, basketItemId) > 0) {
                throw ProtectedBasketItemException()
            }
            dao.deleteBasketItem(owner, basketItemId)
        }
    }

    fun deleteBasketSafely(basketId: String) {
        db.runInTransaction {
            val basket = dao.basket(owner, basketId) ?: return@runInTransaction
            val hasProtected = dao.countProtectedReconciliationsForBasket(owner, basketId) > 0 ||
                ReconciliationLogic.parseLegacyMatches(basket.matches).hasLegacyHistory
            if (hasProtected) {
                throw ProtectedBasketException()
            }
            dao.deleteBasket(owner, basketId)
        }
    }

    fun createProductGroupWithAssignments(
        displayName: String,
        brand: String,
        variant: String,
        packageSize: String,
        unit: String,
        receiptItemIds: List<String>
    ): ProductGroup {
        val cleanName = displayName.trim()
        val cleanBrand = brand.trim()
        val cleanVariant = variant.trim()
        val cleanPackageSize = packageSize.trim()
        val cleanUnit = unit.trim()
        require(cleanName.isNotEmpty() && cleanUnit.isNotEmpty() && receiptItemIds.isNotEmpty())
        var createdGroup: ProductGroup? = null
        db.runInTransaction {
            val validObs = deriveValidObservationsMap()

            val distinctIds = receiptItemIds.distinct()
            val selectedObs = distinctIds.map { itemId ->
                validObs[itemId]
                    ?: throw ProductGroupConflictException("Observasi tidak valid atau belum terverifikasi.")
            }
            PriceIntelligenceLogic.validateGroupComparability(
                groupUnit = cleanUnit,
                groupBrand = cleanBrand,
                groupVariant = cleanVariant,
                groupPackageSize = cleanPackageSize,
                observations = selectedObs
            )?.let { conflict ->
                throw ProductGroupConflictException(conflict)
            }
            for (obs in selectedObs) {
                if (dao.assignmentForReceiptItem(owner, obs.receiptItemId) != null) {
                    throw ProductGroupConflictException("Observasi sudah tergabung dalam grup produk lain.")
                }
            }

            val now = System.currentTimeMillis()
            val group = ProductGroup().apply {
                id = newId()
                this.owner = this@Workspace.owner
                this.displayName = cleanName
                this.brand = cleanBrand
                this.variant = cleanVariant
                this.packageSize = cleanPackageSize
                this.unit = cleanUnit
                this.createdAt = now
                this.updatedAt = now
            }
            dao.insertProductGroup(group)
            for (obs in selectedObs) {
                dao.insertProductAssignment(ProductAssignment().apply {
                    id = newId()
                    this.owner = this@Workspace.owner
                    this.groupId = group.id
                    this.receiptId = obs.receiptId
                    this.receiptItemId = obs.receiptItemId
                    this.createdAt = now
                })
            }
            createdGroup = group
        }
        return createdGroup!!
    }

    fun addObservationsToProductGroup(groupId: String, receiptItemIds: List<String>) {
        if (receiptItemIds.isEmpty()) return
        db.runInTransaction {
            val group = dao.productGroup(owner, groupId)
                ?: throw ProductGroupConflictException("Grup produk tidak ditemukan.")
            val validObs = deriveValidObservationsMap()

            val existingObs = dao.assignmentsForGroup(owner, groupId)
                .mapNotNull { validObs[it.receiptItemId] }

            val distinctIds = receiptItemIds.distinct()
            val newObs = distinctIds.map { itemId ->
                val obs = validObs[itemId]
                    ?: throw ProductGroupConflictException("Observasi tidak valid atau belum terverifikasi.")
                if (dao.assignmentForReceiptItem(owner, itemId) != null) {
                    throw ProductGroupConflictException("Observasi sudah terdaftar pada grup produk.")
                }
                obs
            }

            PriceIntelligenceLogic.validateGroupComparability(
                groupUnit = group.unit,
                groupBrand = group.brand,
                groupVariant = group.variant,
                groupPackageSize = group.packageSize,
                observations = existingObs + newObs
            )?.let { conflict ->
                throw ProductGroupConflictException(conflict)
            }

            val now = System.currentTimeMillis()
            for (obs in newObs) {
                dao.insertProductAssignment(ProductAssignment().apply {
                    id = newId()
                    this.owner = this@Workspace.owner
                    this.groupId = group.id
                    this.receiptId = obs.receiptId
                    this.receiptItemId = obs.receiptItemId
                    this.createdAt = now
                })
            }
            group.updatedAt = now
            dao.updateProductGroup(group)
        }
    }

    fun removeObservationFromProductGroup(groupId: String, receiptItemId: String) {
        db.runInTransaction {
            dao.deleteAssignmentByItem(owner, groupId, receiptItemId)
            val remaining = dao.assignmentsForGroup(owner, groupId)
            if (remaining.isEmpty()) {
                dao.deleteProductGroup(owner, groupId)
            } else {
                dao.productGroup(owner, groupId)?.let { group ->
                    group.updatedAt = System.currentTimeMillis()
                    dao.updateProductGroup(group)
                }
            }
        }
    }

    fun updateProductGroupMetadata(
        groupId: String,
        displayName: String,
        brand: String,
        variant: String,
        packageSize: String
    ) {
        val cleanName = displayName.trim()
        val cleanBrand = brand.trim()
        val cleanVariant = variant.trim()
        val cleanPackageSize = packageSize.trim()
        require(cleanName.isNotEmpty())
        db.runInTransaction {
            val group = dao.productGroup(owner, groupId)
                ?: throw ProductGroupConflictException("Grup produk tidak ditemukan.")
            val validObs = deriveValidObservationsMap()
            val existingObs = dao.assignmentsForGroup(owner, groupId)
                .mapNotNull { validObs[it.receiptItemId] }
            PriceIntelligenceLogic.validateGroupComparability(
                groupUnit = group.unit,
                groupBrand = cleanBrand,
                groupVariant = cleanVariant,
                groupPackageSize = cleanPackageSize,
                observations = existingObs
            )?.let { conflict ->
                throw ProductGroupConflictException(conflict)
            }
            group.displayName = cleanName
            group.brand = cleanBrand
            group.variant = cleanVariant
            group.packageSize = cleanPackageSize
            group.updatedAt = System.currentTimeMillis()
            dao.updateProductGroup(group)
        }
    }

    private fun deriveValidObservationsMap(): Map<String, PriceIntelligenceLogic.Observation> {
        val receipts = dao.receipts(owner)
        val itemsMap = receipts.associate { it.id to dao.receiptItems(owner, it.id) }
        return PriceIntelligenceLogic.deriveObservations(
            owner = owner,
            receipts = receipts.map {
                PriceIntelligenceLogic.ReceiptRecord(it.id, it.owner, it.merchant, it.date, it.created)
            },
            itemsByReceipt = itemsMap.mapValues { entry ->
                entry.value.map {
                    PriceIntelligenceLogic.ReceiptLineRecord(
                        it.id, it.owner, it.receiptId, it.name, it.quantityMilli, it.unit, it.amount, it.verified
                    )
                }
            }
        ).associateBy { it.receiptItemId }
    }

    fun deleteProductGroup(groupId: String) {
        db.runInTransaction {
            dao.deleteProductGroup(owner, groupId)
        }
    }
}

fun Reconciliation.toDomain(): ReconciliationLogic.LedgerReconciliation =
    ReconciliationLogic.LedgerReconciliation(
        id = id,
        owner = owner,
        basketId = basketId,
        receiptId = receiptId,
        status = status,
        sourceState = sourceState,
        sourceRevision = sourceRevision,
        merchantSnapshot = merchantSnapshot,
        receiptDateSnapshot = receiptDateSnapshot,
        receiptTotalSnapshot = receiptTotalSnapshot,
        confirmedAt = confirmedAt
    )

fun ReconciliationAllocation.toDomain(): ReconciliationLogic.LedgerAllocation =
    ReconciliationLogic.LedgerAllocation(
        id = id,
        reconciliationId = reconciliationId,
        basketId = basketId,
        basketItemId = basketItemId,
        receiptId = receiptId,
        receiptItemId = receiptItemId,
        allocationType = allocationType,
        unitSnapshot = unitSnapshot,
        matchedQtyMilli = matchedQtyMilli,
        matchedAmount = matchedAmount,
        additionalQtyMilli = additionalQtyMilli,
        additionalAmount = additionalAmount,
        plannedUnitPriceSnapshot = plannedUnitPriceSnapshot,
        comparableEstimateAmount = comparableEstimateAmount
    )

fun BasketItem.toPlannedSource(): ReconciliationLogic.PlannedItemSource =
    ReconciliationLogic.PlannedItemSource(
        id = id,
        basketId = basketId,
        name = name,
        quantityMilli = quantityMilli,
        unit = unit,
        estimateUnitPrice = estimate,
        estimateSource = source,
        checked = checked
    )
