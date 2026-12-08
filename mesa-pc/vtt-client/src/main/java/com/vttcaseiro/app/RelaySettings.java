package com.vttcaseiro.app;

import com.vttcaseiro.relay.RelayInvite;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Properties;

/**
 * Qual ponte usar. A que vem no programa fica em {@code /ponte-padrao.properties} (o endereco e publico; a CHAVE dos
 * mestres nunca vai la: cada mestre digita a dele, e ela fica so neste computador).
 */
public final class RelaySettings {

    private static final String ADDRESS = "ponte.endereco";
    private static final String KEY = "ponte.chave";
    private static final String AUTO = "ponte.automatica";
    private static final String LAST = "ponte.ultima";

    private RelaySettings() {
    }

    /** A ponte que vem no programa (vazio enquanto nao houver uma). */
    public static Optional<RelayInvite.Address> builtIn() {
        try (InputStream in = RelaySettings.class.getResourceAsStream("/ponte-padrao.properties")) {
            if (in == null) return Optional.empty();
            Properties p = new Properties();
            p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            return RelayInvite.Address.parse(p.getProperty("endereco", ""));
        } catch (IOException | IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    /**
     * O servidor online onde a mesa do mestre roda: o do programa (um endereco antigo digitado aqui nao vale, senao a
     * mesa ia pra um lugar que nem existe mais); sem ele, o digitado.
     */
    public static Optional<RelayInvite.Address> forCloud() {
        return builtIn().or(() -> RelayInvite.Address.parse(AppSettings.getString(ADDRESS, "")));
    }

    /** Onde o mestre abre a mesa: o que ele digitou; senao, a do programa. */
    public static Optional<RelayInvite.Address> forHosting() {
        return RelayInvite.Address.parse(AppSettings.getString(ADDRESS, "")).or(RelaySettings::builtIn);
    }

    /** Onde procurar um codigo sozinho: a do programa; senao, a ultima usada neste computador. */
    public static Optional<RelayInvite.Address> forJoining() {
        return builtIn().or(() -> RelayInvite.Address.parse(AppSettings.getString(LAST, "")))
                .or(() -> RelayInvite.Address.parse(AppSettings.getString(ADDRESS, "")));
    }

    /** Entrou por esta ponte: da proxima vez basta o codigo. */
    public static void rememberJoined(RelayInvite.Address address) {
        AppSettings.setString(LAST, address.toString());
    }

    public static String key() {
        return AppSettings.getString(KEY, "");
    }

    public static boolean automatic() {
        return AppSettings.getBool(AUTO, true);
    }

    /** Guarda o que o mestre escolheu ({@code address} vazio = a ponte que vem no programa). */
    public static void save(String address, String key, boolean automatic) {
        String a = RelayInvite.Address.parse(address).map(RelayInvite.Address::toString).orElse("");
        boolean same = builtIn().map(b -> b.toString().equals(a)).orElse(false);
        AppSettings.setString(ADDRESS, a.isEmpty() || same ? null : a);
        AppSettings.setString(KEY, key == null || key.isBlank() ? null : key.strip());
        AppSettings.setBool(AUTO, automatic);
    }

    /** Pra onde ir, ou o que falta. {@code relayCode} vazio = direto pelo endereco. */
    public record Target(String host, String port, String relayCode, String problem) {
    }

    /**
     * Decide o caminho de quem vai entrar: com codigo ou convite, pela ponte; sem, direto pelo endereco. Codigo sozinho
     * sem nenhuma ponte conhecida usa o endereco digitado (como sempre foi).
     */
    public static Target target(String codeText, String host, String port, RelayInvite.Address known) {
        String h = host == null ? "" : host.strip(), p = port == null ? "" : port.strip();
        if (codeText == null || codeText.isBlank()) {
            return new Target(h, p, "", h.isEmpty() ? "Digite o código que o mestre passou, ou o endereço da mesa." : null);
        }
        Optional<RelayInvite> invite = RelayInvite.parse(codeText);
        if (invite.isEmpty()) return new Target(h, p, "", "Esse código não parece certo. Exemplos: K7P-Q2X ou K7P-Q2X@ponte.com");
        String code = invite.get().code();
        RelayInvite.Address a = invite.get().address() != null ? invite.get().address() : known;
        if (a != null) return new Target(a.host(), String.valueOf(a.port()), code, null);
        if (h.isEmpty()) {
            return new Target(h, p, code, "Falta o endereço da ponte. Peça o convite inteiro ao mestre (CÓDIGO@endereço) "
                    + "ou digite o endereço abaixo.");
        }
        return new Target(h, "55055".equals(p) ? "55070" : p, code, null);
    }
}
