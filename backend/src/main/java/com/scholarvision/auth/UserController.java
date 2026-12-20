package com.scholarvision.auth;

import com.scholarvision.exception.BusinessException;
import jakarta.servlet.http.HttpServletResponse;
import java.sql.Statement;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/user")
class UserController {
    private final JdbcTemplate db;
    private final SessionStore sessions;
    // 将参数版本随摘要保存，便于后续迁移时识别已有口令。
    private static final String FORMAT = "pbkdf2-sha256-600000-s16";
    private final PasswordEncoder encoder = new DelegatingPasswordEncoder(FORMAT, Map.of(FORMAT,
            new Pbkdf2PasswordEncoder("", 16, 600_000,
                    Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256)));
    // 未注册用户也执行同等口令校验，统一返回登录失败。
    private final String dummyHash = encoder.encode(UUID.randomUUID().toString());

    UserController(JdbcTemplate db, SessionStore sessions) {
        this.db = db;
        this.sessions = sessions;
    }

    record User(long id, String username) {}
    record Credentials(String username, String password) {
        String normalized(boolean register) {
            if (username == null || !username.strip().matches("[a-zA-Z0-9_]{3,32}")) {
                throw new BusinessException(BAD_REQUEST, "INVALID_USERNAME", "用户名需为 3 到 32 位字母、数字或下划线");
            }
            if (password == null || password.isBlank() || password.length() > 128 ||
                    (register && password.length() < 12)) {
                throw new BusinessException(BAD_REQUEST, "INVALID_PASSWORD", "请填写密码，注册密码需为 12 到 128 个字符");
            }
            return username.strip().toLowerCase(Locale.ROOT);
        }

        @Override public String toString() { return "账号凭据（已隐藏）"; }
    }

    @PostMapping("/register")
    @ResponseStatus(CREATED)
    User register(@RequestBody Credentials input) {
        String username = input.normalized(true);
        String hash = encoder.encode(input.password());
        var holder = new GeneratedKeyHolder();
        try {
            db.update(connection -> {
                var statement = connection.prepareStatement(
                        "INSERT INTO users(username, password_hash) VALUES (?, ?)", Statement.RETURN_GENERATED_KEYS);
                statement.setString(1, username);
                statement.setString(2, hash);
                return statement;
            }, holder);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(CONFLICT, "USERNAME_TAKEN", "用户名已被使用");
        }
        return new User(holder.getKey().longValue(), username);
    }

    @PostMapping("/login")
    SessionStore.Login login(@RequestBody Credentials input, HttpServletResponse response) {
        String username = input.normalized(false);
        long wait = sessions.retryAfter(username);
        if (wait > 0) {
            response.setHeader("Retry-After", Long.toString(wait));
            throw new BusinessException(TOO_MANY_REQUESTS, "LOGIN_THROTTLED", "登录失败次数过多，请稍后再试");
        }
        record Row(long id, String hash) {}
        var row = db.query("SELECT id, password_hash FROM users WHERE username = ?",
                (rs, i) -> new Row(rs.getLong(1), rs.getString(2)), username)
                .stream().findFirst().orElse(new Row(0, dummyHash));
        if (!encoder.matches(input.password(), row.hash()) || row.id() == 0) {
            sessions.recordFailure(username);
            throw new BusinessException(UNAUTHORIZED, "INVALID_CREDENTIALS", "账号或密码错误");
        }
        return sessions.issue(new User(row.id(), username));
    }

    @PostMapping("/logout")
    @ResponseStatus(NO_CONTENT)
    void logout(@RequestHeader("Authorization") String authorization) {
        sessions.revoke(authorization.substring(7));
    }
}
