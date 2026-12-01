package com.vttcaseiro.app;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Atualizador: acha o instalador mais novo publicado no GitHub (releases com a etiqueta "mesa-v1.0.N"), baixa so do
 * repositorio do Customizr, confere o tamanho e o SHA-256 e troca o programa depois que ele fecha. Nada e baixado
 * nem instalado sem a pessoa confirmar. As mesas ficam fora da pasta do programa.
 */
public final class Updater {
    static final String REPO = "Lionel-Rocha/customizr";
    static final String API = "https://api.github.com/repos/" + REPO + "/releases?per_page=30";
    private static final String DOWNLOADS = "https://github.com/" + REPO + "/releases/download/";
    private static final Pattern TAG = Pattern.compile("mesa-v(1\\.0\\.\\d{1,9})");
    private static final long MAX_SIZE = 700L * 1024 * 1024;

    private Updater() {
    }

    /** Um instalador publicado. */
    public record Release(String version, String url, long size, String sha256, String notes, String page) {
    }

    /** O que o GitHub respondeu: published = o repositorio ja publica instaladores; newest = o mais novo. */
    public record Answer(boolean published, Optional<Release> newest) {
    }

    /** Versao deste programa ("1.0.72", o terceiro campo do versao.txt), se tiver. */
    public static Optional<String> localVersion() {
        try {
            Path jar = Path.of(Updater.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return parseLocalVersion(jar.resolveSibling("versao.txt"));
        } catch (Exception ex) {
            return Optional.empty();
        }
    }

    static Optional<String> parseLocalVersion(Path file) {
        try {
            if (!Files.exists(file)) return Optional.empty();
            for (String p : Files.readString(file, StandardCharsets.UTF_8).strip().split("\\s+")) {
                if (p.matches("1\\.0\\.\\d{1,9}")) return Optional.of(p);
            }
            return Optional.empty();
        } catch (IOException | RuntimeException ex) {
            return Optional.empty();
        }
    }

    static int build(String version) {
        return Integer.parseInt(version.substring(version.lastIndexOf('.') + 1));
    }

    /** Pergunta ao GitHub (so leitura). Sem internet ou resposta estranha: vazio. */
    public static Optional<Answer> ask() {
        HttpURLConnection con = null;
        try {
            con = (HttpURLConnection) URI.create(API).toURL().openConnection();
            con.setConnectTimeout(5000);
            con.setReadTimeout(8000);
            con.setRequestProperty("Accept", "application/vnd.github+json");
            con.setRequestProperty("User-Agent", "Customizr");
            if (con.getResponseCode() != 200) return Optional.empty();
            try (InputStream in = con.getInputStream()) {
                return parse(new String(in.readNBytes(4 * 1024 * 1024), StandardCharsets.UTF_8));
            }
        } catch (IOException | RuntimeException ex) {
            return Optional.empty();
        } finally {
            if (con != null) con.disconnect();
        }
    }

    /** Resposta da API de releases. Release sem SHA-256, com nome ou endereco fora do padrao e ignorada. */
    static Optional<Answer> parse(String json) {
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonArray()) return Optional.empty();
            Release best = null;
            for (JsonElement el : root.getAsJsonArray()) {
                Release r = el.isJsonObject() ? release(el.getAsJsonObject()) : null;
                if (r != null && (best == null || build(r.version) > build(best.version))) best = r;
            }
            return Optional.of(new Answer(best != null, Optional.ofNullable(best)));
        } catch (RuntimeException ex) {
            return Optional.empty();
        }
    }

    private static Release release(JsonObject o) {
        try {
            if (o.get("draft").getAsBoolean() || o.get("prerelease").getAsBoolean()) return null;
            String tag = o.get("tag_name").getAsString();
            Matcher m = TAG.matcher(tag);
            if (!m.matches()) return null;
            String version = m.group(1), file = "Customizr-" + version + ".msi"; // o .exe e pra quem instala na mao
            for (JsonElement el : o.getAsJsonArray("assets")) {
                JsonObject a = el.getAsJsonObject();
                if (!file.equals(a.get("name").getAsString())) continue;
                String url = a.get("browser_download_url").getAsString();
                long size = a.get("size").getAsLong();
                String digest = a.has("digest") && !a.get("digest").isJsonNull() ? a.get("digest").getAsString() : "";
                if (!url.equals(DOWNLOADS + tag + "/" + file) || size <= 0 || size > MAX_SIZE
                        || !digest.matches("sha256:[0-9a-f]{64}")) return null;
                String notes = o.has("body") && !o.get("body").isJsonNull() ? o.get("body").getAsString() : "";
                return new Release(version, url, size, digest.substring(7), notes.length() > 4000 ? notes.substring(0, 4000) : notes,
                        "https://github.com/" + REPO + "/releases/tag/" + tag);
            }
            return null;
        } catch (RuntimeException ex) {
            return null; // faltou campo: nao da pra confiar nela
        }
    }

    /** A versao publicada, se for mais nova que a deste programa. */
    public static Optional<Release> newer(String local, Answer answer) {
        return answer.newest().filter(r -> build(r.version()) > build(local));
    }

    /** Pasta dos instaladores baixados. */
    static Path folder() {
        return Path.of(System.getProperty("user.home"), ".vttcaseiro", "atualizacao");
    }

    /** Apaga instaladores baixados antes (chamar ao abrir: se abriu, a troca ja acabou). */
    public static void cleanUp(Path dir) {
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(p -> p.getFileName().toString().matches("Customizr-1\\.0\\.\\d+\\.msi(\\.parte)?")).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ex) {
                    // ainda em uso: some na proxima
                }
            });
        } catch (IOException | java.io.UncheckedIOException ex) {
            // sem pasta, sem faxina
        }
    }

    /** Baixa e confere o instalador; so devolve o arquivo se o tamanho e o SHA-256 baterem. */
    public static Path download(Release r, Path dir, DoubleConsumer progress, BooleanSupplier cancelled) throws IOException {
        Files.createDirectories(dir);
        try (InputStream in = open(r.url)) {
            return save(in, r, dir, progress, cancelled);
        }
    }

    /** Abre o endereco seguindo os desvios so pros servidores de arquivo do GitHub, sempre com https. */
    private static InputStream open(String address) throws IOException {
        URL url = URI.create(address).toURL();
        for (int hop = 0; hop < 5; hop++) {
            if (!trusted(url)) throw new IOException("o download foi desviado pra um endereço desconhecido");
            HttpURLConnection con = (HttpURLConnection) url.openConnection();
            con.setInstanceFollowRedirects(false);
            con.setConnectTimeout(10_000);
            con.setReadTimeout(30_000);
            con.setRequestProperty("User-Agent", "Customizr");
            int code = con.getResponseCode();
            if (code == 200) return con.getInputStream();
            String next = con.getHeaderField("Location");
            con.disconnect();
            if (code < 300 || code >= 400 || next == null) throw new IOException("o GitHub respondeu " + code);
            try {
                url = url.toURI().resolve(next).toURL();
            } catch (java.net.URISyntaxException | IllegalArgumentException ex) {
                throw new IOException("endereço de download estranho");
            }
        }
        throw new IOException("desvios demais no download");
    }

    static boolean trusted(URL url) {
        String host = url.getHost().toLowerCase(java.util.Locale.ROOT);
        return "https".equals(url.getProtocol()) && (host.equals("github.com") || host.endsWith(".githubusercontent.com"));
    }

    static Path save(InputStream in, Release r, Path dir, DoubleConsumer progress, BooleanSupplier cancelled) throws IOException {
        Path target = dir.resolve("Customizr-" + r.version + ".msi");
        Path part = dir.resolve("Customizr-" + r.version + ".msi.parte");
        boolean ok = false;
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            long total = 0;
            try (OutputStream out = Files.newOutputStream(part)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (cancelled.getAsBoolean()) throw new IOException("cancelado");
                    total += n;
                    if (total > r.size) throw new IOException("o arquivo veio maior do que devia");
                    sha.update(buf, 0, n);
                    out.write(buf, 0, n);
                    progress.accept(total / (double) r.size);
                }
            }
            if (cancelled.getAsBoolean()) throw new IOException("cancelado");
            if (total != r.size) throw new IOException("o download parou no meio");
            if (!HexFormat.of().formatHex(sha.digest()).equals(r.sha256)) {
                throw new IOException("o arquivo veio diferente do publicado (não vai ser instalado)");
            }
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            ok = true;
            return target;
        } catch (NoSuchAlgorithmException ex) {
            throw new IOException(ex);
        } finally {
            if (!ok) Files.deleteIfExists(part);
        }
    }

    /** O .exe deste programa (so existe no programa montado com o jpackage). */
    public static Optional<Path> runningExe() {
        String p = System.getProperty("jpackage.app-path");
        return p == null || p.isBlank() ? Optional.empty() : Optional.of(Path.of(p));
    }

    /**
     * Este programa e uma copia solta (montada pelo criar-launcher, que marca "pasta" no versao.txt), e nao a
     * instalada? Ela nao se atualiza sozinha: mexeria na instalada, que pode estar em outra pasta.
     */
    public static boolean looseCopy() {
        try {
            Path jar = Path.of(Updater.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return parseLoose(jar.resolveSibling("versao.txt"));
        } catch (Exception ex) {
            return false;
        }
    }

    static boolean parseLoose(Path file) throws IOException {
        return Files.exists(file) && java.util.List.of(Files.readString(file, StandardCharsets.UTF_8).strip().split("\\s+"))
                .contains("pasta");
    }

    /**
     * O que tem na pasta do programa e nao e dele (uma mesa salva ali, por exemplo). O instalador do jpackage apaga a
     * pasta INTEIRA ao trocar ou desinstalar, com tudo que estiver nela: com alguma coisa aqui, nao pode atualizar.
     */
    static List<String> strangers(Path exe) throws IOException {
        Path dir = exe.toAbsolutePath().getParent();
        String name = exe.getFileName().toString();
        String icon = name.replaceAll("(?i)\\.exe$", "") + ".ico";
        List<String> out = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : files.sorted().toList()) {
                String n = p.getFileName().toString();
                boolean folder = Files.isDirectory(p);
                boolean ours = folder ? n.equalsIgnoreCase("app") || n.equalsIgnoreCase("runtime")
                        : n.equalsIgnoreCase(name) || n.equalsIgnoreCase(icon);
                if (!ours) out.add(n);
            }
        }
        Path app = dir.resolve("app");
        if (Files.isDirectory(app)) {
            try (Stream<Path> files = Files.list(app)) {
                for (Path p : files.sorted().toList()) {
                    String n = p.getFileName().toString();
                    boolean ours = Files.isDirectory(p) ? n.equalsIgnoreCase("lib")
                            : n.matches("(?i)\\.package|\\.jpackage\\.xml|.+\\.(jar|cfg|txt|ico)");
                    if (!ours) out.add("app\\" + n);
                }
            }
        }
        return out;
    }

    /** O que impede a troca agora, pronto pra mostrar; vazio = pode. Sem conseguir olhar a pasta, tambem nao pode. */
    public static Optional<String> blockedBy(Path exe) {
        try {
            List<String> found = strangers(exe);
            if (found.isEmpty()) return Optional.empty();
            String shown = String.join(", ", found.subList(0, Math.min(5, found.size()))) + (found.size() > 5 ? "..." : "");
            return Optional.of("Dentro da pasta do Customizr (" + exe.toAbsolutePath().getParent() + ") tem coisa que não é dele: "
                    + shown + ". Atualizar ou desinstalar APAGA a pasta inteira. Feche a mesa, copie isso pra outra pasta, confira "
                    + "se a mesa abre de lá, tire daqui e tente de novo.");
        } catch (IOException | RuntimeException ex) {
            return Optional.of("Não deu pra conferir a pasta do programa (" + ex.getMessage() + "). Por segurança, nada foi mudado.");
        }
    }

    /** Esta pasta (de uma mesa) fica dentro da pasta do programa instalado? */
    public static boolean insideProgram(Path folder) {
        return runningExe().map(exe -> inside(folder, exe.toAbsolutePath().getParent())).orElse(false);
    }

    static boolean inside(Path folder, Path program) {
        if (folder == null || program == null) return false;
        return real(folder).startsWith(real(program));
    }

    private static Path real(Path p) {
        try {
            return p.toRealPath(); // atalho de pasta tambem conta
        } catch (IOException ex) {
            return p.toAbsolutePath().normalize();
        }
    }

    /**
     * O que roda depois que o programa fecha: espera ele sair, guarda uma copia do programa, instala NA MESMA PASTA
     * (com barra de progresso) e abre de novo. Sem dizer a pasta, o Windows levaria o programa pra pasta padrao. E o
     * .msi, e nao o .exe: o .exe nao repassa pasta com espaco no nome.
     * <p>
     * O instalador tira a versao antiga antes de por a nova: se a nova falha nessa hora, nao sobra programa nenhum.
     * Por isso a copia (sem ela, nem comeca), mais uma tentativa e, se ainda assim nao tem programa, a copia de volta.
     * REINSTALLMODE=amus troca todos os arquivos: sobre uma copia devolvida, pela regra do Windows, ficaria o de
     * versao mais alta, misturando dois Javas. Mudar a ordem no instalador nao serve: ver o README.
     * <p>
     * Os caminhos chegam por variaveis de ambiente (acento dentro de um .cmd, ou & num parametro, daria errado).
     */
    static String script(String version) {
        return String.join("\r\n",
                "@echo off",
                "setlocal",
                "set /a N=0",
                ":espera",
                "\"%SystemRoot%\\System32\\tasklist.exe\" /nh /fi \"PID eq %CZ_PID%\" 2>nul | \"%SystemRoot%\\System32\\find.exe\" \" %CZ_PID% \" >nul",
                "if errorlevel 1 goto instala",
                "set /a N+=1",
                "if %N% GEQ 120 exit /b 1",
                "\"%SystemRoot%\\System32\\ping.exe\" -n 2 127.0.0.1 >nul",
                "goto espera",
                ":instala",
                "\"%SystemRoot%\\System32\\ping.exe\" -n 3 127.0.0.1 >nul",
                "set \"CZ_COPIA=%~dp0antes\"",
                "\"%SystemRoot%\\System32\\robocopy.exe\" \"%CZ_PASTA%\" \"%CZ_COPIA%\" /MIR /XJ /R:2 /W:1 /NP /NFL /NDL",
                "if errorlevel 8 goto semcopia",
                "call :troca",
                "if exist \"%CZ_PROGRAMA%\" goto fim",
                "echo o programa sumiu: tentando de novo",
                "call :troca",
                "if exist \"%CZ_PROGRAMA%\" goto fim",
                "echo devolvendo a copia",
                "\"%SystemRoot%\\System32\\robocopy.exe\" \"%CZ_COPIA%\" \"%CZ_PASTA%\" /E /XJ /R:2 /W:1 /NP /NFL /NDL",
                "if errorlevel 8 echo nao deu pra devolver tudo, a copia continua na pasta antes",
                ":fim",
                "echo resultado %RC%",
                "if \"%RC%\"==\"0\" if exist \"%CZ_PROGRAMA%\" rmdir /s /q \"%CZ_COPIA%\"",
                "if exist \"%CZ_PROGRAMA%\" start \"\" \"%CZ_PROGRAMA%\"",
                "exit /b %RC%",
                ":semcopia",
                "echo nao deu pra guardar a copia: nada foi mudado",
                "if exist \"%CZ_PROGRAMA%\" start \"\" \"%CZ_PROGRAMA%\"",
                "exit /b 2",
                ":troca",
                "start \"\" /wait \"%SystemRoot%\\System32\\msiexec.exe\" /i \"%~dp0Customizr-" + version
                        + ".msi\" /passive /norestart INSTALLDIR=\"%CZ_PASTA%\" REINSTALLMODE=amus",
                "set \"RC=%ERRORLEVEL%\"",
                "if \"%RC%\"==\"3010\" set \"RC=0\"",
                "echo instalador %RC%",
                "exit /b 0",
                "");
    }

    /** Deixa a troca esperando este programa fechar (chamar depois de salvar tudo e logo antes de sair). */
    public static void installAfterExit(Path installer, String version, Path exe) throws IOException {
        Path script = installer.resolveSibling("atualizar.cmd");
        Files.writeString(script, script(version), StandardCharsets.US_ASCII);
        // com o ponto na frente: ha Windows configurado pra nao procurar programas na pasta atual
        ProcessBuilder pb = new ProcessBuilder("cmd.exe", "/d", "/c", ".\\atualizar.cmd")
                .directory(script.getParent().toFile())
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.to(script.resolveSibling("atualizar.log").toFile()));
        pb.environment().put("CZ_PID", String.valueOf(ProcessHandle.current().pid()));
        pb.environment().put("CZ_PROGRAMA", exe.toAbsolutePath().toString());
        pb.environment().put("CZ_PASTA", exe.toAbsolutePath().getParent().toString());
        pb.start();
    }
}
