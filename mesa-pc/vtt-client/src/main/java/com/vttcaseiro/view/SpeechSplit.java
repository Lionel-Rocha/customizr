package com.vttcaseiro.view;

import java.util.ArrayList;
import java.util.List;

/**
 * Separa a fala da narracao numa mensagem do chat: o que esta entre aspas ("...", “...”, «...») e o resto da linha
 * depois de um travessao no comeco ("— Parem!") vira fala, mostrada em outra cor.
 */
public final class SpeechSplit {
    public record Piece(String text, boolean speech) {
    }

    private SpeechSplit() {
    }

    public static boolean hasSpeech(String text) {
        return split(text).stream().anyMatch(Piece::speech);
    }

    public static List<Piece> split(String text) {
        List<Piece> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        StringBuilder plain = new StringBuilder();
        int i = 0;
        int n = text.length();
        boolean lineStart = true;
        while (i < n) {
            char c = text.charAt(i);
            if (lineStart) {
                // travessao no comeco da linha (pode ter espaco antes): a linha toda e fala
                int j = i;
                while (j < n && (text.charAt(j) == ' ' || text.charAt(j) == '\t')) j++;
                if (j < n && (text.charAt(j) == '—' || text.charAt(j) == '–')) {
                    int end = text.indexOf('\n', j);
                    if (end < 0) end = n;
                    flush(out, plain);
                    out.add(new Piece(text.substring(i, end), true));
                    i = end;
                    lineStart = false;
                    continue;
                }
            }
            char close = switch (c) {
                case '"' -> '"';
                case '“' -> '”';
                case '«' -> '»';
                default -> 0;
            };
            if (close != 0) {
                int end = text.indexOf(close, i + 1);
                int nl = text.indexOf('\n', i + 1);
                if (end > i + 1 && (nl < 0 || end < nl)) { // aspas fechadas na mesma linha e com algo dentro
                    flush(out, plain);
                    out.add(new Piece(text.substring(i, end + 1), true));
                    i = end + 1;
                    lineStart = false;
                    continue;
                }
            }
            plain.append(c);
            lineStart = c == '\n';
            i++;
        }
        flush(out, plain);
        return out;
    }

    private static void flush(List<Piece> out, StringBuilder plain) {
        if (plain.length() > 0) {
            out.add(new Piece(plain.toString(), false));
            plain.setLength(0);
        }
    }
}
