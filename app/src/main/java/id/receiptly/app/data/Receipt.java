package id.receiptly.app.data;
import androidx.annotation.NonNull;
import androidx.room.*;
@Entity(tableName="receipts", indices={@Index("owner")})
public class Receipt {
 @PrimaryKey @NonNull public String id = "";
 @NonNull public String owner = "";
 @NonNull public String merchant = "";
 @NonNull public String date = "";
 public long total = 0;
 @NonNull public String category = "";
 @NonNull public String notes = "";
 @NonNull public String raw = "";
 @NonNull public String image = "";
 public boolean favorite = false;
 public long created = 0;
}
