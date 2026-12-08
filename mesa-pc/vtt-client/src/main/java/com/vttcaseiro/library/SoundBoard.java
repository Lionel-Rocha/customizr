package com.vttcaseiro.library;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Mesa de efeitos sonoros: 9 botoes (Shift+1 a Shift+9) com sons da biblioteca da mesa, pra tocar na hora pra todos.
 * Guardada na pasta da mesa ({@value #FILE}): cada posicao e o id de um som (ou null = vazia).
 */
public final class SoundBoard {
    public static final String FILE = "mesa-de-efeitos.json";
    public static final int SLOTS = 9;
    private static final Gson GSON = new Gson();

    private SoundBoard() {
    }

    /** Sempre 9 posicoes. */
    public static List<String> load(Path mesaRoot) {
        List<String> out = new ArrayList<>();
        Path f = mesaRoot.resolve(FILE);
        if (Files.isRegularFile(f)) {
            try {
                List<String> read = GSON.fromJson(Files.readString(f), new TypeToken<List<String>>() { }.getType());
                if (read != null) out.addAll(read.subList(0, Math.min(SLOTS, read.size())));
            } catch (IOException | RuntimeException ignored) {
                // arquivo estragado: comeca vazia
            }
        }
        while (out.size() < SLOTS) out.add(null);
        return out;
    }

    public static void save(Path mesaRoot, List<String> slots) throws IOException {
        List<String> copy = new ArrayList<>(slots.subList(0, Math.min(SLOTS, slots.size())));
        while (copy.size() < SLOTS) copy.add(null);
        AtomicFiles.writeString(mesaRoot.resolve(FILE), GSON.toJson(copy));
    }

    /** Posicao (0 a 8) de Shift+1..9 no teclado de cima ou no numerico; -1 = outra tecla. */
    public static int slotForKey(javafx.scene.input.KeyCode code) {
        return switch (code) {
            case DIGIT1, NUMPAD1 -> 0; case DIGIT2, NUMPAD2 -> 1; case DIGIT3, NUMPAD3 -> 2;
            case DIGIT4, NUMPAD4 -> 3; case DIGIT5, NUMPAD5 -> 4; case DIGIT6, NUMPAD6 -> 5;
            case DIGIT7, NUMPAD7 -> 6; case DIGIT8, NUMPAD8 -> 7; case DIGIT9, NUMPAD9 -> 8;
            default -> -1;
        };
    }
}
