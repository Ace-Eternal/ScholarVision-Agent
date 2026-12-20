package com.scholarvision.client.mock;

import com.scholarvision.client.LlmClient;
import com.scholarvision.client.ModelCalls;
import com.scholarvision.exception.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import static org.springframework.http.HttpStatus.*;

@Component
public class MockLlmClient implements LlmClient {
    private final ModelCalls calls;
    private final boolean fail;
    private final long delayMs;

    public MockLlmClient(ModelCalls calls, @Value("${scholarvision.mock.fail-llm:false}") boolean fail,
                         @Value("${scholarvision.mock.delay-ms:0}") long delayMs) {
        if (delayMs < 0 || delayMs > 90000) throw new IllegalArgumentException("模拟延迟应在 0 至 90000 毫秒之间");
        this.calls = calls;
        this.fail = fail;
        this.delayMs = delayMs;
    }

    @Override
    public String generate(String prompt) {
        calls.recordLlm();
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BusinessException(SERVICE_UNAVAILABLE, "ANALYSIS_INTERRUPTED", "模拟生成已中断");
        }
        if (fail) throw new BusinessException(BAD_GATEWAY, "LLM_FAILED", "模拟模型生成失败");
        return "模拟结果：本地模型已收到 " + prompt.length()
                + " 个字符的提示词，包含演讲稿、论文全文和问题。未执行真实推理，请展开提示词核对输入。";
    }
}
