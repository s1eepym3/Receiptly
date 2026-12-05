package id.receiptly.app.data;

import androidx.room.*;
import java.util.List;

@Dao
public interface ReceiptlyDao {
    @Insert(onConflict = OnConflictStrategy.ABORT) void insertReceipt(Receipt row);
    @Update int updateReceipt(Receipt row);
    @Query("DELETE FROM receipts WHERE owner=:owner AND id=:id") int deleteReceipt(String owner, String id);
    @Query("SELECT * FROM receipts WHERE owner=:owner ORDER BY created DESC") List<Receipt> receipts(String owner);
    @Query("SELECT * FROM receipts WHERE owner=:owner AND id=:id LIMIT 1") Receipt receipt(String owner, String id);

    @Insert(onConflict = OnConflictStrategy.ABORT) void insertReceiptItem(ReceiptItem row);
    @Update int updateReceiptItem(ReceiptItem row);
    @Query("DELETE FROM receipt_items WHERE owner=:owner AND id=:id") int deleteReceiptItem(String owner, String id);
    @Query("SELECT * FROM receipt_items WHERE owner=:owner AND receiptId=:id ORDER BY rowid") List<ReceiptItem> receiptItems(String owner, String id);
    @Query("SELECT * FROM receipt_items WHERE id=:id LIMIT 1") ReceiptItem receiptItemById(String id);

    @Insert(onConflict = OnConflictStrategy.ABORT) void insertBasket(Basket row);
    @Update int updateBasket(Basket row);
    @Query("DELETE FROM baskets WHERE owner=:owner AND id=:id") int deleteBasket(String owner, String id);
    @Query("SELECT * FROM baskets WHERE owner=:owner ORDER BY created DESC") List<Basket> baskets(String owner);
    @Query("SELECT * FROM baskets WHERE owner=:owner AND id=:id LIMIT 1") Basket basket(String owner, String id);

    @Insert(onConflict = OnConflictStrategy.ABORT) void insertBasketItem(BasketItem row);
    @Update int updateBasketItem(BasketItem row);
    @Query("UPDATE basket_items SET checked=:checked WHERE owner=:owner AND id=:id") int updateBasketItemChecked(String owner, String id, boolean checked);
    @Query("DELETE FROM basket_items WHERE owner=:owner AND id=:id") int deleteBasketItem(String owner, String id);
    @Query("SELECT * FROM basket_items WHERE owner=:owner AND basketId=:id ORDER BY rowid") List<BasketItem> basketItems(String owner, String id);
    @Query("SELECT * FROM basket_items WHERE owner=:owner AND id=:id LIMIT 1") BasketItem basketItem(String owner, String id);

    @Insert(onConflict = OnConflictStrategy.ABORT) void insertBill(Bill row);
    @Update int updateBill(Bill row);
    @Query("DELETE FROM bills WHERE owner=:owner AND id=:id") int deleteBill(String owner, String id);
    @Query("SELECT * FROM bills WHERE owner=:owner ORDER BY created DESC") List<Bill> bills(String owner);
    @Query("SELECT * FROM bills WHERE owner=:owner AND id=:id LIMIT 1") Bill bill(String owner, String id);

    @Insert(onConflict = OnConflictStrategy.ABORT) void insertPerson(Person row);
    @Update int updatePerson(Person row);
    @Query("DELETE FROM people WHERE owner=:owner AND id=:id") int deletePerson(String owner, String id);
    @Query("SELECT * FROM people WHERE owner=:owner AND billId=:id ORDER BY position") List<Person> persons(String owner, String id);

    @Query("SELECT * FROM receipt_items WHERE owner=:owner AND verified=1 ORDER BY rowid DESC") List<ReceiptItem> verifiedItems(String owner);

    // Reconciliation ledger
    @Insert(onConflict = OnConflictStrategy.ABORT) void insertReconciliation(Reconciliation row);
    @Update int updateReconciliation(Reconciliation row);
    @Query("SELECT * FROM reconciliations WHERE owner=:owner ORDER BY confirmedAt DESC, rowid DESC") List<Reconciliation> reconciliations(String owner);
    @Query("SELECT * FROM reconciliations WHERE owner=:owner AND basketId=:basketId ORDER BY confirmedAt DESC, rowid DESC") List<Reconciliation> reconciliationsForBasket(String owner, String basketId);
    @Query("SELECT * FROM reconciliations WHERE owner=:owner AND id=:id LIMIT 1") Reconciliation reconciliation(String owner, String id);
    @Query("SELECT * FROM reconciliations WHERE owner=:owner AND receiptId=:receiptId AND status IN ('ACTIVE', 'STALE') LIMIT 1") Reconciliation activeReconciliationForReceipt(String owner, String receiptId);

    @Insert(onConflict = OnConflictStrategy.ABORT) void insertReconciliationAllocation(ReconciliationAllocation row);
    @Update int updateReconciliationAllocation(ReconciliationAllocation row);
    @Query("SELECT * FROM reconciliation_allocations WHERE owner=:owner ORDER BY position ASC, rowid ASC") List<ReconciliationAllocation> reconciliationAllocations(String owner);
    @Query("SELECT * FROM reconciliation_allocations WHERE owner=:owner AND reconciliationId=:reconciliationId ORDER BY position ASC, rowid ASC") List<ReconciliationAllocation> allocationsForReconciliation(String owner, String reconciliationId);
    @Query("SELECT * FROM reconciliation_allocations WHERE owner=:owner AND basketId=:basketId ORDER BY position ASC, rowid ASC") List<ReconciliationAllocation> allocationsForBasket(String owner, String basketId);
    @Query("SELECT COUNT(*) FROM reconciliation_allocations a INNER JOIN reconciliations r ON a.reconciliationId = r.id WHERE a.owner=:owner AND a.basketItemId=:basketItemId AND r.status IN ('ACTIVE', 'STALE')") int countProtectedAllocationsForBasketItem(String owner, String basketItemId);
    @Query("SELECT COUNT(*) FROM reconciliations WHERE owner=:owner AND basketId=:basketId AND status IN ('ACTIVE', 'STALE')") int countProtectedReconciliationsForBasket(String owner, String basketId);

    // Price intelligence confirmed product groups
    @Insert(onConflict = OnConflictStrategy.ABORT) void insertProductGroup(ProductGroup row);
    @Update int updateProductGroup(ProductGroup row);
    @Query("DELETE FROM product_groups WHERE owner=:owner AND id=:id") int deleteProductGroup(String owner, String id);
    @Query("SELECT * FROM product_groups WHERE owner=:owner ORDER BY updatedAt DESC, rowid DESC") List<ProductGroup> productGroups(String owner);
    @Query("SELECT * FROM product_groups WHERE owner=:owner AND id=:id LIMIT 1") ProductGroup productGroup(String owner, String id);

    @Insert(onConflict = OnConflictStrategy.ABORT) void insertProductAssignment(ProductAssignment row);
    @Query("DELETE FROM product_assignments WHERE owner=:owner AND id=:id") int deleteProductAssignment(String owner, String id);
    @Query("DELETE FROM product_assignments WHERE owner=:owner AND groupId=:groupId AND receiptItemId=:receiptItemId") int deleteAssignmentByItem(String owner, String groupId, String receiptItemId);
    @Query("SELECT * FROM product_assignments WHERE owner=:owner ORDER BY createdAt DESC, rowid DESC") List<ProductAssignment> productAssignments(String owner);
    @Query("SELECT * FROM product_assignments WHERE owner=:owner AND groupId=:groupId ORDER BY createdAt DESC, rowid DESC") List<ProductAssignment> assignmentsForGroup(String owner, String groupId);
    @Query("SELECT * FROM product_assignments WHERE owner=:owner AND receiptItemId=:receiptItemId LIMIT 1") ProductAssignment assignmentForReceiptItem(String owner, String receiptItemId);
}
