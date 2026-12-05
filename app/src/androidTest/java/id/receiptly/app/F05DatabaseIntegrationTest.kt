package id.receiptly.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import id.receiptly.app.data.Basket
import id.receiptly.app.data.BasketItem
import id.receiptly.app.data.ProductGroupConflictException
import id.receiptly.app.data.ProtectedBasketException
import id.receiptly.app.data.ProtectedBasketItemException
import id.receiptly.app.data.Receipt
import id.receiptly.app.data.ReceiptItem
import id.receiptly.app.data.ReceiptlyDatabase
import id.receiptly.app.data.ReconciliationConflictException
import id.receiptly.app.data.Workspace
import id.receiptly.app.domain.ReconciliationLogic
import id.receiptly.app.domain.ReconciliationLogic.DecisionKind
import id.receiptly.app.domain.ReconciliationLogic.LineDecisionInput
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class F05DatabaseIntegrationTest {

    private lateinit var context: Context
    private val createdDbs = mutableListOf<String>()

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
    }

    @After
    fun tearDown() {
        createdDbs.forEach { name ->
            context.deleteDatabase(name)
        }
        createdDbs.clear()
    }

    private fun openInMemoryWorkspace(owner: String): Workspace {
        val db = Room.inMemoryDatabaseBuilder(context, ReceiptlyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        return Workspace(context, owner, db)
    }

    private fun makeReceipt(
        owner: String,
        id: String,
        merchant: String = "Toko Uji",
        date: String = "2026-12-01",
        total: Long = 30000L
    ) = Receipt().apply {
        this.id = id
        this.owner = owner
        this.merchant = merchant
        this.date = date
        this.total = total
        this.category = "Belanja"
        this.notes = ""
        this.raw = ""
        this.image = ""
        this.favorite = false
        this.created = 1000L
    }

    private fun makeReceiptItem(
        owner: String,
        receiptId: String,
        id: String,
        name: String,
        qtyMilli: Long,
        unit: String,
        amount: Long,
        verified: Boolean = true
    ) = ReceiptItem().apply {
        this.id = id
        this.owner = owner
        this.receiptId = receiptId
        this.name = name
        this.quantityMilli = qtyMilli
        this.unit = unit
        this.amount = amount
        this.verified = verified
    }

    private fun makeBasket(owner: String, id: String, name: String = "Daftar Uji") = Basket().apply {
        this.id = id
        this.owner = owner
        this.name = name
        this.archived = false
        this.created = 1000L
        this.matches = "[]"
    }

    private fun makeBasketItem(
        owner: String,
        basketId: String,
        id: String,
        name: String,
        qtyMilli: Long,
        unit: String,
        estimate: Long? = null,
        checked: Boolean = false
    ) = BasketItem().apply {
        this.id = id
        this.owner = owner
        this.basketId = basketId
        this.name = name
        this.quantityMilli = qtyMilli
        this.unit = unit
        this.estimate = estimate
        this.source = if (estimate != null) "Manual" else ""
        this.checked = checked
    }

    private fun computePlanRev(ws: Workspace, basketId: String): String {
        val basket = ws.dao.basket(ws.owner, basketId)!!
        val items = ws.dao.basketItems(ws.owner, basketId)
        val recs = ws.dao.reconciliationsForBasket(ws.owner, basketId)
        val allocs = ws.dao.allocationsForBasket(ws.owner, basketId)
        return ReconciliationLogic.computeShoppingPlanFingerprint(
            basketArchived = basket.archived,
            legacyInfo = ReconciliationLogic.parseLegacyMatches(basket.matches),
            plannedItems = items.map {
                ReconciliationLogic.PlannedItemSource(
                    it.id, it.basketId, it.name, it.quantityMilli, it.unit, it.estimate, it.source, it.checked
                )
            },
            reconciliations = recs.map {
                ReconciliationLogic.LedgerReconciliation(
                    it.id, it.owner, it.basketId, it.receiptId, it.status, it.sourceState,
                    it.sourceRevision, it.merchantSnapshot, it.receiptDateSnapshot,
                    it.receiptTotalSnapshot, it.confirmedAt
                )
            },
            allocations = allocs.map {
                ReconciliationLogic.LedgerAllocation(
                    it.id, it.reconciliationId, it.basketId, it.basketItemId, it.receiptId,
                    it.receiptItemId, it.allocationType, it.unitSnapshot, it.matchedQtyMilli,
                    it.matchedAmount, it.additionalQtyMilli, it.additionalAmount,
                    it.plannedUnitPriceSnapshot, it.comparableEstimateAmount
                )
            }
        )
    }

    @Test
    fun roomMigration1To2PreservesAllV1DataAndEnablesF05Tables() {
        val dbName = "test-migration-v1-v2.db"
        createdDbs.add(dbName)
        context.deleteDatabase(dbName)
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val legacyValidJson = """[{"receipt":"rec-legacy","merchant":"Toko Lama","count":1,"actual":15000,"summary":"Ringkasan lama"}]"""
        val legacyMalformedJson = "{not-valid-json"

        val v1Db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        v1Db.execSQL("CREATE TABLE IF NOT EXISTS `receipts` (`id` TEXT NOT NULL, `owner` TEXT NOT NULL, `merchant` TEXT NOT NULL, `date` TEXT NOT NULL, `total` INTEGER NOT NULL, `category` TEXT NOT NULL, `notes` TEXT NOT NULL, `raw` TEXT NOT NULL, `image` TEXT NOT NULL, `favorite` INTEGER NOT NULL, `created` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_receipts_owner` ON `receipts` (`owner`)")
        v1Db.execSQL("CREATE TABLE IF NOT EXISTS `receipt_items` (`id` TEXT NOT NULL, `owner` TEXT NOT NULL, `receiptId` TEXT NOT NULL, `name` TEXT NOT NULL, `quantityMilli` INTEGER NOT NULL, `unit` TEXT NOT NULL, `amount` INTEGER NOT NULL, `verified` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`receiptId`) REFERENCES `receipts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
        v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_receipt_items_owner` ON `receipt_items` (`owner`)")
        v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_receipt_items_receiptId` ON `receipt_items` (`receiptId`)")
        v1Db.execSQL("CREATE TABLE IF NOT EXISTS `baskets` (`id` TEXT NOT NULL, `owner` TEXT NOT NULL, `name` TEXT NOT NULL, `archived` INTEGER NOT NULL, `created` INTEGER NOT NULL, `matches` TEXT NOT NULL, PRIMARY KEY(`id`))")
        v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_baskets_owner` ON `baskets` (`owner`)")
        v1Db.execSQL("CREATE TABLE IF NOT EXISTS `basket_items` (`id` TEXT NOT NULL, `owner` TEXT NOT NULL, `basketId` TEXT NOT NULL, `name` TEXT NOT NULL, `quantityMilli` INTEGER NOT NULL, `unit` TEXT NOT NULL, `estimate` INTEGER, `source` TEXT NOT NULL, `checked` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`basketId`) REFERENCES `baskets`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
        v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_basket_items_owner` ON `basket_items` (`owner`)")
        v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_basket_items_basketId` ON `basket_items` (`basketId`)")
        v1Db.execSQL("CREATE TABLE IF NOT EXISTS `bills` (`id` TEXT NOT NULL, `owner` TEXT NOT NULL, `title` TEXT NOT NULL, `date` TEXT NOT NULL, `total` INTEGER NOT NULL, `mode` TEXT NOT NULL, `sourceReceipt` TEXT NOT NULL, `snapshot` TEXT NOT NULL, `created` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_bills_owner` ON `bills` (`owner`)")
        v1Db.execSQL("CREATE TABLE IF NOT EXISTS `people` (`id` TEXT NOT NULL, `owner` TEXT NOT NULL, `billId` TEXT NOT NULL, `name` TEXT NOT NULL, `amount` INTEGER NOT NULL, `paid` INTEGER NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`billId`) REFERENCES `bills`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
        v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_people_owner` ON `people` (`owner`)")
        v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_people_billId` ON `people` (`billId`)")
        v1Db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
        v1Db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'e9fb34cd5aa3f49b95148548b66daa7f')")

        v1Db.execSQL(
            "INSERT INTO receipts VALUES ('r1', 'owner-1', 'Pasar Lama', '2026-11-20', 45000, 'Belanja', 'catatan', 'raw', '', 1, 1000)"
        )
        v1Db.execSQL(
            "INSERT INTO receipt_items VALUES ('ri1', 'owner-1', 'r1', 'Beras', 3000, 'kg', 45000, 1)"
        )
        v1Db.execSQL(
            "INSERT INTO baskets VALUES ('b1', 'owner-1', 'Belanja Lama', 0, 1000, ?)",
            arrayOf(legacyValidJson)
        )
        v1Db.execSQL(
            "INSERT INTO baskets VALUES ('b2', 'owner-1', 'Belanja Rusak', 0, 2000, ?)",
            arrayOf(legacyMalformedJson)
        )
        v1Db.execSQL(
            "INSERT INTO basket_items VALUES ('bi1', 'owner-1', 'b1', 'Beras', 5000, 'kg', 15000, 'Manual', 1)"
        )
        v1Db.execSQL(
            "INSERT INTO bills VALUES ('bill1', 'owner-1', 'Makan', '2026-11-20', 100000, 'EQUAL', 'r1', '{}', 1000)"
        )
        v1Db.execSQL(
            "INSERT INTO people VALUES ('p1', 'owner-1', 'bill1', 'Adi', 50000, 1, 0)"
        )
        v1Db.version = 1
        v1Db.close()

        val roomDb = Room.databaseBuilder(context, ReceiptlyDatabase::class.java, dbName)
            .addMigrations(ReceiptlyDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals(2, roomDb.openHelper.writableDatabase.version)
            val ws = Workspace(context, "owner-1", roomDb)
            val loaded = ws.load()
            assertEquals(1, loaded.receipts.size)
            assertEquals("r1", loaded.receipts[0].id)
            assertEquals(1, loaded.items["r1"]?.size)
            assertEquals("ri1", loaded.items["r1"]!![0].id)
            assertEquals(2, loaded.baskets.size)
            val b1 = loaded.baskets.first { it.id == "b1" }
            val b2 = loaded.baskets.first { it.id == "b2" }
            assertEquals(legacyValidJson, b1.matches)
            assertEquals(legacyMalformedJson, b2.matches)
            assertTrue(ReconciliationLogic.parseLegacyMatches(b1.matches).hasLegacyHistory)
            assertTrue(ReconciliationLogic.parseLegacyMatches(b2.matches).isMalformed)
            assertEquals(1, loaded.basketItems["b1"]?.size)
            assertEquals(1, loaded.bills.size)
            assertEquals(1, loaded.people["bill1"]?.size)
            assertTrue(loaded.reconciliations.isEmpty())
            assertTrue(loaded.productGroups.isEmpty())
        } finally {
            roomDb.close()
        }
    }

    @Test
    fun concurrentDuplicateConfirmationOnlyAllowsOneWinnerAndRollsBackCleanly() {
        val ws = openInMemoryWorkspace("owner-concurrent")
        try {
            val r = makeReceipt("owner-concurrent", "r1", total = 28000L)
            val rItems = listOf(makeReceiptItem("owner-concurrent", "r1", "ri1", "Beras", 2000L, "kg", 28000L))
            ws.saveReceipt(r, rItems, null)

            val b = makeBasket("owner-concurrent", "b1")
            val bItem = makeBasketItem("owner-concurrent", "b1", "bi1", "Beras", 5000L, "kg", 15000L)
            ws.dao.insertBasket(b)
            ws.dao.insertBasketItem(bItem)

            val rev = ReconciliationLogic.computeReceiptFingerprint(
                ReconciliationLogic.ReceiptSource(r.id, r.owner, r.merchant, r.date, r.total, r.created),
                rItems.map {
                    ReconciliationLogic.ReceiptLineSource(it.id, it.receiptId, it.name, it.quantityMilli, it.unit, it.amount, it.verified)
                }
            )
            val planRev = computePlanRev(ws, "b1")
            val decisions = listOf(LineDecisionInput("ri1", DecisionKind.MATCHED, "bi1", 2000L))

            val startGate = CountDownLatch(1)
            val pool = Executors.newFixedThreadPool(2)
            val results = mutableListOf<Result<Any>>()
            val doneLatch = CountDownLatch(2)

            repeat(2) {
                pool.execute {
                    startGate.await(5, TimeUnit.SECONDS)
                    val res = runCatching {
                        ws.confirmReconciliation("b1", "r1", rev, planRev, decisions)
                    }
                    synchronized(results) { results.add(res) }
                    doneLatch.countDown()
                }
            }
            startGate.countDown()
            assertTrue(doneLatch.await(10, TimeUnit.SECONDS))
            pool.shutdown()

            assertEquals(1, results.count { it.isSuccess })
            assertEquals(1, results.count { it.isFailure })
            val loaded = ws.load()
            assertEquals(1, loaded.reconciliations.size)
            assertEquals(1, loaded.reconciliationAllocations.size)
        } finally {
            ws.db.close()
        }
    }

    @Test
    fun ownerIsolationPreventsCrossOwnerReconciliationAndVisibility() {
        val db = Room.inMemoryDatabaseBuilder(context, ReceiptlyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val wsA = Workspace(context, "owner-A", db)
        val wsB = Workspace(context, "owner-B", db)
        try {
            val rA = makeReceipt("owner-A", "rA")
            val riA = makeReceiptItem("owner-A", "rA", "riA", "Beras", 2000L, "kg", 30000L)
            wsA.saveReceipt(rA, listOf(riA), null)

            val bB = makeBasket("owner-B", "bB")
            val biB = makeBasketItem("owner-B", "bB", "biB", "Beras", 2000L, "kg", 15000L)
            wsB.dao.insertBasket(bB)
            wsB.dao.insertBasketItem(biB)

            assertTrue(wsB.load().receipts.isEmpty())
            assertTrue(wsA.load().baskets.isEmpty())

            val failed = runCatching {
                wsB.confirmReconciliation(
                    "bB",
                    "rA",
                    "any",
                    "any-plan",
                    listOf(LineDecisionInput("riA", DecisionKind.MATCHED, "biB", 2000L))
                )
            }
            assertTrue(failed.isFailure)
            assertTrue(failed.exceptionOrNull() is ReconciliationConflictException)
            assertTrue(wsB.load().reconciliations.isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun receiptEditAndDeleteMarkReconciliationStaleAndCascadeProductAssignments() {
        val ws = openInMemoryWorkspace("owner-stale")
        try {
            val r1 = makeReceipt("owner-stale", "r1", total = 30000L)
            val ri1 = makeReceiptItem("owner-stale", "r1", "ri-old-1", "Beras", 2000L, "kg", 30000L)
            ws.saveReceipt(r1, listOf(ri1), null)

            val b = makeBasket("owner-stale", "b1")
            val bi = makeBasketItem("owner-stale", "b1", "bi1", "Beras", 5000L, "kg", 15000L, checked = false)
            ws.dao.insertBasket(b)
            ws.dao.insertBasketItem(bi)

            val rev = ReconciliationLogic.computeReceiptFingerprint(
                ReconciliationLogic.ReceiptSource(r1.id, r1.owner, r1.merchant, r1.date, r1.total, r1.created),
                listOf(ReconciliationLogic.ReceiptLineSource(ri1.id, ri1.receiptId, ri1.name, ri1.quantityMilli, ri1.unit, ri1.amount, ri1.verified))
            )
            val rec = ws.confirmReconciliation("b1", "r1", rev, computePlanRev(ws, "b1"), listOf(LineDecisionInput("ri-old-1", DecisionKind.MATCHED, "bi1", 2000L)))

            val grp = ws.createProductGroupWithAssignments("Beras", "", "", "", "kg", listOf("ri-old-1"))
            assertEquals(1, ws.load().productAssignments.size)

            // Edit receipt with newly generated item ID and modified amount -> marks reconciliation STALE/MODIFIED and drops assignment
            val riEdited = makeReceiptItem("owner-stale", "r1", "ri-new-1", "Beras", 2000L, "kg", 32000L)
            r1.total = 32000L
            ws.saveReceipt(r1, listOf(riEdited), null)

            val afterEdit = ws.load()
            val updatedRec = afterEdit.reconciliations.first { it.id == rec.id }
            assertEquals(ReconciliationLogic.STATUS_STALE, updatedRec.status)
            assertEquals(ReconciliationLogic.SOURCE_MODIFIED, updatedRec.sourceState)
            // Assignment must not silently transfer to ri-new-1
            assertTrue(afterEdit.productAssignments.none { it.groupId == grp.id })

            // Protected item cannot be edited/deleted while stale allocation awaits undo
            assertTrue(runCatching { ws.deleteBasketItemSafely("bi1") }.exceptionOrNull() is ProtectedBasketItemException)
            assertTrue(runCatching { ws.deleteBasketSafely("b1") }.exceptionOrNull() is ProtectedBasketException)

            // Checklist was never modified
            assertFalse(afterEdit.basketItems["b1"]!![0].checked)

            // Undo releases receipt & line locks without altering checked state
            ws.undoReconciliation(rec.id)
            val afterUndo = ws.load()
            val undoneRec = afterUndo.reconciliations.first { it.id == rec.id }
            assertEquals(ReconciliationLogic.STATUS_UNDONE, undoneRec.status)
            assertNull(undoneRec.activeReceiptKey)
            assertNull(afterUndo.reconciliationAllocations[0].activeLineKey)
            assertFalse(afterUndo.basketItems["b1"]!![0].checked)

            // Now receipt can be safely re-reconciled with new revision
            val rev2 = ReconciliationLogic.computeReceiptFingerprint(
                ReconciliationLogic.ReceiptSource(r1.id, r1.owner, r1.merchant, r1.date, r1.total, r1.created),
                listOf(ReconciliationLogic.ReceiptLineSource(riEdited.id, riEdited.receiptId, riEdited.name, riEdited.quantityMilli, riEdited.unit, riEdited.amount, riEdited.verified))
            )
            val rec2 = ws.confirmReconciliation("b1", "r1", rev2, computePlanRev(ws, "b1"), listOf(LineDecisionInput("ri-new-1", DecisionKind.MATCHED, "bi1", 2000L)))
            assertEquals(ReconciliationLogic.STATUS_ACTIVE, rec2.status)

            // Deleting receipt marks rec2 STALE/DELETED while preserving snapshot
            ws.deleteReceipt("r1")
            val afterDelete = ws.load()
            assertTrue(afterDelete.receipts.isEmpty())
            val staleDeleted = afterDelete.reconciliations.first { it.id == rec2.id }
            assertEquals(ReconciliationLogic.STATUS_STALE, staleDeleted.status)
            assertEquals(ReconciliationLogic.SOURCE_DELETED, staleDeleted.sourceState)
            assertEquals("Toko Uji", staleDeleted.merchantSnapshot)
            assertEquals(32000L, staleDeleted.matchedActualTotal)
        } finally {
            ws.db.close()
        }
    }

    @Test
    fun protectedItemAllowsCheckToggleButRefusesProtectedChangesAndDuplicateGroupAssignmentRejected() {
        val ws = openInMemoryWorkspace("owner-protect")
        try {
            val r1 = makeReceipt("owner-protect", "r1", total = 30000L)
            val ri1 = makeReceiptItem("owner-protect", "r1", "ri1", "Beras", 2000L, "kg", 30000L)
            ws.saveReceipt(r1, listOf(ri1), null)

            val b = makeBasket("owner-protect", "b1")
            val bi = makeBasketItem("owner-protect", "b1", "bi1", "Beras", 5000L, "kg", 15000L, checked = false)
            ws.dao.insertBasket(b)
            ws.dao.insertBasketItem(bi)

            val rev = ReconciliationLogic.computeReceiptFingerprint(
                ReconciliationLogic.ReceiptSource(r1.id, r1.owner, r1.merchant, r1.date, r1.total, r1.created),
                listOf(ReconciliationLogic.ReceiptLineSource(ri1.id, ri1.receiptId, ri1.name, ri1.quantityMilli, ri1.unit, ri1.amount, ri1.verified))
            )
            val rec = ws.confirmReconciliation("b1", "r1", rev, computePlanRev(ws, "b1"), listOf(LineDecisionInput("ri1", DecisionKind.MATCHED, "bi1", 2000L)))

            // Toggling checked succeeds
            val checkedCopy = makeBasketItem("owner-protect", "b1", "bi1", "Beras", 5000L, "kg", 15000L, checked = true)
            ws.updateBasketItemSafely(checkedCopy)
            assertTrue(ws.load().basketItems["b1"]!![0].checked)

            // Changing unit or quantity is refused
            val unitChanged = makeBasketItem("owner-protect", "b1", "bi1", "Beras", 5000L, "pcs", 15000L, checked = true)
            assertTrue(runCatching { ws.updateBasketItemSafely(unitChanged) }.exceptionOrNull() is ProtectedBasketItemException)

            // Duplicate product assignment rejected
            val grp1 = ws.createProductGroupWithAssignments("Beras A", "", "", "", "kg", listOf("ri1"))
            assertNotNull(grp1)
            val dupGroupErr = runCatching {
                ws.createProductGroupWithAssignments("Beras B", "", "", "", "kg", listOf("ri1"))
            }
            assertTrue(dupGroupErr.exceptionOrNull() is ProductGroupConflictException)

            // Undo then delete basket succeeds
            ws.undoReconciliation(rec.id)
            ws.deleteBasketSafely("b1")
            assertTrue(ws.load().baskets.isEmpty())
        } finally {
            ws.db.close()
        }
    }

    @Test
    fun notesAndCategoryOnlyEditPreservesReceiptItemIdsAndProductAssignments() {
        val ws = openInMemoryWorkspace("owner-meta-edit")
        try {
            val r = makeReceipt("owner-meta-edit", "r1", total = 30000L)
            val ri = makeReceiptItem("owner-meta-edit", "r1", "ri1", "Beras Pandan", 2000L, "kg", 30000L)
            ws.saveReceipt(r, listOf(ri), null)

            val b = makeBasket("owner-meta-edit", "b1")
            val bi = makeBasketItem("owner-meta-edit", "b1", "bi1", "Beras Pandan", 2000L, "kg", 15000L)
            ws.dao.insertBasket(b)
            ws.dao.insertBasketItem(bi)

            val rev = ReconciliationLogic.computeReceiptFingerprint(
                ReconciliationLogic.ReceiptSource(r.id, r.owner, r.merchant, r.date, r.total, r.created),
                listOf(ReconciliationLogic.ReceiptLineSource(ri.id, ri.receiptId, ri.name, ri.quantityMilli, ri.unit, ri.amount, ri.verified))
            )
            val rec = ws.confirmReconciliation("b1", "r1", rev, computePlanRev(ws, "b1"), listOf(LineDecisionInput("ri1", DecisionKind.MATCHED, "bi1", 2000L)))
            val grp = ws.createProductGroupWithAssignments("Beras Pandan", "", "", "", "kg", listOf("ri1"))
            val assignBefore = ws.load().productAssignments.single()

            // Edit only notes, category, favorite while retaining item ID "ri1"
            val updatedReceipt = makeReceipt("owner-meta-edit", "r1", total = 30000L).apply {
                category = "Rumah Tangga"
                notes = "Catatan baru"
                favorite = true
            }
            val retainedItem = makeReceiptItem("owner-meta-edit", "r1", "ri1", "Beras Pandan", 2000L, "kg", 30000L)
            ws.saveReceipt(updatedReceipt, listOf(retainedItem), null)

            val after = ws.load()
            assertEquals("ri1", after.items["r1"]!!.single().id)
            val assignAfter = after.productAssignments.single()
            assertEquals(assignBefore.id, assignAfter.id)
            assertEquals(grp.id, assignAfter.groupId)
            assertEquals("ri1", assignAfter.receiptItemId)
            assertEquals(ReconciliationLogic.STATUS_ACTIVE, after.reconciliations.single { it.id == rec.id }.status)
        } finally {
            ws.db.close()
        }
    }

    @Test
    fun retainedUnchangedItemPreservesAssignmentWhenAnotherItemAddedOrRemoved() {
        val ws = openInMemoryWorkspace("owner-retain-other")
        try {
            val r = makeReceipt("owner-retain-other", "r1", total = 45000L)
            val ri1 = makeReceiptItem("owner-retain-other", "r1", "ri1", "Beras", 2000L, "kg", 30000L)
            val ri2 = makeReceiptItem("owner-retain-other", "r1", "ri2", "Gula", 1000L, "kg", 15000L)
            ws.saveReceipt(r, listOf(ri1, ri2), null)

            val grp1 = ws.createProductGroupWithAssignments("Beras", "", "", "", "kg", listOf("ri1"))
            val assign1Before = ws.load().productAssignments.single { it.receiptItemId == "ri1" }

            // Remove ri2, add ri3, retain ri1 with same ID
            val ri1Retained = makeReceiptItem("owner-retain-other", "r1", "ri1", "Beras", 2000L, "kg", 30000L)
            val ri3New = makeReceiptItem("owner-retain-other", "r1", "ri3", "Tepung", 1000L, "kg", 12000L)
            r.total = 42000L
            ws.saveReceipt(r, listOf(ri1Retained, ri3New), null)

            val after = ws.load()
            assertEquals(listOf("ri1", "ri3"), after.items["r1"]!!.map { it.id })
            val assign1After = after.productAssignments.single { it.receiptItemId == "ri1" }
            assertEquals(assign1Before.id, assign1After.id)
            assertEquals(grp1.id, assign1After.groupId)
        } finally {
            ws.db.close()
        }
    }

    @Test
    fun changingProductIdentityOrUnitInvalidatesOnlyAffectedAssignment() {
        val ws = openInMemoryWorkspace("owner-invalidate-one")
        try {
            val r = makeReceipt("owner-invalidate-one", "r1", total = 48000L)
            val ri1 = makeReceiptItem("owner-invalidate-one", "r1", "ri1", "Susu UHT 1L", 1000L, "btl", 18000L)
            val ri2 = makeReceiptItem("owner-invalidate-one", "r1", "ri2", "Beras", 2000L, "kg", 30000L)
            ws.saveReceipt(r, listOf(ri1, ri2), null)

            val gSusu = ws.createProductGroupWithAssignments("Susu UHT 1L", "", "", "1L", "btl", listOf("ri1"))
            val gBeras = ws.createProductGroupWithAssignments("Beras", "", "", "", "kg", listOf("ri2"))

            // Change ri1 identity (1L -> 500ml) while keeping ri2 unchanged
            val ri1Changed = makeReceiptItem("owner-invalidate-one", "r1", "ri1", "Susu UHT 500ml", 1000L, "btl", 9000L)
            val ri2Unchanged = makeReceiptItem("owner-invalidate-one", "r1", "ri2", "Beras", 2000L, "kg", 30000L)
            r.total = 39000L
            ws.saveReceipt(r, listOf(ri1Changed, ri2Unchanged), null)

            val after = ws.load()
            assertTrue(after.productAssignments.none { it.receiptItemId == "ri1" })
            assertTrue(after.productGroups.none { it.id == gSusu.id })
            val berasAssign = after.productAssignments.single { it.receiptItemId == "ri2" }
            assertEquals(gBeras.id, berasAssign.groupId)
        } finally {
            ws.db.close()
        }
    }

    @Test
    fun removingItemRemovesItsAssignmentWithoutDamagingUnrelatedAssignments() {
        val ws = openInMemoryWorkspace("owner-remove-one")
        try {
            val r = makeReceipt("owner-remove-one", "r1", total = 48000L)
            val ri1 = makeReceiptItem("owner-remove-one", "r1", "ri1", "Minyak", 1000L, "btl", 18000L)
            val ri2 = makeReceiptItem("owner-remove-one", "r1", "ri2", "Beras", 2000L, "kg", 30000L)
            ws.saveReceipt(r, listOf(ri1, ri2), null)

            val g1 = ws.createProductGroupWithAssignments("Minyak", "", "", "", "btl", listOf("ri1"))
            val g2 = ws.createProductGroupWithAssignments("Beras", "", "", "", "kg", listOf("ri2"))

            // Remove ri1, keep ri2
            r.total = 30000L
            ws.saveReceipt(r, listOf(makeReceiptItem("owner-remove-one", "r1", "ri2", "Beras", 2000L, "kg", 30000L)), null)

            val after = ws.load()
            assertTrue(after.productAssignments.none { it.receiptItemId == "ri1" })
            assertTrue(after.productGroups.none { it.id == g1.id })
            assertEquals(g2.id, after.productAssignments.single { it.receiptItemId == "ri2" }.groupId)
        } finally {
            ws.db.close()
        }
    }

    @Test
    fun sourceAmountAndQuantityChangesRetainAssignmentUpdateRadarAndMarkReconciliationStale() {
        val ws = openInMemoryWorkspace("owner-price-qty")
        try {
            val r = makeReceipt("owner-price-qty", "r1", total = 30000L)
            val ri = makeReceiptItem("owner-price-qty", "r1", "ri1", "Beras", 2000L, "kg", 30000L)
            ws.saveReceipt(r, listOf(ri), null)

            val b = makeBasket("owner-price-qty", "b1")
            val bi = makeBasketItem("owner-price-qty", "b1", "bi1", "Beras", 5000L, "kg", 15000L)
            ws.dao.insertBasket(b)
            ws.dao.insertBasketItem(bi)

            val rev = ReconciliationLogic.computeReceiptFingerprint(
                ReconciliationLogic.ReceiptSource(r.id, r.owner, r.merchant, r.date, r.total, r.created),
                listOf(ReconciliationLogic.ReceiptLineSource(ri.id, ri.receiptId, ri.name, ri.quantityMilli, ri.unit, ri.amount, ri.verified))
            )
            val rec = ws.confirmReconciliation("b1", "r1", rev, computePlanRev(ws, "b1"), listOf(LineDecisionInput("ri1", DecisionKind.MATCHED, "bi1", 2000L)))
            val grp = ws.createProductGroupWithAssignments("Beras", "", "", "", "kg", listOf("ri1"))

            // Correct price & quantity while keeping product identity ("Beras", "kg", verified=true)
            val riCorrected = makeReceiptItem("owner-price-qty", "r1", "ri1", "Beras", 3000L, "kg", 48000L)
            r.total = 48000L
            ws.saveReceipt(r, listOf(riCorrected), null)

            val after = ws.load()
            // Assignment retained
            assertEquals(grp.id, after.productAssignments.single { it.receiptItemId == "ri1" }.groupId)
            // Live Price Radar unit price updated (48000 / 3 kg = 16000 / kg)
            val obs = id.receiptly.app.domain.PriceIntelligenceLogic.deriveObservations(
                owner = "owner-price-qty",
                receipts = after.receipts.map { id.receiptly.app.domain.PriceIntelligenceLogic.ReceiptRecord(it.id, it.owner, it.merchant, it.date, it.created) },
                itemsByReceipt = after.items.mapValues { e ->
                    e.value.map { id.receiptly.app.domain.PriceIntelligenceLogic.ReceiptLineRecord(it.id, it.owner, it.receiptId, it.name, it.quantityMilli, it.unit, it.amount, it.verified) }
                }
            )
            assertEquals(16000L, obs.single().unitPrice)
            // Affected reconciliation marked stale
            val staleRec = after.reconciliations.single { it.id == rec.id }
            assertEquals(ReconciliationLogic.STATUS_STALE, staleRec.status)
            assertEquals(ReconciliationLogic.SOURCE_MODIFIED, staleRec.sourceState)
        } finally {
            ws.db.close()
        }
    }

    @Test
    fun stalePlanChangesRejectConfirmationWithoutPartialWritesAndCheckedToggleIsSafe() {
        val ws = openInMemoryWorkspace("owner-plan-fresh")
        try {
            val r = makeReceipt("owner-plan-fresh", "r1", total = 30000L)
            val ri = makeReceiptItem("owner-plan-fresh", "r1", "ri1", "Beras", 2000L, "kg", 30000L)
            ws.saveReceipt(r, listOf(ri), null)

            val b = makeBasket("owner-plan-fresh", "b1")
            val bi = makeBasketItem("owner-plan-fresh", "b1", "bi1", "Beras", 5000L, "kg", 15000L, checked = false)
            ws.dao.insertBasket(b)
            ws.dao.insertBasketItem(bi)

            val sourceRev = ReconciliationLogic.computeReceiptFingerprint(
                ReconciliationLogic.ReceiptSource(r.id, r.owner, r.merchant, r.date, r.total, r.created),
                listOf(ReconciliationLogic.ReceiptLineSource(ri.id, ri.receiptId, ri.name, ri.quantityMilli, ri.unit, ri.amount, ri.verified))
            )
            val capturedPlanRev = computePlanRev(ws, "b1")

            // 1. Checklist-only toggle via narrow DAO query keeps planRev valid AND does not overwrite other fields
            val updatedCount = ws.dao.updateBasketItemChecked("owner-plan-fresh", "bi1", true)
            assertEquals(1, updatedCount)
            assertEquals(capturedPlanRev, computePlanRev(ws, "b1"))
            val afterCheck = ws.dao.basketItem("owner-plan-fresh", "bi1")!!
            assertTrue(afterCheck.checked)
            assertEquals("Beras", afterCheck.name)
            assertEquals(15000L, afterCheck.estimate)

            // 2. Plan estimate changes -> stale confirmation rejected with STALE_PLAN_REVISION & no partial writes
            afterCheck.estimate = 17000L
            ws.updateBasketItemSafely(afterCheck)
            val err = runCatching {
                ws.confirmReconciliation("b1", "r1", sourceRev, capturedPlanRev, listOf(LineDecisionInput("ri1", DecisionKind.MATCHED, "bi1", 2000L)))
            }.exceptionOrNull()
            assertTrue(err is ReconciliationConflictException)
            assertEquals(ReconciliationLogic.ValidationErrorCode.STALE_PLAN_REVISION, (err as ReconciliationConflictException).code)
            assertTrue(ws.load().reconciliations.isEmpty())
            assertTrue(ws.load().reconciliationAllocations.isEmpty())
        } finally {
            ws.db.close()
        }
    }

    @Test
    fun malformedLegacyOnAnotherBasketBlocksCrossListReconciliation() {
        val ws = openInMemoryWorkspace("owner-malformed-other")
        try {
            val r = makeReceipt("owner-malformed-other", "r1", total = 20000L)
            val ri = makeReceiptItem("owner-malformed-other", "r1", "ri1", "Gula", 1000L, "kg", 20000L)
            ws.saveReceipt(r, listOf(ri), null)

            val bMalformed = makeBasket("owner-malformed-other", "b-bad").apply {
                matches = "{broken-legacy-json"
            }
            val bClean = makeBasket("owner-malformed-other", "b-clean")
            val biClean = makeBasketItem("owner-malformed-other", "b-clean", "bi1", "Gula", 1000L, "kg", 20000L)
            ws.dao.insertBasket(bMalformed)
            ws.dao.insertBasket(bClean)
            ws.dao.insertBasketItem(biClean)

            val rev = ReconciliationLogic.computeReceiptFingerprint(
                ReconciliationLogic.ReceiptSource(r.id, r.owner, r.merchant, r.date, r.total, r.created),
                listOf(ReconciliationLogic.ReceiptLineSource(ri.id, ri.receiptId, ri.name, ri.quantityMilli, ri.unit, ri.amount, ri.verified))
            )
            val err = runCatching {
                ws.confirmReconciliation("b-clean", "r1", rev, computePlanRev(ws, "b-clean"), listOf(LineDecisionInput("ri1", DecisionKind.MATCHED, "bi1", 1000L)))
            }.exceptionOrNull()
            assertTrue(err is ReconciliationConflictException)
            assertEquals(ReconciliationLogic.ValidationErrorCode.LEGACY_HISTORY_UNCERTAIN, (err as ReconciliationConflictException).code)
            assertTrue(ws.load().reconciliations.isEmpty())
        } finally {
            ws.db.close()
        }
    }

    @Test
    fun workspaceProductComparabilityGuardRejectsIncompatibleGroupsAddsAndMetadataEdits() {
        val ws = openInMemoryWorkspace("owner-comparability")
        try {
            val r = makeReceipt("owner-comparability", "r1", total = 90000L)
            val ri1L = makeReceiptItem("owner-comparability", "r1", "ri-1l", "Susu UHT Coklat 1L", 1000L, "btl", 18000L)
            val ri250ml = makeReceiptItem("owner-comparability", "r1", "ri-250", "Susu UHT Coklat 250ml", 1000L, "btl", 6000L)
            val riStroberi = makeReceiptItem("owner-comparability", "r1", "ri-str", "Susu UHT Stroberi 1L", 1000L, "btl", 18500L)
            val riMatch = makeReceiptItem("owner-comparability", "r1", "ri-1l-b", "Susu UHT Coklat 1L", 1000L, "btl", 19000L)
            ws.saveReceipt(r, listOf(ri1L, ri250ml, riStroberi, riMatch), null)

            // Reject creating group with same unit ("btl") but different package sizes (1L vs 250ml)
            val diffSizeErr = runCatching {
                ws.createProductGroupWithAssignments("Susu UHT", "", "Coklat", "", "btl", listOf("ri-1l", "ri-250"))
            }.exceptionOrNull()
            assertTrue(diffSizeErr is ProductGroupConflictException)
            assertTrue(ws.load().productGroups.isEmpty())

            // Create valid group with ri-1l
            val grp = ws.createProductGroupWithAssignments("Susu UHT Coklat", "Ultramilk", "Coklat", "1L", "btl", listOf("ri-1l"))

            // Reject adding conflicting variant ("Stroberi")
            val addConflict = runCatching {
                ws.addObservationsToProductGroup(grp.id, listOf("ri-str"))
            }.exceptionOrNull()
            assertTrue(addConflict is ProductGroupConflictException)
            assertEquals(1, ws.load().productAssignments.size)

            // Reject metadata edit that conflicts with existing 1L observation (changing packageSize to 250ml)
            val metaConflict = runCatching {
                ws.updateProductGroupMetadata(grp.id, "Susu UHT Coklat", "Ultramilk", "Coklat", "250ml")
            }.exceptionOrNull()
            assertTrue(metaConflict is ProductGroupConflictException)
            assertEquals("1L", ws.load().productGroups.single { it.id == grp.id }.packageSize)

            // Compatible observation succeeds
            ws.addObservationsToProductGroup(grp.id, listOf("ri-1l-b"))
            assertEquals(2, ws.load().productAssignments.size)
        } finally {
            ws.db.close()
        }
    }

    @Test
    fun replacedItemWithIdenticalVisibleContentMarksReconciliationStaleWhilePreservingSnapshotAndReservation() {
        val ws = openInMemoryWorkspace("owner-id-replace")
        try {
            val r = makeReceipt("owner-id-replace", "r1", merchant = "Toko Sama", date = "2026-12-01", total = 30000L)
            val riOriginal = makeReceiptItem("owner-id-replace", "r1", "ri-orig", "Beras", 2000L, "kg", 30000L)
            ws.saveReceipt(r, listOf(riOriginal), null)

            val b = makeBasket("owner-id-replace", "b1")
            val bi = makeBasketItem("owner-id-replace", "b1", "bi1", "Beras", 5000L, "kg", 15000L, checked = false)
            ws.dao.insertBasket(b)
            ws.dao.insertBasketItem(bi)

            val rev = ReconciliationLogic.computeReceiptFingerprint(
                ReconciliationLogic.ReceiptSource(r.id, r.owner, r.merchant, r.date, r.total, r.created),
                listOf(ReconciliationLogic.ReceiptLineSource(riOriginal.id, riOriginal.receiptId, riOriginal.name, riOriginal.quantityMilli, riOriginal.unit, riOriginal.amount, riOriginal.verified))
            )
            val rec = ws.confirmReconciliation("b1", "r1", rev, computePlanRev(ws, "b1"), listOf(LineDecisionInput("ri-orig", DecisionKind.MATCHED, "bi1", 2000L)))
            assertEquals(ReconciliationLogic.STATUS_ACTIVE, rec.status)

            // Replace ri-orig with a brand-new item ID "ri-replacement" having IDENTICAL visible content
            val riReplaced = makeReceiptItem("owner-id-replace", "r1", "ri-replacement", "Beras", 2000L, "kg", 30000L)
            ws.saveReceipt(r, listOf(riReplaced), null)

            val after = ws.load()
            val staleRec = after.reconciliations.single { it.id == rec.id }
            // Must detect source item removal/replacement and mark reconciliation STALE/MODIFIED
            assertEquals(ReconciliationLogic.STATUS_STALE, staleRec.status)
            assertEquals(ReconciliationLogic.SOURCE_MODIFIED, staleRec.sourceState)

            // Historical allocation snapshot remains intact referencing the original allocation
            val alloc = after.reconciliationAllocations.single { it.reconciliationId == rec.id }
            assertEquals("ri-orig", alloc.receiptItemId)
            assertEquals(2000L, alloc.matchedQtyMilli)
            assertEquals(30000L, alloc.matchedAmount)
            assertEquals("Toko Sama", staleRec.merchantSnapshot)

            // Stale reservation stays reserved until explicit undo (cannot delete protected planned item)
            val summary = ReconciliationLogic.computeBasketFulfillment(
                after.basketItems["b1"]!!.map {
                    ReconciliationLogic.PlannedItemSource(it.id, it.basketId, it.name, it.quantityMilli, it.unit, it.estimate, it.source, it.checked)
                },
                after.reconciliations.map {
                    ReconciliationLogic.LedgerReconciliation(
                        it.id, it.owner, it.basketId, it.receiptId, it.status, it.sourceState,
                        it.sourceRevision, it.merchantSnapshot, it.receiptDateSnapshot, it.receiptTotalSnapshot, it.confirmedAt
                    )
                },
                after.reconciliationAllocations.map {
                    ReconciliationLogic.LedgerAllocation(
                        it.id, it.reconciliationId, it.basketId, it.basketItemId, it.receiptId,
                        it.receiptItemId, it.allocationType, it.unitSnapshot, it.matchedQtyMilli,
                        it.matchedAmount, it.additionalQtyMilli, it.additionalAmount,
                        it.plannedUnitPriceSnapshot, it.comparableEstimateAmount
                    )
                }
            )
            assertEquals(ReconciliationLogic.FulfillmentState.NEEDS_REVIEW, summary.itemProgress.single().state)
            assertEquals(2000L, summary.itemProgress.single().staleReservedQtyMilli)
            assertEquals(3000L, summary.itemProgress.single().availableForNewAllocationMilli)
            assertTrue(runCatching { ws.deleteBasketItemSafely("bi1") }.exceptionOrNull() is ProtectedBasketItemException)
        } finally {
            ws.db.close()
        }
    }
}
