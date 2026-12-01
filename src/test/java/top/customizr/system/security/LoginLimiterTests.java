package top.customizr.system.security;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class LoginLimiterTests {

    @Test
    void theBlockEndsByItselfAndOneAddressDoesNotBlockAnother() {
        AtomicLong now = new AtomicLong(1_000_000);
        LoginLimiter limiter = new LoginLimiter(now::get);
        for (int i = 0; i < LoginLimiter.MAX_FAILURES; i++) assertTrue(limiter.tryNow("Ana", "ip1"));
        assertFalse(limiter.tryNow(" ana ", "ip1"), "maiusculas e espacos nao furam o limite");
        assertTrue(limiter.tryNow("ana", "ip2"));
        assertTrue(limiter.tryNow(null, "ip1"));
        now.addAndGet(LoginLimiter.BLOCK_MS - 1);
        assertFalse(limiter.tryNow("ana", "ip1"), "insistir bloqueado nao aumenta a espera");
        now.addAndGet(1);
        assertTrue(limiter.tryNow("ana", "ip1"));
        limiter.succeeded("ANA", "ip1");
        for (int i = 0; i < LoginLimiter.MAX_FAILURES; i++) assertTrue(limiter.tryNow("ana", "ip1"));
    }
}
