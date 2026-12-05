package id.receiptly.app.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
    tableName = "product_groups",
    indices = {
        @Index("owner")
    }
)
public class ProductGroup {
    @PrimaryKey
    @NonNull
    public String id = "";

    @NonNull
    public String owner = "";

    @NonNull
    public String displayName = "";

    @NonNull
    public String brand = "";

    @NonNull
    public String variant = "";

    @NonNull
    public String packageSize = "";

    @NonNull
    public String unit = "";

    public long createdAt = 0;

    public long updatedAt = 0;
}
