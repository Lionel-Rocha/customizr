package com.vttcaseiro.library;

import com.vttcaseiro.model.Handout;
import com.vttcaseiro.model.MapPin;
import com.vttcaseiro.model.SceneModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Lixeira da mesa, nota do mestre no token e o diario exportado em HTML. */
class Round4LibraryTest {

    @Test
    void trashKeepsScenesAndNotesUntilRestoredOrExpired(@TempDir Path mesa) throws Exception {
        TableTrash trash = new TableTrash(mesa);
        assertTrue(trash.list().isEmpty());
        SceneModel scene = new SceneModel();
        scene.setName("Cripta");
        scene.getPins().add(new MapPin(10, 20, "Porta", "info"));
        TableTrash.Item s = trash.putScene("Cripta", scene);
        Handout h = new Handout("Bartolomeu", "Taverneiro [[Porto]]");
        h.setTags(List.of("npc"));
        h.setRevealed(true);
        TableTrash.Item n = trash.putNote(TableTrash.JOURNAL, h);

        // outra instancia (programa reaberto) ve o mesmo
        TableTrash again = new TableTrash(mesa);
        List<TableTrash.Item> items = again.list();
        assertEquals(2, items.size());
        assertEquals(n.id(), items.get(0).id(), "a mais nova primeiro");
        assertEquals("Porta", again.loadScene(s).getPins().get(0).getTitle());
        Handout back = again.loadNote(n);
        assertEquals(h.getId(), back.getId());
        assertEquals("Taverneiro [[Porto]]", back.getText());
        assertEquals(List.of("npc"), back.getTags());

        again.remove(s.id());
        assertEquals(1, again.list().size());
        assertEquals(1, countJson(mesa.resolve("lixeira")) - 1, "o arquivo da cena saiu (sobra o da nota e o indice)");

        // venceu: some sozinha
        List<TableTrash.Item> left = again.purge(n.deletedAt() + (TableTrash.KEEP_DAYS + 1) * 24L * 3600 * 1000);
        assertTrue(left.isEmpty());
        assertEquals(1, countJson(mesa.resolve("lixeira")), "so o indice");
    }

    @Test
    void trashHasALimitAndCanBeEmptied(@TempDir Path mesa) throws Exception {
        TableTrash trash = new TableTrash(mesa);
        for (int i = 0; i < TableTrash.MAX_ITEMS + 5; i++) trash.putNote(TableTrash.MY_NOTE, new Handout("N" + i, "x"));
        assertEquals(TableTrash.MAX_ITEMS, trash.list().size());
        trash.empty();
        assertTrue(trash.list().isEmpty());
        assertEquals(1, countJson(mesa.resolve("lixeira")));
    }

    @Test
    void brokenTrashIndexIsJustEmpty(@TempDir Path mesa) throws Exception {
        Files.createDirectories(mesa.resolve("lixeira"));
        Files.writeString(mesa.resolve("lixeira/lixeira.json"), "{nao e json");
        assertTrue(new TableTrash(mesa).list().isEmpty());
    }

    @Test
    void tokenNotesStayOnDiskAndBlankRemoves(@TempDir Path mesa) {
        TokenNotes notes = new TokenNotes(mesa);
        assertNull(notes.get("t1"));
        notes.set("t1", "  tem a chave da cripta  ");
        notes.set("t2", "x".repeat(TokenNotes.MAX_LENGTH + 50));
        TokenNotes again = new TokenNotes(mesa);
        assertEquals("tem a chave da cripta", again.get("t1"));
        assertEquals(TokenNotes.MAX_LENGTH, again.get("t2").length());
        again.set("t1", "   ");
        assertNull(new TokenNotes(mesa).get("t1"));
        assertNull(again.get(null));
    }

    @Test
    void journalExportLinksPagesAndEscapes() {
        Handout tavern = new Handout("Taverna do Corvo", "Dono: [[Bartolomeu]]. Perto de [[Porto Velho|o porto]] e [[Sumido]]. <script>x</script>");
        tavern.setTags(List.of("lugar"));
        tavern.setImageAssetId("a".repeat(64) + ".png");
        Handout bart = new Handout("Bartolomeu", "Taverneiro & desconfiado.");
        Handout port = new Handout("Porto Velho", "Cidade.");
        port.setAuthor("Ana");
        String html = JournalExport.toHtml("Minha <mesa>", List.of(tavern, bart, port),
                id -> "data:image/png;base64,AAAA");
        assertTrue(html.startsWith("<!DOCTYPE html>"));
        assertTrue(html.contains("<title>Minha &lt;mesa&gt; - Diário</title>"));
        // ordem alfabetica: Bartolomeu p1, Porto Velho p2, Taverna p3
        assertTrue(html.contains("<section id=\"p1\">\n<h2>Bartolomeu</h2>"));
        assertTrue(html.contains("<a class=\"link\" href=\"#p1\">Bartolomeu</a>"));
        assertTrue(html.contains("<a class=\"link\" href=\"#p2\">o porto</a>"));
        assertTrue(html.contains("<span class=\"missing\">Sumido</span>"));
        assertTrue(html.contains("&lt;script&gt;x&lt;/script&gt;"));
        assertFalse(html.contains("<script>"));
        assertTrue(html.contains("Taverneiro &amp; desconfiado."));
        assertTrue(html.contains("Citada em: <a class=\"link\" href=\"#p3\">Taverna do Corvo</a>"));
        assertTrue(html.contains("<span class=\"tag\">#lugar</span>"));
        assertTrue(html.contains("<img alt=\"\" src=\"data:image/png;base64,AAAA\">"));
        assertTrue(html.contains("Escrita por: Ana"));
        assertTrue(html.contains("Anotações: 3"));
        assertTrue(html.contains("<html lang=\"pt-BR\">"));
    }

    @Test
    void journalExportTranslatesOnlyTheFixedTexts() {
        Handout h = new Handout("Diário", "Citada em: nada");
        java.util.Map<String, String> en = java.util.Map.of("Diário", "Journal", "Índice", "Contents", "Anotações: ", "Notes: ",
                "Diário exportado em ", "Journal exported on ");
        String html = JournalExport.toHtml("", List.of(h), id -> null, s -> en.getOrDefault(s, s), "en");
        assertTrue(html.contains("<html lang=\"en\">"));
        assertTrue(html.contains("<title>Journal - Journal</title>"));
        assertTrue(html.contains(">Contents</h2>"));
        assertTrue(html.contains("Journal exported on "));
        assertTrue(html.contains("Notes: 1"));
        assertTrue(html.contains("<h2>Diário</h2>"), "titulo escrito pela pessoa fica como esta");
        assertTrue(html.contains("Citada em: nada"), "texto da pessoa fica como esta");
    }

    @Test
    void journalExportIgnoresImagesThatAreNotDataUris() {
        Handout h = new Handout("A", "b");
        h.setImageAssetId("x.png");
        String html = JournalExport.toHtml("", List.of(h), id -> "javascript:alert(1)");
        assertFalse(html.contains("<img"));
        assertTrue(JournalExport.toHtml(null, List.of(), id -> null).contains("Nada no diário ainda."));
    }

    @Test
    void duplicateCopiesContentButNotIdentityOrVisibility() {
        Handout h = new Handout("Goblin", "Fraco.");
        h.setTags(List.of("npc"));
        h.setImageAssetId("img.png");
        h.setRevealed(true);
        h.setAuthor("Ana");
        h.setRecipients(List.of("Bia"));
        Handout c = h.duplicate(Handout.copyTitle(h.getTitle(), List.of(h)));
        assertNotEquals(h.getId(), c.getId());
        assertEquals("Goblin (cópia)", c.getTitle());
        assertEquals("Fraco.", c.getText());
        assertEquals(List.of("npc"), c.getTags());
        assertEquals("img.png", c.getImageAssetId());
        assertFalse(c.isRevealed());
        assertNull(c.getAuthor());
        assertTrue(c.getRecipients().isEmpty());
        assertEquals("Goblin (cópia 2)", Handout.copyTitle("Goblin", List.of(h, c)));
    }

    @Test
    void pinRemembersItsNote() {
        MapPin pin = new MapPin(0, 0, "Taverna", "info");
        assertNull(pin.getLinkedNote());
        pin.setLinkedNote("  Taverna do Corvo ");
        assertEquals("Taverna do Corvo", pin.getLinkedNote());
        pin.setLinkedNote(" ");
        assertNull(pin.getLinkedNote());
    }

    private static long countJson(Path dir) throws Exception {
        try (var s = Files.list(dir)) {
            return s.filter(p -> p.toString().endsWith(".json")).count();
        }
    }
}
