package com.scholarvision;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scholarvision.service.ReportTimings;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

// 只在实验测试进程导出计时，普通应用的成功与错误响应均保持不变。
@Profile("benchmark")
@RestControllerAdvice
class BenchmarkAdvice implements ResponseBodyAdvice<Object> {
    private final ReportTimings timings;
    private final ObjectMapper json;

    BenchmarkAdvice(ReportTimings timings, ObjectMapper json) {
        this.timings = timings;
        this.json = json;
    }

    @Override
    public boolean supports(MethodParameter method, Class<? extends HttpMessageConverter<?>> converter) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter method, MediaType type,
                                  Class<? extends HttpMessageConverter<?>> converter,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        String id = request.getHeaders().getFirst("X-Request-Id");
        if (id == null) return body;
        try {
            String data = json.writeValueAsString(timings.snapshot());
            response.getHeaders().set("X-Request-Id", id);
            response.getHeaders().set("X-Report-Timings", data);
            LoggerFactory.getLogger(BenchmarkAdvice.class).info("请求 {} 阶段耗时 {}", id, data);
            return body;
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
