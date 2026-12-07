package com.vttcaseiro.app;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Map;

/**
 * Uma mesa aberta em uma janela so. Com duas janelas do Customizr na mesma pasta, as duas gravavam cenas, fichas e
 * campanha uma por cima da outra. A trava e do sistema (FileLock): some sozinha se o programa fechar ou cair.
 */
public final class MesaLock {
    static final String FILE = ".aberta.trava";
    private static final Map<Path, FileChannel> HELD = new HashMap<>();

    private MesaLock() {
    }

    /** Trava a pasta pra esta janela. false = outra janela (ou este programa) ja esta com ela. */
    public static synchronized boolean acquire(Path folder) {
        Path key = key(folder);
        if (HELD.containsKey(key)) return false;
        try {
            Files.createDirectories(key);
            FileChannel ch = FileChannel.open(key.resolve(FILE), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            FileLock lock;
            try {
                lock = ch.tryLock();
            } catch (OverlappingFileLockException ex) {
                lock = null;
            }
            if (lock == null) {
                ch.close();
                return false;
            }
            HELD.put(key, ch);
            return true;
        } catch (IOException ex) {
            return true; // pasta sem permissao pra trava (rede, so leitura): abre como antes
        }
    }

    /** Solta a trava desta janela (fechou a mesa ou saiu da mesa de outra pessoa). */
    public static synchronized void release(Path folder) {
        FileChannel ch = HELD.remove(key(folder));
        if (ch == null) return;
        try {
            ch.close(); // fecha e solta a trava
        } catch (IOException ignored) {
            // o sistema solta quando o programa fechar
        }
    }

    /** Alguma janela esta com a mesa agora? (testa e solta na hora) */
    public static synchronized boolean inUse(Path folder) {
        if (HELD.containsKey(key(folder))) return true;
        if (!Files.isDirectory(folder)) return false;
        if (!acquire(folder)) return true;
        release(folder);
        return false;
    }

    private static Path key(Path folder) {
        return folder.toAbsolutePath().normalize();
    }
}
