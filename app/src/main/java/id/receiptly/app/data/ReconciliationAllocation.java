package id.receiptly.app.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
    tableName = "reconciliation_allocations",
    indices = {
        @Index("owner"),
        @Index("reconciliationId"),
        @Index("basketId"),
        @Index("basketItemId"),
        @Index(value = {"owner", "activeLineKey"}, unique = true)
    },
    foreignKeys = @ForeignKey(
        entity = Reconciliation.class,
        parentColumns = "id",
        childColumns = "reconciliationId",
        onDelete = ForeignKey.CASCADE
    )
)
public class ReconciliationAllocation {
    @PrimaryKey
    @NonNull
    public String id = "";

    @NonNull
    public String owner = "";

    @NonNull
    public String reconciliationId = "";

    @NonNull
    public String basketId = "";

    @Nullable
    public String basketItemId = null;

    @NonNull
    public String receiptId = "";

    @NonNull
    public String receiptItemId = "";

    @Nullable
    public String activeLineKey = null;

    @NonNull
    public String allocationType = "MATCHED";

    @NonNull
    public String receiptItemNameSnapshot = "";

    @NonNull
    public String basketItemNameSnapshot = "";

    @NonNull
    public String unitSnapshot = "";

    public long receiptQtyMilliSnapshot = 0;

    public long receiptAmountSnapshot = 0;

    public long matchedQtyMilli = 0;

    public long matchedAmount = 0;

    public long additionalQtyMilli = 0;

    public long additionalAmount = 0;

    public long plannedQtyMilliSnapshot = 0;

    @Nullable
    public Long plannedUnitPriceSnapshot = null;

    @NonNull
    public String plannedPriceSourceSnapshot = "";

    @Nullable
    public Long comparableEstimateAmount = null;

    public int position = 0;
}
