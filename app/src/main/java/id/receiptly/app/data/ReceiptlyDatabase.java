package id.receiptly.app.data;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

@Database(
    entities = {
        Receipt.class,
        ReceiptItem.class,
        Basket.class,
        BasketItem.class,
        Bill.class,
        Person.class,
        Reconciliation.class,
        ReconciliationAllocation.class,
        ProductGroup.class,
        ProductAssignment.class
    },
    version = 2,
    exportSchema = true
)
public abstract class ReceiptlyDatabase extends RoomDatabase {
    public abstract ReceiptlyDao dao();

    public static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `reconciliations` (" +
                    "`id` TEXT NOT NULL, `owner` TEXT NOT NULL, `basketId` TEXT NOT NULL, " +
                    "`receiptId` TEXT NOT NULL, `activeReceiptKey` TEXT, `status` TEXT NOT NULL, " +
                    "`sourceState` TEXT NOT NULL, `sourceRevision` TEXT NOT NULL, " +
                    "`merchantSnapshot` TEXT NOT NULL, `receiptDateSnapshot` TEXT NOT NULL, " +
                    "`receiptTotalSnapshot` INTEGER NOT NULL, `matchedCount` INTEGER NOT NULL, " +
                    "`matchedActualTotal` INTEGER NOT NULL, `additionalActualTotal` INTEGER NOT NULL, " +
                    "`comparableActualTotal` INTEGER NOT NULL, `comparableEstimateTotal` INTEGER NOT NULL, " +
                    "`comparableCount` INTEGER NOT NULL, `excludedLineCount` INTEGER NOT NULL, " +
                    "`payload` TEXT NOT NULL, `confirmedAt` INTEGER NOT NULL, `undoneAt` INTEGER, " +
                    "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
            );
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_reconciliations_owner` ON `reconciliations` (`owner`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_reconciliations_basketId` ON `reconciliations` (`basketId`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_reconciliations_receiptId` ON `reconciliations` (`receiptId`)");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_reconciliations_owner_activeReceiptKey` ON `reconciliations` (`owner`, `activeReceiptKey`)");

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `reconciliation_allocations` (" +
                    "`id` TEXT NOT NULL, `owner` TEXT NOT NULL, `reconciliationId` TEXT NOT NULL, " +
                    "`basketId` TEXT NOT NULL, `basketItemId` TEXT, `receiptId` TEXT NOT NULL, " +
                    "`receiptItemId` TEXT NOT NULL, `activeLineKey` TEXT, `allocationType` TEXT NOT NULL, " +
                    "`receiptItemNameSnapshot` TEXT NOT NULL, `basketItemNameSnapshot` TEXT NOT NULL, " +
                    "`unitSnapshot` TEXT NOT NULL, `receiptQtyMilliSnapshot` INTEGER NOT NULL, " +
                    "`receiptAmountSnapshot` INTEGER NOT NULL, `matchedQtyMilli` INTEGER NOT NULL, " +
                    "`matchedAmount` INTEGER NOT NULL, `additionalQtyMilli` INTEGER NOT NULL, " +
                    "`additionalAmount` INTEGER NOT NULL, `plannedQtyMilliSnapshot` INTEGER NOT NULL, " +
                    "`plannedUnitPriceSnapshot` INTEGER, `plannedPriceSourceSnapshot` TEXT NOT NULL, " +
                    "`comparableEstimateAmount` INTEGER, `position` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`reconciliationId`) REFERENCES `reconciliations`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
            );
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_reconciliation_allocations_owner` ON `reconciliation_allocations` (`owner`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_reconciliation_allocations_reconciliationId` ON `reconciliation_allocations` (`reconciliationId`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_reconciliation_allocations_basketId` ON `reconciliation_allocations` (`basketId`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_reconciliation_allocations_basketItemId` ON `reconciliation_allocations` (`basketItemId`)");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_reconciliation_allocations_owner_activeLineKey` ON `reconciliation_allocations` (`owner`, `activeLineKey`)");

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `product_groups` (" +
                    "`id` TEXT NOT NULL, `owner` TEXT NOT NULL, `displayName` TEXT NOT NULL, " +
                    "`brand` TEXT NOT NULL, `variant` TEXT NOT NULL, `packageSize` TEXT NOT NULL, " +
                    "`unit` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`id`))"
            );
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_product_groups_owner` ON `product_groups` (`owner`)");

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `product_assignments` (" +
                    "`id` TEXT NOT NULL, `owner` TEXT NOT NULL, `groupId` TEXT NOT NULL, " +
                    "`receiptId` TEXT NOT NULL, `receiptItemId` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`groupId`) REFERENCES `product_groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                    "FOREIGN KEY(`receiptId`) REFERENCES `receipts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                    "FOREIGN KEY(`receiptItemId`) REFERENCES `receipt_items`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
            );
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_product_assignments_owner` ON `product_assignments` (`owner`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_product_assignments_groupId` ON `product_assignments` (`groupId`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_product_assignments_receiptId` ON `product_assignments` (`receiptId`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_product_assignments_receiptItemId` ON `product_assignments` (`receiptItemId`)");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_product_assignments_owner_receiptItemId` ON `product_assignments` (`owner`, `receiptItemId`)");
        }
    };
}
