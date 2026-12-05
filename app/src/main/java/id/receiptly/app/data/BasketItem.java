package id.receiptly.app.data;
import androidx.annotation.NonNull;
import androidx.room.*;
@Entity(tableName="basket_items", indices={@Index("owner"), @Index("basketId")}, foreignKeys=@ForeignKey(entity=Basket.class, parentColumns="id", childColumns="basketId", onDelete=ForeignKey.CASCADE))
public class BasketItem {
 @PrimaryKey @NonNull public String id = "";
 @NonNull public String owner = "";
 @NonNull public String basketId = "";
 @NonNull public String name = "";
 public long quantityMilli = 1000;
 @NonNull public String unit = "pcs";
 public Long estimate;
 @NonNull public String source = "";
 public boolean checked = false;
}
