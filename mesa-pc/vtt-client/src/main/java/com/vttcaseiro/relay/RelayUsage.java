package com.vttcaseiro.relay;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.YearMonth;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Quanto a ponte ja repassou neste mes, pra ela parar antes de passar do que o servidor inclui (o resto e cobrado).
 * Cada byte conta duas vezes: entra na ponte e sai dela. Fica num arquivo, entao reiniciar nao zera a conta. E uma
 * conta aproximada (nao inclui o peso da propria rede): deixe o limite abaixo do que o plano permite.
 */
final class RelayUsage {

    private final long limitBytes;
    private final Path file;
    private final Supplier<YearMonth> clock;
    private final AtomicLong bytes = new AtomicLong();
    private YearMonth month;
    private long savedBytes = -1;
    private boolean warned;

    /** limitBytes 0 = sem limite; file null = so na memoria. */
    RelayUsage(long limitBytes, Path file, Supplier<YearMonth> clock) throws IOException {
        this.limitBytes = Math.max(0, limitBytes);
        this.file = file;
        this.clock = clock;
        this.month = clock.get();
        load();
    }

    /** @throws IOException arquivo ilegivel: melhor nao ligar do que recomecar do zero e passar do limite sem ver */
    private void load() throws IOException {
        if (file == null || !Files.exists(file)) return;
        Properties p = new Properties();
        try (Reader in = Files.newBufferedReader(file)) {
            p.load(in);
            YearMonth saved = YearMonth.parse(p.getProperty("mes", ""));
            long used = Long.parseLong(p.getProperty("bytes", ""));
            if (used < 0) throw new IllegalArgumentException("valor negativo");
            if (saved.equals(month)) bytes.set(used);
        } catch (IOException | RuntimeException ex) {
            throw new IOException("Não consegui ler o arquivo de uso da ponte (" + file + "): " + ex.getMessage()
                    + ". Confira no painel do servidor quanto já foi usado neste mês e corrija ou apague esse arquivo.");
        }
    }

    /** Repassou n bytes de um lado pro outro. */
    void relayed(int n) {
        bytes.addAndGet(2L * n);
    }

    private synchronized void turnMonth() {
        YearMonth now = clock.get();
        if (!now.equals(month)) {
            month = now;
            bytes.set(0);
        }
    }

    boolean exceeded() {
        if (limitBytes == 0) return false;
        turnMonth();
        return bytes.get() >= limitBytes;
    }

    long bytesThisMonth() {
        turnMonth();
        return bytes.get();
    }

    long limitBytes() {
        return limitBytes;
    }

    /** Grava a conta (troca o arquivo de uma vez: desligar no meio nao o estraga). */
    synchronized void save() {
        turnMonth();
        long now = bytes.get();
        if (file == null || now == savedBytes) return;
        try {
            Path dir = file.toAbsolutePath().getParent();
            Files.createDirectories(dir);
            Path temp = dir.resolve(file.getFileName() + ".tmp");
            Properties p = new Properties();
            p.setProperty("mes", month.toString());
            p.setProperty("bytes", String.valueOf(now));
            try (Writer out = Files.newBufferedWriter(temp)) {
                p.store(out, "Dados repassados pela ponte neste mes");
            }
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            savedBytes = now;
            warned = false;
        } catch (IOException ex) {
            if (!warned) System.err.println("ATENÇÃO: não consegui gravar o uso da ponte em " + file + " (" + ex.getMessage()
                    + "). Se ela reiniciar, a conta do mês volta pro último valor gravado.");
            warned = true;
        }
    }
}
