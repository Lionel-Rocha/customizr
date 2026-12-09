package com.vttcaseiro.library;

import com.google.gson.Gson;
import com.vttcaseiro.app.Log;
import com.vttcaseiro.app.LogEntry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Historico do chat da mesa: uma linha JSON por mensagem em
 * {@code chat-log.jsonl}, na pasta da mesa. Antes o chat sumia ao fechar o
 * programa (rolagens, dano, quem fez o que na sessao passada). Cada maquina
 * guarda o que ELA viu -- sussurros e rolagens escondidas so ficam no
 * historico de quem os recebeu.
 * <p>
 * Acrescentar no fim (append) e de proposito: uma linha cortada no meio
 * (programa fechado a forca) so faz aquela linha ser ignorada ao ler.
 */
public class ChatLogStore {
    private static final Log log = Log.of(ChatLogStore.class);
    private static final Gson GSON = new Gson();
    /** Acima disto o arquivo e encurtado pras ultimas KEEP linhas. */
    private static final int MAX_LINES = 5000;
    private static final int KEEP_LINES = 2000;

    private final Path file;

    /** Uma linha do arquivo: quando + a mensagem. */
    public record Line(long time, LogEntry entry) {
    }

    public ChatLogStore(Path mesaRoot) {
        this.file = mesaRoot.resolve("chat-log.jsonl");
        this.textDir = mesaRoot.resolve(TEXT_DIR);
    }

    /** Pasta com a conversa de cada dia em texto ("2026-12-08.txt"), pra ler ou guardar; nunca e encurtada. */
    public static final String TEXT_DIR = "conversas";
    private final Path textDir;

    public Path textDir() {
        return textDir;
    }

    /** "[20:31] Ana: texto" (sussurro e rolagem escondida dizem pra quem; aviso do sistema com "*"). */
    public static String textLine(long time, LogEntry e) {
        String hour = java.time.LocalTime.ofInstant(java.time.Instant.ofEpochMilli(time), java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
        String who = e.author() == null || e.author().isBlank() ? "*" : e.author() + ":";
        String text = e.text() == null ? "" : e.text().replace("\r", "").replace("\n", "\n        ");
        String extra = e.isPrivate() ? " (" + e.privacy() + ")" : "";
        return "[" + hour + "] " + who + extra + " " + text;
    }

    private void appendText(long time, LogEntry entry) {
        try {
            Files.createDirectories(textDir);
            String day = java.time.LocalDate.ofInstant(java.time.Instant.ofEpochMilli(time), java.time.ZoneId.systemDefault()).toString();
            Files.writeString(textDir.resolve(day + ".txt"), textLine(time, entry) + System.lineSeparator(),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException ex) {
            log.warn("Não foi possível guardar a conversa em texto: " + ex.getMessage());
        }
    }

    public synchronized void append(LogEntry entry) {
        try {
            // Se a ultima linha ficou cortada (programa fechado no meio), comeca
            // numa linha nova -- senao esta mensagem grudaria na quebrada e as
            // duas se perderiam.
            String prefix = endsWithoutNewline() ? "\n" : "";
            long now = System.currentTimeMillis();
            Files.writeString(file, prefix + GSON.toJson(new Line(now, entry)) + "\n",
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            appendText(now, entry);
        } catch (IOException ex) {
            log.warn("Não foi possível guardar a mensagem no histórico: " + ex.getMessage());
        }
    }

    private boolean endsWithoutNewline() throws IOException {
        if (!Files.exists(file)) return false;
        try (var channel = java.nio.channels.FileChannel.open(file, StandardOpenOption.READ)) {
            long size = channel.size();
            if (size == 0) return false;
            java.nio.ByteBuffer last = java.nio.ByteBuffer.allocate(1);
            channel.read(last, size - 1);
            return last.get(0) != '\n';
        }
    }

    /** As ultimas {@code max} mensagens (mais antiga primeiro). */
    public List<LogEntry> loadLast(int max) {
        List<LogEntry> result = new ArrayList<>();
        for (Line l : loadLastLines(max)) result.add(l.entry());
        return result;
    }

    /**
     * Troca (ou apaga, com {@code replacement} null) as mensagens iguais a {@code old}: mesma id do servidor, ou,
     * sem id, a mesma linha inteira. Pra mensagem editada/apagada nao voltar como era na proxima vez.
     */
    public synchronized void replace(LogEntry old, LogEntry replacement) {
        if (old == null || !Files.exists(file)) return;
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            List<String> out = new ArrayList<>(lines.size());
            boolean changed = false;
            for (String line : lines) {
                if (line.isBlank()) continue;
                Line parsed;
                try {
                    parsed = GSON.fromJson(line, Line.class);
                } catch (RuntimeException ex) {
                    out.add(line);
                    continue;
                }
                LogEntry e = parsed == null ? null : parsed.entry();
                boolean same = e != null && (old.chatId() != null ? old.chatId().equals(e.chatId()) : old.equals(e));
                if (!same) {
                    out.add(line);
                    continue;
                }
                changed = true;
                if (replacement != null) out.add(GSON.toJson(new Line(parsed.time(), replacement)));
            }
            if (changed) AtomicFiles.writeString(file, out.isEmpty() ? "" : String.join("\n", out) + "\n");
        } catch (IOException ex) {
            log.warn("Não foi possível atualizar o histórico do chat: " + ex.getMessage());
        }
    }

    /** As ultimas {@code max} linhas, com a hora (mais antiga primeiro). */
    public synchronized List<Line> loadLastLines(int max) {
        List<Line> result = new ArrayList<>();
        if (!Files.exists(file)) return result;
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            if (lines.size() > MAX_LINES) {
                // Arquivo grande demais: guarda so o fim (gravacao atomica).
                lines = new ArrayList<>(lines.subList(lines.size() - KEEP_LINES, lines.size()));
                AtomicFiles.writeString(file, String.join("\n", lines) + "\n");
            }
            // De tras pra frente ate juntar "max" mensagens VALIDAS (linha
            // cortada/invalida nao conta), depois volta pra ordem do chat.
            for (int i = lines.size() - 1; i >= 0 && result.size() < max; i--) {
                String line = lines.get(i);
                if (line.isBlank()) continue;
                try {
                    Line parsed = GSON.fromJson(line, Line.class);
                    if (parsed != null && parsed.entry() != null && parsed.entry().type() != null) {
                        result.add(parsed);
                    }
                } catch (RuntimeException ignored) {
                    // linha cortada/invalida: pula
                }
            }
            java.util.Collections.reverse(result);
        } catch (IOException ex) {
            log.warn("Não foi possível ler o histórico do chat: " + ex.getMessage());
        }
        return result;
    }
}
