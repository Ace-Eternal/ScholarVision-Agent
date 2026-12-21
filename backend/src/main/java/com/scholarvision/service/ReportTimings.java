package com.scholarvision.service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.web.context.annotation.RequestScope;

@Component
@RequestScope
public class ReportTimings {
    private final Map<String, Double> stages = new LinkedHashMap<>();

    public ReportTimings() {
        // 未运行的阶段保留空值，避免被计入零耗时样本。
        for (String key : new String[]{"serviceMs", "storageMs", "audioExtractMs", "asrMs",
                "pdfExtractMs", "promptBuildMs", "llmMs", "dbInsertMs"}) {
            stages.put(key, null);
        }
    }

    public <T> T measure(String stage, Supplier<T> action) {
        long start = System.nanoTime();
        try {
            return action.get();
        } finally {
            stages.put(stage, (System.nanoTime() - start) / 1_000_000.0);
        }
    }

    public Map<String, Double> snapshot() {
        return new LinkedHashMap<>(stages);
    }

    public void merge(ReportTimings branch) {
        branch.stages.forEach((key, value) -> {
            if (value != null) stages.put(key, value);
        });
    }
}
