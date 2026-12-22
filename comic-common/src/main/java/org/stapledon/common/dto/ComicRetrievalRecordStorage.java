package org.stapledon.common.dto;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import lombok.Data;

/**
 * Container for retrieval records, used for JSON serialization.
 */
@Data
public class ComicRetrievalRecordStorage {
    private OffsetDateTime lastUpdated;

    private List<ComicRetrievalRecord> records;

    public ComicRetrievalRecordStorage() {
        this.lastUpdated = OffsetDateTime.now(ZoneOffset.UTC);
        this.records = new ArrayList<>();
    }
}
