package com.vttcaseiro.relay;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * O que o mestre passa pros jogadores: o codigo da mesa ("K7P-Q2X"), se o programa ja sabe qual e a ponte, ou o convite
 * inteiro ("K7P-Q2X@ponte.com"). O link do navegador ("http://ponte.com:55070/?mesa=K7P-Q2X") tambem serve.
 *
 * @param address null = a ponte que o programa ja conhece
 */
public record RelayInvite(String code, Address address) {

    private static final Pattern CODE = Pattern.compile("[A-Z0-9-]{4,16}");
    private static final Pattern HOST = Pattern.compile("[A-Za-z0-9]([A-Za-z0-9.-]{0,251}[A-Za-z0-9])?");
    private static final Pattern LINK = Pattern.compile("(?i)^https?://([^/?#]+)/?\\?(?:[^#]*&)?mesa=([A-Za-z0-9-]+).*$");

    /** Endereco de uma ponte (nome ou IPv4, e a porta). */
    public record Address(String host, int port) {

        /** "ponte.com", "ponte.com:55070", "http://ponte.com:55070/"... Vazio = nao e um endereco. */
        public static Optional<Address> parse(String text) {
            if (text == null) return Optional.empty();
            String t = text.strip().replaceFirst("(?i)^[a-z]+://", "").replaceAll("/+$", "");
            int port = RelayServer.DEFAULT_PORT;
            int colon = t.indexOf(':');
            if (colon >= 0) {
                String p = t.substring(colon + 1);
                if (!p.matches("\\d{1,5}")) return Optional.empty();
                port = Integer.parseInt(p);
                t = t.substring(0, colon);
            }
            if (port < 1 || port > 65535 || !HOST.matcher(t).matches()) return Optional.empty();
            return Optional.of(new Address(t.toLowerCase(Locale.ROOT), port));
        }

        @Override
        public String toString() {
            return port == RelayServer.DEFAULT_PORT ? host : host + ":" + port;
        }
    }

    /** Le um codigo, um convite ou o link do navegador (pode ter espaco sobrando). Vazio = nao e nada disso. */
    public static Optional<RelayInvite> parse(String text) {
        if (text == null) return Optional.empty();
        String t = text.strip();
        Matcher link = LINK.matcher(t);
        String code;
        Address address = null;
        if (link.matches()) {
            // link sem porta = a porta normal de site (a da ponte sempre aparece no link)
            String where = link.group(1);
            if (!where.contains(":")) where += t.regionMatches(true, 0, "https", 0, 5) ? ":443" : ":80";
            address = Address.parse(where).orElse(null);
            if (address == null) return Optional.empty();
            code = link.group(2);
        } else {
            int at = t.indexOf('@');
            code = at < 0 ? t : t.substring(0, at);
            if (at >= 0) {
                address = Address.parse(t.substring(at + 1)).orElse(null);
                if (address == null) return Optional.empty();
            }
        }
        code = code.strip().toUpperCase(Locale.ROOT);
        return CODE.matcher(code).matches() ? Optional.of(new RelayInvite(code, address)) : Optional.empty();
    }

    /** O que copiar pros jogadores: so o codigo se {@code known} (a ponte que vem no programa) for a mesma. */
    public String text(Address known) {
        return address == null || address.equals(known) ? code : code + "@" + address;
    }
}
