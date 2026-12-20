package com.scholarvision.exception;

import com.scholarvision.client.ModelCalls;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.HttpMediaTypeNotSupportedException;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private final ModelCalls calls;

    public GlobalExceptionHandler(ModelCalls calls) {
        this.calls = calls;
    }

    public record Failure(String code, String message, ModelCalls.Counts calls) {}

    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    ResponseEntity<Failure> invalidJson() {
        return ResponseEntity.badRequest().body(new Failure("INVALID_JSON", "请求内容格式错误", calls.snapshot()));
    }

    @ExceptionHandler({DataAccessException.class, org.springframework.transaction.TransactionException.class})
    ResponseEntity<Failure> databaseError() {
        return ResponseEntity.internalServerError()
                .body(new Failure("DATABASE_ERROR", "数据库操作异常，请检查连接并刷新历史记录", calls.snapshot()));
    }

    @ExceptionHandler(BusinessException.class)
    ResponseEntity<Failure> handle(BusinessException error) {
        return ResponseEntity.status(error.status).body(new Failure(error.code, error.getMessage(), calls.snapshot()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<Failure> tooLarge() {
        return ResponseEntity.status(413).body(new Failure("FILE_TOO_LARGE", "文件或请求超过上传限制", calls.snapshot()));
    }

    @ExceptionHandler(MultipartException.class)
    ResponseEntity<Failure> malformed() {
        return ResponseEntity.badRequest().body(new Failure("INVALID_UPLOAD", "上传内容不完整，请重新选择文件", calls.snapshot()));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<Failure> unsupported() {
        return ResponseEntity.status(415).body(new Failure("UNSUPPORTED_FILE_TYPE", "请使用 multipart/form-data 上传", calls.snapshot()));
    }
}
