package com.vttcaseiro.relay;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * Limites por endereco numa ponte aberta pra internet: conexoes ao mesmo tempo e chutes (de codigo de mesa e da chave
 * dos mestres). Codigo errado so conta quando e DIFERENTE dos anteriores: quem espera a mesa abrir fica repetindo o
 * mesmo codigo, e isso nao e chute.
 */
final class RelayLimits {

    /** Conexoes que ainda nao disseram o que querem, por endereco. */
    static final int MAX_WAITING_PER_IP = 60;
    /** Jogadores (e pedidos do navegador) ao mesmo tempo, por endereco: uma casa inteira cabe. */
    static final int MAX_PLAYERS_PER_IP = 60;
    static final int MAX_WRONG_CODES = 20;
    static final int MAX_WRONG_KEYS = 10;
    static final long WINDOW_MS = 10 * 60_000L;
    static final long BLOCK_MS = 5 * 60_000L;
    static final int MAX_ADDRESSES = 20_000;

    private static final class Guesses {
        long firstAt;
        long blockedUntil;
        final Set<String> codes = new HashSet<>();
        int keys;
    }

    private final Map<String, Integer> waiting = new HashMap<>();
    private final Map<String, Integer> players = new HashMap<>();
    private final Map<String, Guesses> guesses = new HashMap<>();
    private final LongSupplier clock;

    RelayLimits(LongSupplier clock) {
        this.clock = clock;
    }

    /** De quem e a conexao. No IPv6 uma casa tem muitos enderecos: vale o comeco (/64), que e um so por casa. */
    static String addressOf(InetAddress address) {
        if (address == null) return "?";
        if (!(address instanceof Inet6Address)) return address.getHostAddress();
        byte[] b = address.getAddress();
        StringBuilder out = new StringBuilder("v6:");
        for (int i = 0; i < 8; i++) out.append(String.format("%02x", b[i]));
        return out.toString();
    }

    private static boolean enter(Map<String, Integer> map, String ip, int max) {
        int now = map.getOrDefault(ip, 0);
        if (now >= max) return false;
        map.put(ip, now + 1);
        return true;
    }

    private static void leave(Map<String, Integer> map, String ip) {
        map.computeIfPresent(ip, (k, v) -> v <= 1 ? null : v - 1);
    }

    synchronized boolean startWaiting(String ip) {
        return enter(waiting, ip, MAX_WAITING_PER_IP);
    }

    synchronized void stopWaiting(String ip) {
        leave(waiting, ip);
    }

    synchronized boolean playerIn(String ip) {
        return enter(players, ip, MAX_PLAYERS_PER_IP);
    }

    synchronized void playerOut(String ip) {
        leave(players, ip);
    }

    synchronized boolean isBlocked(String ip) {
        Guesses g = guesses.get(ip);
        return g != null && clock.getAsLong() < g.blockedUntil;
    }

    synchronized void wrongCode(String ip, String code) {
        Guesses g = guessesOf(ip);
        g.codes.add(code);
        if (g.codes.size() >= MAX_WRONG_CODES) block(g);
    }

    synchronized void wrongKey(String ip) {
        Guesses g = guessesOf(ip);
        if (++g.keys >= MAX_WRONG_KEYS) block(g);
    }

    private void block(Guesses g) {
        g.blockedUntil = clock.getAsLong() + BLOCK_MS;
        g.codes.clear();
        g.keys = 0;
    }

    private Guesses guessesOf(String ip) {
        long now = clock.getAsLong();
        if (guesses.size() >= MAX_ADDRESSES && !guesses.containsKey(ip)) {
            cleanUp();
            if (guesses.size() >= MAX_ADDRESSES) guesses.clear(); // memoria limitada vem primeiro
        }
        Guesses g = guesses.computeIfAbsent(ip, k -> {
            Guesses n = new Guesses();
            n.firstAt = now;
            return n;
        });
        if (now - g.firstAt > WINDOW_MS) {
            g.firstAt = now;
            g.codes.clear();
            g.keys = 0;
        }
        return g;
    }

    /** Esquece quem nao erra ha tempo. */
    synchronized void cleanUp() {
        long now = clock.getAsLong();
        for (Iterator<Guesses> it = guesses.values().iterator(); it.hasNext(); ) {
            Guesses g = it.next();
            if (now >= g.blockedUntil && now - g.firstAt > WINDOW_MS) it.remove();
        }
    }
}
