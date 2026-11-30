package com.vttcaseiro.app;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.*;

/** Registro de erros: formato da linha, System.err indo pro registro, e o aviso de erro inesperado. */
class ErrorLogTest {

    @Test
    void lineHasLevelSourceMessageAndTheWholeError() {
        LogRecord r = new LogRecord(Level.SEVERE, "Erro inesperado (JavaFX)");
        r.setLoggerName("com.vttcaseiro.app.Main");
        r.setThrown(new IllegalStateException("textura nula"));
        String line = new ErrorLog.LineFormatter().format(r);
        assertTrue(line.contains(" SEVERE Main: Erro inesperado (JavaFX)"), line);
        assertTrue(line.contains("IllegalStateException: textura nula"));
        assertTrue(line.contains("at com.vttcaseiro.app.ErrorLogTest"), "caminho do erro");
    }

    @Test
    void stderrLinesGoToTheLog() {
        List<String> got = new CopyOnWriteArrayList<>();
        java.util.logging.Logger logger = java.util.logging.Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(new java.util.logging.Handler() {
            @Override public void publish(LogRecord record) { got.add(record.getMessage()); }
            @Override public void flush() { }
            @Override public void close() { }
        });
        java.io.ByteArrayOutputStream console = new java.io.ByteArrayOutputStream();
        java.io.PrintStream err = new java.io.PrintStream(new ErrorLog.Tee(new java.io.PrintStream(console), logger), true);
        err.println("aviso do JavaFX");
        err.print("sem quebra ainda");
        assertEquals(List.of("aviso do JavaFX"), got);
        assertTrue(console.toString().contains("aviso do JavaFX"), "continua no console tambem");
    }

    @Test
    void unexpectedErrorsReachTheScreenHandler() {
        List<Throwable> seen = new CopyOnWriteArrayList<>();
        ErrorLog.setOnUnexpected(seen::add);
        try {
            ErrorLog.report("teste", new RuntimeException("boom"));
            assertEquals("boom", seen.get(0).getMessage());
        } finally {
            ErrorLog.setOnUnexpected(null);
        }
    }

    @Test
    void everySessionAndEveryErrorGetsItsOwnFile(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        for (int i = 1; i <= 3; i++) { // abriu o programa 3 vezes no mesmo segundo
            java.util.logging.FileHandler h = ErrorLog.sessionFile(dir);
            h.publish(new LogRecord(Level.INFO, "sessão " + i));
            h.close();
        }
        java.nio.file.Path a = ErrorLog.errorFile(dir, "conectar", new IllegalStateException("primeiro"));
        java.nio.file.Path b = ErrorLog.errorFile(dir, "conectar", new IllegalStateException("segundo"));
        assertNotEquals(a, b);
        assertTrue(java.nio.file.Files.readString(a).contains("primeiro"), "o primeiro erro continua la");
        assertTrue(java.nio.file.Files.readString(b).contains("at com.vttcaseiro.app.ErrorLogTest"), "com o caminho do erro");
        try (var files = java.nio.file.Files.list(dir)) {
            List<String> sessions = new java.util.ArrayList<>();
            for (java.nio.file.Path p : (Iterable<java.nio.file.Path>) files::iterator) {
                if (p.getFileName().toString().startsWith("sessao-")) sessions.add(java.nio.file.Files.readString(p));
            }
            assertEquals(3, sessions.size(), "um arquivo por vez que abriu");
            for (int i = 1; i <= 3; i++) {
                String text = "sessão " + i;
                assertTrue(sessions.stream().anyMatch(x -> x.contains(text)), text);
            }
        }
    }

    @Test
    void theCleanUpOnlyTakesTheOldestAndKeepsTheOldLogs(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Files.writeString(dir.resolve("customizr-0.log"), "de antes");
        for (int i = 0; i < ErrorLog.KEEP_ERRORS + 5; i++) {
            java.nio.file.Files.writeString(dir.resolve(String.format("erro-2026-01-01_%06d.txt", i)), "x");
        }
        ErrorLog.cleanUp(dir);
        assertTrue(java.nio.file.Files.exists(dir.resolve("customizr-0.log")));
        assertFalse(java.nio.file.Files.exists(dir.resolve("erro-2026-01-01_000004.txt")));
        assertTrue(java.nio.file.Files.exists(dir.resolve("erro-2026-01-01_000005.txt")));
    }
}
