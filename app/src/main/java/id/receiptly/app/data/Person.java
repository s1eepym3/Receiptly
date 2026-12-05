package id.receiptly.app.data;
import androidx.annotation.NonNull;
import androidx.room.*;
@Entity(tableName="people", indices={@Index("owner"), @Index("billId")}, foreignKeys=@ForeignKey(entity=Bill.class, parentColumns="id", childColumns="billId", onDelete=ForeignKey.CASCADE))
public class Person {
 @PrimaryKey @NonNull public String id = "";
 @NonNull public String owner = "";
 @NonNull public String billId = "";
 @NonNull public String name = "";
 public long amount = 0;
 public boolean paid = false;
 public int position = 0;
}
