package com.vttcaseiro.app;

import com.vttcaseiro.library.ChatLogStore;
import com.vttcaseiro.library.NoteTemplateStore;
import com.vttcaseiro.model.Handout;
import com.vttcaseiro.model.JournalLinks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Links [[Pagina]], quem cita, filtro por #etiqueta, modelos, busca no chat e historico editado/apagado. */
class JournalAndChatLogicTest {

    private static Handout page(String title, String text, String... tags) {
        Handout h = new Handout(title, text);
        h.setTags(List.of(tags));
        return h;
    }

    @Test
    void linksAreSplitFoundAndCited() {
        Handout barao = page("Barão Vermelho", "Mora no [[Castelo de Pedra]] e odeia a [[guilda dos ladrões|guilda]].", "pdm");
        Handout castelo = page("Castelo de Pedra", "Fortaleza velha.", "lugar");
        Handout guilda = page("Guilda dos Ladrões", "Sabem do [[Barao vermelho]].");
        List<Handout> pool = List.of(barao, castelo, guilda);

        List<JournalLinks.Part> parts = JournalLinks.split(barao.getText());
        assertEquals(5, parts.size());
        assertEquals("Castelo de Pedra", parts.get(1).text());
        assertTrue(parts.get(1).isLink());
        assertEquals("guilda", parts.get(3).text(), "o texto depois do | e o que aparece");
        assertEquals("guilda dos ladrões", parts.get(3).target());

        assertSame(castelo, JournalLinks.find("castelo de pedra", pool));
        assertSame(guilda, JournalLinks.find("Guilda dos Ladroes", pool), "sem acento e sem maiuscula");
        assertNull(JournalLinks.find("Torre", pool));

        assertEquals(List.of(guilda), JournalLinks.citedBy(barao, pool), "a guilda cita o barão (sem acento)");
        assertEquals(List.of(barao), JournalLinks.citedBy(castelo, pool));
        assertTrue(JournalLinks.citedBy(guilda, List.of(guilda)).isEmpty());

        assertEquals("Mora no Castelo de Pedra e odeia a guilda.", JournalLinks.preview(barao, 200));
        assertEquals("Mora no Cast…", JournalLinks.preview(barao, 13));
        assertTrue(JournalLinks.split("sem link nenhum [[ ]] nem [[]]").stream().noneMatch(JournalLinks.Part::isLink));
    }

    @Test
    void tagsAreCleanedAndFiltered() {
        Handout h = page("Taverna do Javali", "Cerveja boa, dono suspeito.", "#Lugar", "lugar", " pista ", "", "#");
        assertEquals(List.of("Lugar", "pista"), h.getTags(), "sem # e sem repetir");
        assertEquals(List.of("pdm", "lugar", "pista"), Handout.parseTags("pdm, lugar #pista"));

        assertTrue(JournalLinks.matches(h, ""));
        assertTrue(JournalLinks.matches(h, "#lug"));
        assertTrue(JournalLinks.matches(h, "#pista suspeito"));
        assertFalse(JournalLinks.matches(h, "#pdm"));
        assertTrue(JournalLinks.matches(h, "javali"));
        assertFalse(JournalLinks.matches(h, "dragão"));

        Handout many = new Handout("x", "");
        many.setTags(java.util.stream.IntStream.range(0, 30).mapToObj(i -> "e" + i).toList());
        assertEquals(Handout.MAX_TAGS, many.getTags().size());
        assertEquals(List.of("e0", "Lugar", "pista"), JournalLinks.allTags(List.of(h, page("y", "", "PISTA", "e0"))));
    }

    @Test
    void templatesKeepTheBuiltInsAndMine(@TempDir Path dir) throws Exception {
        NoteTemplateStore store = new NoteTemplateStore(dir.resolve("modelos").resolve("anotacoes.json"));
        assertEquals(NoteTemplateStore.BUILT_IN.size(), store.all().size());
        assertTrue(store.mine().isEmpty());

        store.save("Vilão", "Plano:\nFraqueza:\n", List.of("pdm", "vilão"));
        store.save("vilão", "Plano maligno:\n", List.of("pdm"));
        assertEquals(1, store.mine().size(), "mesmo nome troca");
        assertEquals("Plano maligno:\n", store.mine().get(0).text());
        assertFalse(store.mine().get(0).builtIn());
        assertThrows(java.io.IOException.class, () -> store.save("PdM", "x", List.of()), "nome de modelo pronto");

        store.delete("VILÃO");
        assertTrue(store.mine().isEmpty());
    }

    @Test
    void chatSearchIgnoresCaseAndAccents() {
        List<ChatLogStore.Line> lines = List.of(
                new ChatLogStore.Line(1, LogEntry.chat("Ana", "Vamos à Taverna")),
                new ChatLogStore.Line(2, LogEntry.chat("Beto", "taverna de novo?")),
                new ChatLogStore.Line(3, LogEntry.chat("Ana", "não, à floresta")));
        List<ChatLogStore.Line> found = ChatSearch.find(lines, ChatSearch.normalize("TAVÉRNA"), null, 10);
        assertEquals(2, found.size());
        assertEquals(2, found.get(0).time(), "mais nova primeiro");
        assertEquals(1, ChatSearch.find(lines, "taverna", "ana", 10).size());
        assertEquals(2, ChatSearch.find(lines, "", "Ana", 10).size(), "so o autor");
        assertTrue(ChatSearch.find(lines, "", null, 10).isEmpty());
        assertEquals(1, ChatSearch.find(lines, "taverna", null, 1).size());
    }

    @Test
    void historyKeepsEditsAndForgetsDeleted(@TempDir Path dir) {
        ChatLogStore store = new ChatLogStore(dir);
        LogEntry a = LogEntry.chat("Ana", "oi").withChatId("abc-1");
        LogEntry b = LogEntry.chat("Beto", "tchau").withChatId("abc-2");
        LogEntry local = LogEntry.chat("Eu", "sozinho");
        store.append(a);
        store.append(b);
        store.append(local);
        store.replace(a, a.withEditedText("olá"));
        store.replace(b, null);
        store.replace(local, local.withEditedText("sozinho mesmo"));
        List<LogEntry> back = store.loadLast(10);
        assertEquals(2, back.size());
        assertEquals("olá", back.get(0).text());
        assertTrue(back.get(0).edited());
        assertEquals("abc-1", back.get(0).chatId());
        assertEquals("sozinho mesmo", back.get(1).text());
    }

    @Test
    void chatMetaComesFromTheServerMessage() {
        com.vttcaseiro.net.NetMessage m = com.vttcaseiro.net.NetMessage.chat("Ana", "concordo");
        m.chatId = "x-9";
        m.replyId = "x-3";
        m.replyAuthor = "Beto";
        m.replyText = "vamos?";
        m.own = Boolean.TRUE;
        LogEntry e = Main.withChatMeta(LogEntry.chat("Ana", "concordo"), "x-9", m);
        assertEquals("x-9", e.chatId());
        assertTrue(e.isReply());
        assertEquals("Beto", e.replyAuthor());
        assertTrue(e.own());
        LogEntry other = Main.withChatMeta(LogEntry.chat("Ana", "outra"), "x-10", m);
        assertFalse(other.isReply(), "mensagem de outra id nao pega a resposta");
        assertEquals("x-10", other.chatId());
    }
}
