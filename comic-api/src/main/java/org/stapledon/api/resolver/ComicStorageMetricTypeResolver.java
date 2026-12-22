package org.stapledon.api.resolver;

import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;
import org.stapledon.api.dto.metrics.ComicStorageMetricView;
import org.stapledon.metrics.dto.YearlyStorageMetrics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;

/**
 * Schema mappings for the ComicStorageMetric GraphQL type.
 * Converts internal storageByYear Map to the yearlyBreakdown list.
 */
@Slf4j
@Controller
public class ComicStorageMetricTypeResolver {

    /**
     * Convert storageByYear Map to yearlyBreakdown List.
     */
    @SchemaMapping(typeName = "ComicStorageMetric", field = "yearlyBreakdown")
    public List<Map<String, Object>> yearlyBreakdown(ComicStorageMetricView comic) {
        Map<String, YearlyStorageMetrics> storageByYear = comic.storageByYear();
        if (storageByYear == null) {
            return Collections.emptyList();
        }
        List<Map<String, Object>> result = new ArrayList<>(storageByYear.size());
        for (Map.Entry<String, YearlyStorageMetrics> entry : storageByYear.entrySet()) {
            Map<String, Object> yearly = new LinkedHashMap<>();
            try {
                yearly.put("year", Integer.parseInt(entry.getKey()));
            } catch (NumberFormatException _) {
                log.debug("Storage metrics for comic {} have a non-numeric year key '{}'; reporting it as year 0", comic.comicName(), entry.getKey());
                yearly.put("year", 0);
            }
            yearly.put("bytes", (double) entry.getValue().getStorageBytes());
            yearly.put("imageCount", entry.getValue().getImageCount());
            result.add(yearly);
        }
        return result;
    }
}
