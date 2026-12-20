package com.scholarvision;

import com.scholarvision.client.ModelCalls;
import com.scholarvision.client.mock.MockLlmClient;
import com.scholarvision.exception.BusinessException;
import org.junit.jupiter.api.Test;
import static com.scholarvision.client.mock.MockScenario.*;
import static org.assertj.core.api.Assertions.*;

class MockScenarioTest {
    @Test
    void firstFailureResetsWithInstance() {
        var calls = new ModelCalls();
        for (int i = 0; i < 2; i++) {
            var llm = new MockLlmClient(calls, false, 0, FAIL_FIRST);
            assertThatThrownBy(() -> llm.generate("问题")).isInstanceOf(BusinessException.class);
            assertThat(llm.generate("问题")).contains("模拟结果");
        }
        assertThat(calls.snapshot().llm()).isEqualTo(4);
    }

    @Test
    void delayBoundsAndEmptyResponse() {
        var calls = new ModelCalls();
        for (long delay : new long[]{-1, 90001}) {
            assertThatIllegalArgumentException().isThrownBy(() -> new MockLlmClient(calls, false, delay, SLOW));
        }
        assertThat(new MockLlmClient(calls, false, 0, EMPTY).generate("问题")).isEmpty();
        var slow = new MockLlmClient(calls, false, 20, SLOW);
        long start = System.nanoTime();
        assertThat(slow.generate("问题")).isNotBlank();
        assertThat(System.nanoTime() - start).isGreaterThanOrEqualTo(19_000_000L);
    }
}
