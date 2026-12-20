package com.scholarvision.client.mock;

import com.scholarvision.exception.BusinessException;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.springframework.http.HttpStatus.*;

public enum MockScenario {
    NORMAL, SLOW, FAIL_FIRST, ALWAYS_FAIL, EMPTY;

    // 每个模型实例独立保存首调状态；重建实验上下文即重置。
    static final class Behavior {
        private final MockScenario scenario;
        private final long delayMs;
        private final AtomicBoolean first = new AtomicBoolean(true);

        Behavior(MockScenario scenario, long delayMs) {
            if (delayMs < 0 || delayMs > 90000) {
                throw new IllegalArgumentException("模拟延迟应在 0 至 90000 毫秒之间");
            }
            this.scenario = scenario;
            this.delayMs = scenario == SLOW && delayMs == 0 ? 1000 : delayMs;
        }

        boolean emptyOrThrow(String code, String message) {
            try {
                if (delayMs > 0) Thread.sleep(delayMs);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new BusinessException(SERVICE_UNAVAILABLE, "ANALYSIS_INTERRUPTED", "模拟调用已中断");
            }
            if (scenario == ALWAYS_FAIL || (scenario == FAIL_FIRST && first.getAndSet(false))) {
                throw new BusinessException(BAD_GATEWAY, code, message);
            }
            return scenario == EMPTY;
        }
    }
}
