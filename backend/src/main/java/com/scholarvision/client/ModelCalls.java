package com.scholarvision.client;

import java.util.function.Consumer;
import org.springframework.stereotype.Component;
import org.springframework.web.context.annotation.RequestScope;

// 每个 HTTP 请求单独计数，包含失败的调用尝试
@Component
@RequestScope
public class ModelCalls {
    // 后台任务没有 HTTP 请求作用域，复用线程前释放该任务的计数器。
    private static final ThreadLocal<ModelCalls> TASK = new ThreadLocal<>();

    public static void inTask(Runnable action) {
        new ModelCalls().runWithCounters(action);
    }

    // 在总控线程解析请求作用域代理，只传递计数器本身。
    public Consumer<Runnable> counters() {
        return this::runWithCounters;
    }

    private void runWithCounters(Runnable action) {
        var previous = TASK.get();
        TASK.set(this);
        try {
            action.run();
        } finally {
            if (previous == null) TASK.remove();
            else TASK.set(previous);
        }
    }

    public static ModelCalls current(ModelCalls request) {
        var task = TASK.get();
        return task == null ? request : task;
    }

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
