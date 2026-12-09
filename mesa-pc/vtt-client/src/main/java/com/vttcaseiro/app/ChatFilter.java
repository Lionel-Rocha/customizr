package com.vttcaseiro.app;

/** Filtro do chat (o seletor em cima da conversa): o que aparece na lista. So muda a tela, nada e apagado. */
public enum ChatFilter {
    ALL("Tudo"),
    ROLLS("Só rolagens"),
    TALK("Só conversa"),
    PRIVATE("Só sussurros e escondidas"),
    NO_SYSTEM("Sem avisos do programa");

    private final String label;

    ChatFilter(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public boolean shows(LogEntry e) {
        if (e == null) return false;
        return switch (this) {
            case ALL -> true;
            case ROLLS -> e.type() == LogEntry.Type.ROLL || e.type() == LogEntry.Type.DAMAGE || e.type() == LogEntry.Type.HEAL;
            case TALK -> e.type() == LogEntry.Type.CHAT;
            case PRIVATE -> e.privacy() != null;
            case NO_SYSTEM -> e.type() != LogEntry.Type.SYSTEM;
        };
    }
}
