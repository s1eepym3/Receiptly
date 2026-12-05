package id.receiptly.app.data;
import androidx.annotation.NonNull;
import androidx.room.*;
@Entity(tableName="receipt_items", indices={@Index("owner"), @Index("receiptId")}, foreignKeys=@ForeignKey(entity=Receipt.class, parentColumns="id", childColumns="receiptId", onDelete=ForeignKey.CASCADE))
public class ReceiptItem {
 @PrimaryKey @NonNull public String id = "";
 @NonNull public String owner = "";
 @NonNull public String receiptId = "";
 @NonNull public String name = "";
 public long quantityMilli = 1000;
 @NonNull public String unit = "pcs";
 public long amount = 0;
 public boolean verified = true;
}
