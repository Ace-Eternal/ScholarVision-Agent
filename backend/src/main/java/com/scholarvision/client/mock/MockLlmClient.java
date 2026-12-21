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
    private final MockScenario.Behavior behavior;

    public MockLlmClient(ModelCalls calls, @Value("${scholarvision.mock.fail-llm:false}") boolean fail,
                         @Value("${scholarvision.mock.llm.delay-ms:${scholarvision.mock.delay-ms:0}}") long delayMs,
                         @Value("${scholarvision.mock.llm.scenario:NORMAL}") MockScenario scenario) {
        this.calls = calls;
        behavior = new MockScenario.Behavior(fail ? MockScenario.ALWAYS_FAIL : scenario, delayMs);
    }

    @Override
    public String generate(String prompt) {
        ModelCalls.current(calls).recordLlm();
        if (behavior.emptyOrThrow("LLM_FAILED", "模拟模型生成失败")) return "";
        return "模拟结果：本地模型已收到 " + prompt.length()
                + " 个字符的提示词，包含演讲稿、论文全文和问题。未执行真实推理，请展开提示词核对输入。";
    }
}
