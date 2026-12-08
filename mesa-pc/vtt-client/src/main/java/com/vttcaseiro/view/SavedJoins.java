package com.vttcaseiro.view;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Mesas online em que voce ja entrou: o caminho (codigo da ponte ou endereco), o nome, o papel e a senha da mesa ficam
 * guardados na pasta local daquela mesa (dentro de .online), entao da proxima vez e so clicar nela na tela inicial,
 * sem pedir o codigo de novo. A senha de MESTRE nunca e guardada (pergunta na hora).
 */
public final class SavedJoins {
    static final String FILE = "entrada.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private SavedJoins() {
    }

    /** Uma mesa salva: a pasta local, o nome que aparece no cartao e como entrar. */
    public record Saved(Path folder, String label, MesaSelectorView.JoinRequest request, long lastUsed) {
    }

    /** O que vai pro arquivo (sem a senha de mestre). */
    private record Stored(String label, String playerName, String host, String port, String relayCode,
                          String tablePassword, boolean tls, boolean asGm, boolean spectator, long lastUsed) {
    }

    /** Guarda (ou atualiza) como entrar nesta mesa; o nome dado pelo jogador continua o mesmo. */
    public static void save(Path folder, MesaSelectorView.JoinRequest req) {
        if (folder == null || req == null) return;
        String label = read(folder).map(Saved::label).orElse(defaultLabel(req));
        write(folder, label, req);
    }

    /** Esta mesa ja esta na lista? (so entra nela depois de conectar de verdade) */
    public static boolean isSaved(Path folder) {
        return folder != null && read(folder).isPresent();
    }

    /** Troca o nome que aparece no cartao. */
    public static void rename(Path folder, String label) {
        read(folder).ifPresent(s -> write(folder, label == null || label.isBlank() ? defaultLabel(s.request()) : label.strip(),
                s.request(), s.lastUsed()));
    }

    /** Tira da lista (a copia local da mesa continua na pasta escondida). */
    public static void forget(Path folder) throws IOException {
        Files.deleteIfExists(folder.resolve(FILE));
    }

    /** Todas as mesas salvas dentro de base/.online, a usada por ultimo primeiro. */
    public static List<Saved> list(Path baseFolder) {
        Path online = baseFolder.resolve(MesaSelectorView.ONLINE_DIR);
        List<Saved> out = new ArrayList<>();
        if (!Files.isDirectory(online)) return out;
        try (Stream<Path> dirs = Files.list(online)) {
            dirs.filter(Files::isDirectory).forEach(d -> read(d).ifPresent(out::add));
        } catch (IOException ignored) {
            // pasta sumiu ou sem permissao: lista vazia
        }
        out.sort(Comparator.comparingLong(Saved::lastUsed).reversed());
        return out;
    }

    /** Nome inicial: "Mesa K7P-Q2X" (ponte) ou "Mesa 100.64.0.5" (endereco). */
    static String defaultLabel(MesaSelectorView.JoinRequest req) {
        if (req.relayCode() != null && !req.relayCode().isBlank()) return "Mesa " + req.relayCode().strip();
        return "Mesa " + (req.host() == null ? "" : req.host().strip());
    }

    /** "jogador · ponte K7P-Q2X" */
    public static String describe(MesaSelectorView.JoinRequest r) {
        String role = r.asGm() ? "mestre" : r.spectator() ? "espectador" : "jogador";
        String where = r.relayCode() != null && !r.relayCode().isBlank() ? "ponte " + r.relayCode().strip()
                : r.host() + ":" + r.port();
        return r.playerName() + " (" + role + ")  ·  " + where;
    }

    static java.util.Optional<Saved> read(Path folder) {
        Path f = folder.resolve(FILE);
        if (!Files.isRegularFile(f)) return java.util.Optional.empty();
        try {
            Stored s = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), Stored.class);
            if (s == null || s.playerName() == null || s.playerName().isBlank()) return java.util.Optional.empty();
            boolean hasCode = s.relayCode() != null && !s.relayCode().isBlank();
            boolean hasHost = s.host() != null && !s.host().isBlank();
            if (!hasCode && !hasHost) return java.util.Optional.empty();
            MesaSelectorView.JoinRequest req = new MesaSelectorView.JoinRequest(s.playerName(), s.host(), s.port(),
                    s.relayCode(), s.tablePassword() == null ? "" : s.tablePassword(), s.tls(), s.asGm(), "", s.spectator());
            String label = s.label() == null || s.label().isBlank() ? defaultLabel(req) : s.label();
            return java.util.Optional.of(new Saved(folder, label, req, s.lastUsed()));
        } catch (IOException | RuntimeException ex) {
            return java.util.Optional.empty();
        }
    }

    private static void write(Path folder, String label, MesaSelectorView.JoinRequest req) {
        write(folder, label, req, System.currentTimeMillis());
    }

    private static void write(Path folder, String label, MesaSelectorView.JoinRequest req, long when) {
        Stored s = new Stored(label, req.playerName(), req.host(), req.port(), req.relayCode(), req.tablePassword(),
                req.tls(), req.asGm(), req.spectator(), when);
        try {
            Files.createDirectories(folder);
            Path tmp = folder.resolve(FILE + ".tmp");
            Files.writeString(tmp, GSON.toJson(s), StandardCharsets.UTF_8);
            Files.move(tmp, folder.resolve(FILE), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException ignored) {
            // nao conseguiu guardar: so nao aparece na lista; entrar funciona do mesmo jeito
        }
    }
}
