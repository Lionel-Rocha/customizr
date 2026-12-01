package com.vttcaseiro.library;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Arquivos da mesa que existem mas nao deu pra ler (cortados no meio, travados por outro programa...). A tela abre
 * vazia, e antes o proximo salvamento gravava esse vazio por cima do que ainda dava pra recuperar. Agora, antes de
 * gravar por cima de um deles, o conteudo antigo vira uma copia ".danificado-data"; sem a copia, nao grava.
 */
public final class BrokenFiles {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Set<Path> BROKEN = ConcurrentHashMap.newKeySet();
    private static final List<String> NOTICES = new ArrayList<>();

    private BrokenFiles() {
    }

    private static Path key(Path file) {
        return file.toAbsolutePath().normalize();
    }

    /** Este arquivo nao abriu: protege o conteudo dele. */
    public static void mark(Path file) {
        if (file == null || !Files.exists(file) || !BROKEN.add(key(file))) return;
        synchronized (NOTICES) {
            NOTICES.add(file.getFileName().toString());
        }
    }

    /** Chamado antes de trocar o conteudo de um arquivo (ver AtomicFiles). */
    static void beforeOverwrite(Path target) throws IOException {
        Path file = key(target);
        if (!BROKEN.contains(file)) return;
        if (Files.exists(file)) {
            String base = file.getFileName() + ".danificado-" + LocalDateTime.now().format(STAMP);
            Path copy = file.resolveSibling(base);
            for (int n = 2; Files.exists(copy); n++) copy = file.resolveSibling(base + "-" + n);
            Files.copy(file, copy);
        }
        BROKEN.remove(file);
    }

    /** Nomes dos arquivos que nao abriram desde a ultima vez (pra avisar na tela). */
    public static List<String> takeNotices() {
        synchronized (NOTICES) {
            List<String> out = List.copyOf(NOTICES);
            NOTICES.clear();
            return out;
        }
    }
}
