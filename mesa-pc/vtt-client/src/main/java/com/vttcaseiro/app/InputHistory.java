package com.vttcaseiro.app;

import java.util.ArrayList;
import java.util.List;

/**
 * O que voce ja mandou no chat, pra voltar com a seta pra cima (igual terminal): ↑ volta, ↓ avanca, e depois da
 * mais nova volta o rascunho que estava na caixa. Repetido seguido entra uma vez so.
 */
public final class InputHistory {
    public static final int MAX = 50;

    private final List<String> lines = new ArrayList<>();
    /** Onde esta navegando (lines.size() = fora do historico, no rascunho). */
    private int pos;
    private String draft = "";

    public void add(String line) {
        if (line == null || line.isBlank()) return;
        String t = line.strip();
        if (lines.isEmpty() || !lines.get(lines.size() - 1).equals(t)) lines.add(t);
        while (lines.size() > MAX) lines.remove(0);
        reset();
    }

    /** Seta pra cima: a anterior (null = nao tem). */
    public String up(String current) {
        if (lines.isEmpty() || pos == 0) return null;
        if (pos == lines.size()) draft = current == null ? "" : current;
        pos--;
        return lines.get(pos);
    }

    /** Seta pra baixo: a seguinte, ou o rascunho depois da mais nova (null = ja esta no rascunho). */
    public String down() {
        if (pos >= lines.size()) return null;
        pos++;
        return pos == lines.size() ? draft : lines.get(pos);
    }

    /** Digitou outra coisa: a proxima ↑ comeca da mais nova de novo. */
    public void reset() {
        pos = lines.size();
        draft = "";
    }

    public List<String> lines() {
        return List.copyOf(lines);
    }
}
