package com.scholarvision.client;

import org.springframework.stereotype.Component;
import org.springframework.web.context.annotation.RequestScope;

// 每个 HTTP 请求单独计数，包含失败的调用尝试
@Component
@RequestScope
public class ModelCalls {
    private int asr;
    private int llm;

    public void recordAsr() {
        asr++;
    }

    public void recordLlm() {
        llm++;
    }

    public record Counts(int asr, int llm) {}

    public Counts snapshot() {
        return new Counts(asr, llm);
    }
}
