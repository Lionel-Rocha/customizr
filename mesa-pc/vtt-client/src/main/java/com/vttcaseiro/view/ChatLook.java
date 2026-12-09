package com.vttcaseiro.view;

/** Letra do chat escolhida em Configuracoes: tamanho (0 = o do tema) e cor (null = a do tema). */
public final class ChatLook {
    private static volatile int fontSize;
    private static volatile String textColor;

    private ChatLook() {
    }

    public static void set(int size, String color) {
        fontSize = size <= 0 ? 0 : Math.max(9, Math.min(32, size));
        textColor = color == null || !color.matches("#[0-9A-Fa-f]{6}") ? null : color;
    }

    /** Estilo do texto da mensagem; link e emote ficam com a cor deles (so o tamanho muda). */
    static String textStyle(boolean label, boolean ownColor) {
        StringBuilder s = new StringBuilder();
        if (fontSize > 0) s.append("-fx-font-size: ").append(fontSize).append("px;");
        if (textColor != null && !ownColor) s.append(label ? "-fx-text-fill: " : "-fx-fill: ").append(textColor).append(';');
        return s.toString();
    }
}
