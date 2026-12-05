package id.receiptly.app.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
    tableName = "reconciliations",
    indices = {
        @Index("owner"),
        @Index("basketId"),
        @Index("receiptId"),
        @Index(value = {"owner", "activeReceiptKey"}, unique = true)
    }
)
public class Reconciliation {
    @PrimaryKey
    @NonNull
    public String id = "";

    @NonNull
    public String owner = "";

    @NonNull
    public String basketId = "";

    @NonNull
    public String receiptId = "";

    @Nullable
    public String activeReceiptKey = null;

    @NonNull
    public String status = "ACTIVE";

    @NonNull
    public String sourceState = "CURRENT";

    @NonNull
    public String sourceRevision = "";

    @NonNull
    public String merchantSnapshot = "";

    @NonNull
    public String receiptDateSnapshot = "";

    public long receiptTotalSnapshot = 0;

    public int matchedCount = 0;

    public long matchedActualTotal = 0;

    public long additionalActualTotal = 0;

    public long comparableActualTotal = 0;

    public long comparableEstimateTotal = 0;

    public int comparableCount = 0;

    public int excludedLineCount = 0;

    @NonNull
    public String payload = "{}";

    public long confirmedAt = 0;

    @Nullable
    public Long undoneAt = null;

    public long updatedAt = 0;
}
