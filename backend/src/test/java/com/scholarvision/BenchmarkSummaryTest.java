package com.scholarvision;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.assertj.core.api.Assertions.*;

class BenchmarkSummaryTest {
    @Test
    void ignoresMissingStagesWithoutDiscardingZero() {
        var json = new ObjectMapper();
        var zero = json.createObjectNode().put("ms", 0);
        var missing = json.createObjectNode().putNull("ms");
        var slow = json.createObjectNode().put("ms", 10);
        assertThat(BenchmarkSummary.median(List.of(slow, missing, zero), "ms")).isEqualTo(5);
        assertThat(BenchmarkSummary.median(List.of(slow, missing, zero, slow), "ms")).isEqualTo(10);
        assertThat(BenchmarkSummary.median(List.of(missing), "ms")).isNaN();
    }

    @Test
    void rejectsModelCredentialsBeforeStartup() {
        var env = new MockEnvironment().withProperty("SV_ASR_API_KEY", "dummy");
        assertThatIllegalStateException().isThrownBy(() -> BenchmarkIT.requireMockEnvironment(env))
                .withMessageContaining("SV_ASR_API_KEY").withMessageNotContaining("dummy");
    }
}
