package com.vttcaseiro.relay;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Chave da ponte: so quem tem ela abre mesa la (os jogadores nao precisam). Ela nunca passa pela rede: a ponte manda
 * um desafio novo a cada vez e o programa do mestre devolve uma prova (HMAC), que so vale pra aquele desafio, aquele
 * codigo e aquele segredo de mesa.
 */
public final class RelayKey {

    /** Tamanho minimo (o instalador gera uma bem maior). */
    public static final int MIN_LENGTH = 16;

    private RelayKey() {
    }

    static String newChallenge() {
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    static String prove(String key, String challenge, String code, String secret) {
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(("customizr-ponte:" + challenge + ":" + code + ":" + secret)
                    .getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** Compara sem dar pista pelo tempo. */
    static boolean same(String a, String b) {
        return a != null && b != null
                && MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
