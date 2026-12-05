package id.receiptly.app.data;
import androidx.annotation.NonNull;
import androidx.room.*;
@Entity(tableName="baskets", indices={@Index("owner")})
public class Basket {
 @PrimaryKey @NonNull public String id = "";
 @NonNull public String owner = "";
 @NonNull public String name = "";
 public boolean archived = false;
 public long created = 0;
 @NonNull public String matches = "[]";
}
