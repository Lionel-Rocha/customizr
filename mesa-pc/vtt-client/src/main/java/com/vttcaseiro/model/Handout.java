package com.vttcaseiro.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Uma entrada do diario: anotacao do mestre (texto + imagem opcional) que
 * ele revela aos jogadores na hora certa -- a carta do vilao, o mapa do
 * tesouro, o retrato do NPC. So o mestre cria e edita; os jogadores so
 * recebem as reveladas.
 */
public class Handout {
    public static final int MAX_TEXT = 20000;

    private String id = UUID.randomUUID().toString();
    private String title = "";
    private String text = "";
    private String imageAssetId;
    private boolean revealed;
    /** Anotacao de jogador compartilhada com o grupo: quem escreveu (o servidor carimba). */
    private String author;
    /** Pra quem vai (nomes dos jogadores); vazio = todos. */
    private List<String> recipients = new ArrayList<>();

    public Handout() {
    }

    public Handout(String title, String text) {
        setTitle(title);
        setText(text);
    }

    public String getId() { return id; }

    public String getTitle() { return title == null || title.isBlank() ? "(sem titulo)" : title; }
    public void setTitle(String title) { this.title = title == null ? "" : title.strip(); }

    public String getText() { return text == null ? "" : text; }

    public void setText(String text) {
        String t = text == null ? "" : text;
        this.text = t.length() > MAX_TEXT ? t.substring(0, MAX_TEXT) : t;
    }

    public String getImageAssetId() { return imageAssetId; }
    public void setImageAssetId(String imageAssetId) { this.imageAssetId = imageAssetId; }

    public List<String> getRecipients() {
        if (recipients == null) recipients = new ArrayList<>();
        return recipients;
    }

    public void setRecipients(List<String> names) {
        getRecipients().clear();
        if (names == null) return;
        for (String n : names) if (n != null && !n.isBlank() && !recipients.contains(n.strip())) recipients.add(n.strip());
    }

    /** Este jogador recebe? (sem lista: todos) */
    public boolean isFor(String playerName) {
        return getRecipients().isEmpty() || (playerName != null && getRecipients().contains(playerName));
    }

    public String getAuthor() { return author; }
    public void setAuthor(String author) { this.author = author; }

    public static final int MAX_TAGS = 12;
    public static final int MAX_TAG_LENGTH = 30;

    /** Etiquetas ("pdm", "lugar", "pista"...) pra filtrar o diario. */
    private List<String> tags = new ArrayList<>();

    public List<String> getTags() {
        if (tags == null) tags = new ArrayList<>();
        return tags;
    }

    /** Guarda sem # na frente, sem repetir (maiuscula/acento nao contam) e no maximo {@link #MAX_TAGS}. */
    public void setTags(java.util.Collection<String> list) {
        List<String> clean = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        if (list != null) {
            for (String raw : list) {
                if (raw == null) continue;
                String t = raw.strip().replaceFirst("^#+", "").replaceAll("\\s+", " ").strip();
                if (t.isEmpty()) continue;
                if (t.length() > MAX_TAG_LENGTH) t = t.substring(0, MAX_TAG_LENGTH).strip();
                if (seen.add(JournalLinks.key(t)) && clean.size() < MAX_TAGS) clean.add(t);
            }
        }
        tags = clean;
    }

    /** "pdm, lugar #pista" -> [pdm, lugar, pista]. */
    public static List<String> parseTags(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String part : text.split("[,;#]")) if (!part.isBlank()) out.add(part.strip());
        return out;
    }

    public boolean isRevealed() { return revealed; }
    public void setRevealed(boolean revealed) { this.revealed = revealed; }

    /** Copia com id novo e o titulo dado: mesmo texto, imagem e etiquetas; escondida, pra todos e sem autor. */
    public Handout duplicate(String newTitle) {
        Handout h = new Handout(newTitle, getText());
        h.setImageAssetId(imageAssetId);
        h.setTags(getTags());
        return h;
    }

    /** "Nome (cópia)", "Nome (cópia 2)"... o primeiro que ninguem da lista usa. */
    public static String copyTitle(String title, java.util.Collection<Handout> pool) {
        String base = (title == null || title.isBlank() ? "Anotação" : title.strip()) + " (cópia";
        java.util.Set<String> used = new java.util.HashSet<>();
        if (pool != null) for (Handout h : pool) if (h != null) used.add(JournalLinks.key(h.getTitle()));
        String t = base + ")";
        for (int n = 2; used.contains(JournalLinks.key(t)); n++) t = base + " " + n + ")";
        return t;
    }
}
