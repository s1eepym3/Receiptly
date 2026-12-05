package id.receiptly.app.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
    tableName = "product_assignments",
    indices = {
        @Index("owner"),
        @Index("groupId"),
        @Index("receiptId"),
        @Index("receiptItemId"),
        @Index(value = {"owner", "receiptItemId"}, unique = true)
    },
    foreignKeys = {
        @ForeignKey(
            entity = ProductGroup.class,
            parentColumns = "id",
            childColumns = "groupId",
            onDelete = ForeignKey.CASCADE
        ),
        @ForeignKey(
            entity = Receipt.class,
            parentColumns = "id",
            childColumns = "receiptId",
            onDelete = ForeignKey.CASCADE
        ),
        @ForeignKey(
            entity = ReceiptItem.class,
            parentColumns = "id",
            childColumns = "receiptItemId",
            onDelete = ForeignKey.CASCADE
        )
    }
)
public class ProductAssignment {
    @PrimaryKey
    @NonNull
    public String id = "";

    @NonNull
    public String owner = "";

    @NonNull
    public String groupId = "";

    @NonNull
    public String receiptId = "";

    @NonNull
    public String receiptItemId = "";

    public long createdAt = 0;
}
