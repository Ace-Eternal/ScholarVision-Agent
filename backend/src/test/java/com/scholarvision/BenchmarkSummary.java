package com.scholarvision;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

final class BenchmarkSummary {
    private static final List<String> STAGES = List.of("httpMs", "serviceMs", "storageMs",
            "audioExtractMs", "asrMs", "pdfExtractMs", "promptBuildMs", "llmMs", "dbInsertMs");

    // 只对实际执行过的阶段取中位数。
    static double median(List<ObjectNode> rows, String field) {
        var values = rows.stream().filter(r -> r.path(field).isNumber())
                .mapToDouble(r -> r.get(field).asDouble()).sorted().toArray();
        int n = values.length;
        return n == 0 ? Double.NaN : (values[(n - 1) / 2] + values[n / 2]) / 2;
    }

    private static int sum(List<ObjectNode> rows, String key) {
        return rows.stream().mapToInt(r -> r.get(key).asInt()).sum();
    }

    static void write(Path out, List<ObjectNode> rows) throws IOException {
        var groups = rows.stream().filter(r -> !r.path("warmup").asBoolean())
                .collect(Collectors.groupingBy(r -> r.get("group").asText(), LinkedHashMap::new, Collectors.toList()));
        String header = "组别,请求,成功,成功率,ASR尝试,LLM尝试,付费尝试," + String.join(",", STAGES);
        var csv = new StringBuilder(header).append("\n");
        for (var entry : groups.entrySet()) {
            var group = entry.getValue();
            long ok = group.stream().filter(r -> r.get("success").asBoolean()).count();
            csv.append(String.format(Locale.ROOT, "%s,%d,%d,%.1f%%,%d,%d,%d", entry.getKey(), group.size(),
                    ok, 100.0 * ok / group.size(), sum(group, "asrCalls"), sum(group, "llmCalls"), sum(group, "paidCalls")));
            for (String key : STAGES) {
                double ms = median(group, key);
                csv.append(',').append(Double.isNaN(ms) ? "—" : String.format(Locale.ROOT, "%.2f", ms));
            }
            csv.append("\n");
        }
        Files.writeString(out.resolve("summary.csv"), "\ufeff" + csv);
        StringBuilder md = new StringBuilder("# V0.2b 本地模拟实验 · Codex · " + out.getFileName() + "\n\n");
        md.append("时间列为中位数（毫秒），不含预热。异常组保留失败请求，未执行阶段不参与计算。真实模型质量未验证。\n\n");
        md.append(csv.toString().replace(",", "|").replace(header.replace(",", "|"),
                header.replace(",", "|") + "\n" + "---|".repeat(STAGES.size() + 6) + "---"));
        for (String key : List.of("httpMs", "llmMs")) {
            double delta = median(groups.get("delay-1000"), key) - median(groups.get("delay-200"), key);
            md.append(String.format(Locale.ROOT, "\n%s 中位数差 %.2f ms，较预期 800 ms 偏差 %+.2f ms。%s\n",
                    key, delta, delta - 800, Math.abs(delta - 800) > 160 ? "建议排查波动。" : ""));
        }
        Files.writeString(out.resolve("summary.md"), md);
    }
}
