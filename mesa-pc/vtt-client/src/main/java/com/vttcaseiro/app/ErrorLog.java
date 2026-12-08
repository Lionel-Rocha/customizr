package com.vttcaseiro.app;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.logging.FileHandler;
import java.util.logging.Formatter;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * Registro de erros em arquivo. O programa montado (Customizr.exe) nao tem console: sem isto, um erro na casa de um
 * jogador nao deixava rastro nenhum. Agora tudo que o Log escreve (e o que cai em System.err) vai pra
 * {@code <pasta do usuario>/.vttcaseiro/registros}. Nada e gravado por cima: cada vez que o programa abre comeca um
 * arquivo NOVO ({@code sessao-data_hora.log}), e cada erro ganha tambem o proprio arquivo ({@code erro-data_hora.txt}),
 * com o caminho completo do erro e o que aconteceu logo antes. So os mais antigos saem (ver cleanUp).
 */
public final class ErrorLog {

    /** Uma sessao que passa disso continua em outro arquivo (o ultimo numero e o comeco dela). */
    static final int MAX_BYTES = 10 * 1024 * 1024;
    static final int FILES = 5;
    /** Quantas sessoes e quantos erros ficam guardados (os mais novos). */
    static final int KEEP_SESSIONS = 100;
    static final int KEEP_ERRORS = 300;
    /** Um erro que se repete sem parar nao pode encher o disco: por sessao, no maximo isto de arquivos de erro. */
    static final int MAX_ERROR_FILES_PER_RUN = 50;
    private static final int RECENT_LINES = 150;
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
    /** As ultimas linhas do registro, pra ir junto no arquivo de cada erro. */
    private static final java.util.ArrayDeque<String> recent = new java.util.ArrayDeque<>();
    private static int errorFiles;
    private static volatile boolean installed;
    /** Quem mostra o aviso na tela (o Main liga quando a janela existe). */
    private static volatile java.util.function.Consumer<Throwable> onUnexpected;

    private ErrorLog() {
    }

    /** Pasta dos registros. */
    public static Path folder() {
        return Path.of(System.getProperty("user.home"), ".vttcaseiro", "registros");
    }

    /** Liga o arquivo e o "pega erro inesperado" (chamar uma vez, antes da janela abrir). */
    public static synchronized void install() {
        if (installed) return;
        installed = true;
        try {
            Files.createDirectories(folder());
            cleanUp(folder());
            Logger root = Logger.getLogger("");
            root.addHandler(sessionFile(folder()));
            root.addHandler(new RecentLines());
            // o que alguma biblioteca (ou codigo antigo) escreve direto em System.err tambem vai pro arquivo
            System.setErr(new PrintStream(new Tee(System.err, Logger.getLogger("stderr")), true, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException ex) {
            System.err.println("Sem registro em arquivo: " + ex.getMessage());
        }
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> report(thread.getName(), error));
        Logger.getLogger("customizr").info("Customizr aberto -- " + versionText() + ", Java " + System.getProperty("java.version")
                + ", " + System.getProperty("os.name") + " " + System.getProperty("os.version"));
    }

    /** O Main diz como avisar na tela (alerta com "Abrir pasta de registros"). */
    public static void setOnUnexpected(java.util.function.Consumer<Throwable> handler) {
        onUnexpected = handler;
    }

    /** Arquivo novo desta sessao (duas janelas abertas no mesmo segundo nao dividem o arquivo). */
    static FileHandler sessionFile(Path folder) throws IOException {
        String name = "sessao-" + FILE_TIME.format(LocalDateTime.now()) + "-" + ProcessHandle.current().pid();
        int n = 2;
        String unique = name;
        while (Files.exists(folder.resolve(unique + ".0.log"))) unique = name + "-" + n++;
        // % e especial no nome do FileHandler
        FileHandler file = new FileHandler((folder + java.io.File.separator).replace("%", "%%") + unique + ".%g.log",
                MAX_BYTES, FILES, false);
        file.setEncoding("UTF-8");
        file.setFormatter(new LineFormatter());
        file.setLevel(Level.INFO);
        return file;
    }

    /** Guarda as ultimas linhas na memoria (pro arquivo de erro mostrar o que aconteceu antes). */
    private static final class RecentLines extends java.util.logging.Handler {
        private final LineFormatter format = new LineFormatter();

        @Override
        public void publish(LogRecord r) {
            if (r.getLevel().intValue() < Level.INFO.intValue()) return;
            String line = format.format(r);
            synchronized (recent) {
                recent.add(line.length() > 4000 ? line.substring(0, 4000) + "..." + System.lineSeparator() : line);
                while (recent.size() > RECENT_LINES) recent.poll();
            }
        }

        @Override public void flush() { }
        @Override public void close() { }
    }

    /** As ultimas {@code max} linhas desta sessao (pro relatorio de erro). */
    static java.util.List<String> recentLines(int max) {
        synchronized (recent) {
            java.util.List<String> all = new java.util.ArrayList<>(recent);
            return all.subList(Math.max(0, all.size() - max), all.size());
        }
    }

    /** Arquivo novo so desse erro (null se nao deu ou se ja tem demais nesta sessao). */
    static Path errorFile(Path folder, String where, Throwable error) {
        synchronized (recent) {
            if (errorFiles >= MAX_ERROR_FILES_PER_RUN) return null;
            errorFiles++;
            StringBuilder sb = new StringBuilder();
            String nl = System.lineSeparator();
            sb.append("Customizr ").append(versionText()).append(Updater.localVersion().map(v -> " (" + v + ")").orElse(""))
                    .append(nl).append("Quando: ").append(LineFormatter.TIME.format(LocalDateTime.now())).append(nl)
                    .append("Onde: ").append(where).append(nl).append("Java ").append(System.getProperty("java.version"))
                    .append(", ").append(System.getProperty("os.name")).append(nl).append(nl);
            if (error != null) {
                java.io.StringWriter w = new java.io.StringWriter();
                error.printStackTrace(new java.io.PrintWriter(w));
                sb.append(w).append(nl);
            }
            sb.append("----- o que aconteceu antes -----").append(nl);
            recent.forEach(sb::append);
            String name = "erro-" + FILE_TIME.format(LocalDateTime.now());
            for (int n = 1; n < 1000; n++) {
                try {
                    Files.createDirectories(folder);
                    // CREATE_NEW: nunca grava por cima de outro erro, nem no mesmo segundo
                    return Files.writeString(folder.resolve(name + (n == 1 ? "" : "-" + n) + ".txt"), sb.toString(),
                            StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE);
                } catch (java.nio.file.FileAlreadyExistsException ex) {
                    // ja tem um neste segundo: tenta o proximo numero
                } catch (IOException | RuntimeException ex) {
                    return null;
                }
            }
            return null;
        }
    }

    /** Tira so o que passou do limite, do mais antigo pro mais novo. Os arquivos customizr-N.log (de antes) ficam. */
    static void cleanUp(Path folder) {
        prune(folder, "sessao-", KEEP_SESSIONS * FILES);
        prune(folder, "erro-", KEEP_ERRORS);
    }

    private static void prune(Path folder, String prefix, int keep) {
        try (java.util.stream.Stream<Path> files = Files.list(folder)) {
            java.util.List<Path> all = files.filter(p -> p.getFileName().toString().startsWith(prefix)
                            && !p.getFileName().toString().endsWith(".lck"))
                    .sorted(java.util.Comparator.comparing((Path p) -> p.getFileName().toString())).toList();
            for (int i = 0; i < all.size() - keep; i++) Files.deleteIfExists(all.get(i));
        } catch (IOException | RuntimeException ex) {
            // em uso ou sem acesso: fica pra proxima vez
        }
    }

    /** Um problema que o programa tratou e mostrou na tela (conexao que falhou, arquivo que nao abriu...). */
    public static void problem(String message) {
        Logger.getLogger("customizr").warning("Aviso na tela: " + message);
    }

    /** Falha que precisa ficar guardada num arquivo proprio, mesmo tratada (ex.: nao conseguiu conectar). */
    public static void problem(String where, Throwable error) {
        Logger.getLogger("customizr").log(Level.WARNING, where, error);
        if (installed) errorFile(folder(), where, error); // so no programa de verdade (os testes nao escrevem aqui)
    }

    /** Grava um erro inesperado e avisa a tela (se ela ja existe). */
    static void report(String where, Throwable error) {
        Logger.getLogger("customizr").log(Level.SEVERE, "Erro inesperado (" + where + ")", error);
        if (installed) errorFile(folder(), where, error);
        java.util.function.Consumer<Throwable> h = onUnexpected;
        if (h != null) {
            try {
                h.accept(error);
            } catch (RuntimeException ignored) {
                // o aviso nao pode causar outro erro
            }
        }
    }

    /** "versao 33fd367 de 2026-11-26" (do versao.txt ao lado do programa) ou "rodando do codigo". */
    static String versionText() {
        return UpdateCheck.local().map(v -> "versão " + v.commit().substring(0, 7) + " de " + v.date().toLocalDate())
                .orElse("rodando do código");
    }

    /** Uma linha por registro: data, nivel, de onde, mensagem (e o erro completo, se tiver). */
    static final class LineFormatter extends Formatter {
        static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

        @Override
        public String format(LogRecord r) {
            StringBuilder sb = new StringBuilder();
            sb.append(TIME.format(LocalDateTime.now())).append(' ').append(r.getLevel().getName()).append(' ');
            String name = r.getLoggerName() == null ? "" : r.getLoggerName();
            sb.append(name.substring(name.lastIndexOf('.') + 1)).append(": ").append(formatMessage(r)).append(System.lineSeparator());
            if (r.getThrown() != null) {
                java.io.StringWriter w = new java.io.StringWriter();
                r.getThrown().printStackTrace(new java.io.PrintWriter(w));
                sb.append(w).append(System.lineSeparator());
            }
            return sb.toString();
        }
    }

    /** Escreve no console de sempre e, linha a linha, no registro. */
    static final class Tee extends OutputStream {
        private final PrintStream console;
        private final Logger logger;
        private final java.io.ByteArrayOutputStream line = new java.io.ByteArrayOutputStream();

        Tee(PrintStream console, Logger logger) {
            this.console = console;
            this.logger = logger;
        }

        @Override
        public synchronized void write(int b) {
            console.write(b);
            if (b == '\n') flushLine();
            else if (line.size() < 8192) line.write(b);
        }

        @Override
        public synchronized void write(byte[] b, int off, int len) {
            for (int i = off; i < off + len; i++) write(b[i]);
        }

        /** (se o proprio registro escrever em System.err, nao entra em laco) */
        private final ThreadLocal<Boolean> busy = ThreadLocal.withInitial(() -> false);

        private void flushLine() {
            String s = line.toString(StandardCharsets.UTF_8).stripTrailing();
            line.reset();
            if (s.isEmpty() || busy.get()) return;
            busy.set(true);
            try {
                logger.warning(s);
            } finally {
                busy.set(false);
            }
        }
    }
}
