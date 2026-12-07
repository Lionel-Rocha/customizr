package com.vttcaseiro.app;

import com.vttcaseiro.view.MesaSelectorView;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Abre uma mesa em outra janela: um segundo Customizr, com conexao, cenas, fichas e som proprios (nada se mistura com
 * esta janela). Os dados de entrada numa mesa online (com as senhas) vao pela entrada padrao do programa novo, nunca
 * pela linha de comando (que qualquer programa do PC consegue ler) nem por arquivo.
 */
public final class NewWindow {
    /** Argumentos do programa novo: a pasta da mesa e, se for online, "--entrar" (os dados chegam pela entrada). */
    static final String MESA_ARG = "--mesa";
    static final String JOIN_ARG = "--entrar";
    private static final int MAX_JOIN_BYTES = 64 * 1024;

    private NewWindow() {
    }

    /** O que a janela nova deve abrir (lido dos argumentos). */
    record Start(Path mesa, boolean join) {
    }

    /** Abre a mesa (e entra online, se req nao for null) num Customizr novo. */
    public static void open(Path mesa, MesaSelectorView.JoinRequest req) throws IOException {
        ProcessBuilder pb = new ProcessBuilder(command(mesa, req != null));
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD); // o programa novo tem o proprio registro em arquivo
        pb.redirectError(ProcessBuilder.Redirect.DISCARD);
        Process p = pb.start();
        try (OutputStream in = p.getOutputStream()) {
            if (req != null) in.write(new com.google.gson.Gson().toJson(req).getBytes(StandardCharsets.UTF_8));
        }
    }

    /** Pasta da trava da tela de escolher mesa: com ela aberta em algum lugar, "Sair da mesa" so fecha a janela. */
    static Path selectorLockFolder() {
        return Path.of(System.getProperty("user.home"), ".vttcaseiro", "tela-inicial");
    }

    /** Esta janela e a tela de escolher mesa (segura a trava enquanto estiver aberta). */
    public static void markSelectorOpen() {
        MesaLock.acquire(selectorLockFolder());
    }

    /** Ja tem uma tela de escolher mesa aberta (nesta ou noutra janela)? */
    public static boolean selectorOpen() {
        return MesaLock.inUse(selectorLockFolder());
    }

    /** Abre so a tela de escolher mesa num Customizr novo (quem saiu da mesa e nao tinha outra aberta). */
    public static void openSelector() throws IOException {
        List<String> c = command(null, false);
        ProcessBuilder pb = new ProcessBuilder(c);
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        pb.redirectError(ProcessBuilder.Redirect.DISCARD);
        pb.start().getOutputStream().close();
    }

    /** Linha de comando do programa novo: o mesmo Customizr.exe, ou o mesmo java + classpath quando roda pelo jar. */
    static List<String> command(Path mesa, boolean join) {
        List<String> c = new ArrayList<>();
        String exe = ProcessHandle.current().info().command().orElse(null);
        String name = exe == null ? "" : Path.of(exe).getFileName().toString().toLowerCase(Locale.ROOT);
        if (exe != null && !name.startsWith("java")) {
            c.add(exe); // Customizr.exe (instalado): as opcoes de memoria ja vem dele
        } else {
            c.add(exe != null ? exe : Path.of(System.getProperty("java.home"), "bin", "java").toString());
            c.add("-cp");
            c.add(System.getProperty("java.class.path"));
            c.add(Launcher.class.getName());
        }
        if (mesa == null) return c; // so a tela de escolher mesa
        c.add(MESA_ARG);
        c.add(mesa.toAbsolutePath().toString());
        if (join) c.add(JOIN_ARG);
        return c;
    }

    /** Le os argumentos; null = abrir a tela de escolher mesa, como sempre. */
    static Start parse(List<String> args) {
        if (args == null) return null;
        int i = args.indexOf(MESA_ARG);
        if (i < 0 || i + 1 >= args.size() || args.get(i + 1).isBlank()) return null;
        try {
            return new Start(Path.of(args.get(i + 1)), args.contains(JOIN_ARG));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** Dados de entrada que a janela de origem mandou pela entrada padrao (null se nao veio nada que preste). */
    static MesaSelectorView.JoinRequest readJoin(InputStream in) {
        try {
            byte[] bytes = in.readNBytes(MAX_JOIN_BYTES);
            MesaSelectorView.JoinRequest req = new com.google.gson.Gson().fromJson(new String(bytes, StandardCharsets.UTF_8),
                    MesaSelectorView.JoinRequest.class);
            return req == null || req.playerName() == null ? null : req;
        } catch (IOException | RuntimeException ex) {
            return null;
        }
    }
}
