package com.vttcaseiro.app;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * "Copiar relatorio de erro": junta num texto so a versao, o computador, o ultimo erro anotado e o que aconteceu antes,
 * pronto pra colar no WhatsApp. Tira o nome da pasta do usuario e qualquer chave comprida (nada de segredo vai junto).
 */
public final class ErrorReport {

    /** Cabe numa mensagem do WhatsApp com folga e ainda da pra ler. */
    static final int MAX_CHARS = 12_000;
    static final int MAX_STACK_LINES = 45;
    static final int RECENT = 40;

    /** Chaves, tokens e ids compridos (letras E numeros juntos; nome de classe comprido passa). */
    private static final Pattern LONG_SECRET = Pattern.compile(
            "\\b(?=[A-Za-z0-9_=-]*\\d)(?=[A-Za-z0-9_=-]*[A-Za-z])[A-Za-z0-9_=-]{32,}\\b");
    private static final Pattern SECRET_FIELD = Pattern.compile("(?i)((?:senha|password|chave|key|token|secret)\\s*[=:]\\s*)\\S+");

    private ErrorReport() {
    }

    /** O relatorio, a partir da pasta de registros e das ultimas linhas desta sessao. */
    public static String build(Path logsFolder, List<String> recentLines, String extra) {
        String nl = "\n";
        StringBuilder sb = new StringBuilder();
        sb.append("*Relatório de erro do Customizr*").append(nl);
        sb.append(ErrorLog.versionText()).append(Updater.localVersion().map(v -> " (" + v + ")").orElse("")).append(nl);
        Runtime rt = Runtime.getRuntime();
        long usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
        sb.append(System.getProperty("os.name")).append(' ').append(System.getProperty("os.version"))
                .append(", Java ").append(System.getProperty("java.version"))
                .append(", memória ").append(usedMb).append(" de ").append(rt.maxMemory() / (1024 * 1024)).append(" MB")
                .append(nl);
        if (extra != null && !extra.isBlank()) sb.append(nl).append(extra.strip()).append(nl);

        Optional<Path> last = newestError(logsFolder);
        if (last.isPresent()) {
            sb.append(nl).append("----- último erro anotado (").append(age(last.get())).append(") -----").append(nl);
            sb.append(errorPart(last.get())).append(nl);
        } else {
            sb.append(nl).append("Nenhum erro anotado.").append(nl);
        }
        if (recentLines != null && !recentLines.isEmpty()) {
            sb.append(nl).append("----- o que aconteceu nesta sessão -----").append(nl);
            for (String l : recentLines.subList(Math.max(0, recentLines.size() - RECENT), recentLines.size())) {
                sb.append(l.stripTrailing()).append(nl);
            }
        }
        String text = clean(sb.toString());
        if (text.length() > MAX_CHARS) text = text.substring(0, MAX_CHARS) + nl + "... (cortado)";
        return text;
    }

    /** Tira o caminho da pasta do usuario (tem o nome da pessoa) e segredos. */
    static String clean(String text) {
        String home = System.getProperty("user.home", "");
        String out = text;
        if (home.length() > 3) {
            out = out.replace(home, "~").replace(home.replace('\\', '/'), "~");
        }
        out = SECRET_FIELD.matcher(out).replaceAll("$1***");
        out = LONG_SECRET.matcher(out).replaceAll("***");
        return out;
    }

    static Optional<Path> newestError(Path folder) {
        try (var files = Files.list(folder)) {
            return files.filter(p -> {
                String n = p.getFileName().toString();
                return n.startsWith("erro-") && n.endsWith(".txt");
            }).max(Comparator.comparing((Path p) -> p.getFileName().toString()));
        } catch (IOException | RuntimeException ex) {
            return Optional.empty();
        }
    }

    /** O comeco do arquivo de erro (cabecalho + o erro), sem a parte "o que aconteceu antes" inteira. */
    static String errorPart(Path file) {
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            StringBuilder sb = new StringBuilder();
            int stack = 0;
            for (String l : lines) {
                if (l.startsWith("----- o que aconteceu antes")) break;
                if (l.startsWith("\tat ") || l.startsWith("    at ")) {
                    if (++stack > MAX_STACK_LINES) continue;
                }
                sb.append(l).append('\n');
            }
            if (stack > MAX_STACK_LINES) sb.append("\t... mais ").append(stack - MAX_STACK_LINES).append(" linhas\n");
            return sb.toString().stripTrailing();
        } catch (IOException | RuntimeException ex) {
            return "(não deu pra ler " + file.getFileName() + ")";
        }
    }

    static String age(Path file) {
        try {
            Duration d = Duration.between(Files.getLastModifiedTime(file).toInstant(), Instant.now());
            if (d.toMinutes() < 1) return "agora há pouco";
            if (d.toHours() < 1) return "há " + d.toMinutes() + " min";
            if (d.toDays() < 1) return "há " + d.toHours() + " h";
            return "há " + d.toDays() + (d.toDays() == 1 ? " dia" : " dias");
        } catch (IOException ex) {
            return "sem data";
        }
    }
}
