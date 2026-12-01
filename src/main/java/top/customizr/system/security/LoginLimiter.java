package top.customizr.system.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Limite de senhas erradas: {@link #MAX_FAILURES} seguidas pra mesma conta, vindas do mesmo endereco, param por
 * {@link #BLOCK_MS}. A conta entra na chave porque atras de um tunel (ngrok) todo mundo chega com o mesmo endereco:
 * quem erra a senha de uma conta nao bloqueia as outras. Fica so na memoria (some quando o servidor reinicia).
 */
@Component
public class LoginLimiter {
    public static final int MAX_FAILURES = 10;
    public static final long BLOCK_MS = 5 * 60_000L;
    static final int MAX_KEYS = 10_000;

    private record Tries(int count, long lastAt) {
    }

    private final Map<String, Tries> byKey = new LinkedHashMap<>(16, 0.75f, true);
    private final LongSupplier clock;

    @Autowired
    public LoginLimiter() {
        this(System::currentTimeMillis);
    }

    LoginLimiter(LongSupplier clock) {
        this.clock = clock;
    }

    private static String key(String username, String address) {
        String name = username == null ? "" : username.strip().toLowerCase(Locale.ROOT);
        return (name.length() > 100 ? name.substring(0, 100) : name) + "|" + address;
    }

    /** Conta a tentativa ANTES de conferir a senha (varias ao mesmo tempo nao furam o limite). false = bloqueado. */
    public synchronized boolean tryNow(String username, String address) {
        long now = clock.getAsLong();
        String key = key(username, address);
        Tries t = byKey.get(key);
        if (t != null && now - t.lastAt() >= BLOCK_MS) t = null;
        if (t != null && t.count() >= MAX_FAILURES) return false; // (tentar bloqueado nao aumenta a espera)
        byKey.put(key, new Tries(t == null ? 1 : t.count() + 1, now));
        if (byKey.size() > MAX_KEYS) byKey.remove(byKey.keySet().iterator().next()); // o mais antigo sai
        return true;
    }

    /** Senha certa: zera. */
    public synchronized void succeeded(String username, String address) {
        byKey.remove(key(username, address));
    }
}
