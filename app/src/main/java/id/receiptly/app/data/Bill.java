package id.receiptly.app.data;
import androidx.annotation.NonNull;
import androidx.room.*;
@Entity(tableName="bills", indices={@Index("owner")})
public class Bill {
 @PrimaryKey @NonNull public String id = "";
 @NonNull public String owner = "";
 @NonNull public String title = "";
 @NonNull public String date = "";
 public long total = 0;
 @NonNull public String mode = "";
 @NonNull public String sourceReceipt = "";
 @NonNull public String snapshot = "";
 public long created = 0;
}
