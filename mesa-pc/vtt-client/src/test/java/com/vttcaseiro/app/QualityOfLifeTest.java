package com.vttcaseiro.app;

import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.service.ChatCommands;
import com.vttcaseiro.service.MyTokens;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Atalhos com Ctrl/Shift/Alt, ir ate o meu token, filtro e completar do chat, procurar nas Configuracoes. */
class QualityOfLifeTest {

    @AfterEach
    void resetKeys() {
        Keybindings.resetAll();
    }

    @Test
    void comboGuardaELeComModificadores() {
        Keybindings.Combo c = new Keybindings.Combo(KeyCode.K, true, true, false);
        assertEquals("Ctrl+Shift+K", c.store());
        assertEquals(c, Keybindings.Combo.parse("Ctrl+Shift+K"));
        assertEquals(Keybindings.Combo.of(KeyCode.DIGIT1), Keybindings.Combo.parse("DIGIT1"), "o formato antigo continua valendo");
        assertNull(Keybindings.Combo.parse("Hiper+K"));
        assertNull(Keybindings.Combo.parse("NAO_EXISTE"));
        assertEquals("Ctrl+Alt+F1", new Keybindings.Combo(KeyCode.F1, true, false, true).label());
    }

    @Test
    void atalhoComCtrlEFallbackDoShift() {
        assertEquals("search", Keybindings.actionFor(new Keybindings.Combo(KeyCode.K, true, false, false), false));
        assertTrue(Keybindings.isGlobal("search"));
        assertFalse(Keybindings.isGlobal("tool.1"));
        assertNull(Keybindings.actionFor(Keybindings.Combo.of(KeyCode.K), false), "K sozinho nao e a busca");
        // Shift+R gira pro outro lado: sem atalho com Shift, vale o R
        assertEquals("rotate", Keybindings.actionFor(new Keybindings.Combo(KeyCode.R, false, true, false), true));
        assertNull(Keybindings.actionFor(new Keybindings.Combo(KeyCode.R, false, true, false), false));

        String lost = Keybindings.set("target", new Keybindings.Combo(KeyCode.K, true, false, false));
        assertEquals("search", lost, "quem tinha o atalho fica sem");
        assertNull(Keybindings.comboFor("search"));
        assertEquals("target", Keybindings.actionFor(new Keybindings.Combo(KeyCode.K, true, false, false), false));
        Keybindings.set("target", (Keybindings.Combo) null);
        assertNull(Keybindings.comboFor("target"));
    }

    @Test
    void atalhosQueNaoPodem() {
        assertNotNull(Keybindings.whyNot(new Keybindings.Combo(KeyCode.C, true, false, false)), "Ctrl+C e copiar");
        assertNotNull(Keybindings.whyNot(new Keybindings.Combo(KeyCode.DIGIT2, false, false, true)), "Alt+2 abre aba");
        assertNotNull(Keybindings.whyNot(new Keybindings.Combo(KeyCode.DIGIT3, false, true, false)), "Shift+3 e som");
        assertNotNull(Keybindings.whyNot(Keybindings.Combo.of(KeyCode.ESCAPE)));
        assertNull(Keybindings.whyNot(new Keybindings.Combo(KeyCode.G, true, false, false)));
        assertTrue(Keybindings.modifierOnly(KeyCode.SHIFT));
        assertFalse(Keybindings.modifierOnly(KeyCode.G));
    }

    private static TokenModel token(String id, String owner, String sheet, int floor) {
        TokenModel t = new TokenModel();
        t.setOwnerId(owner);
        t.setCharacterSheetId(sheet);
        t.setFloor(floor);
        return t;
    }

    @Test
    void meuTokenPassaProProximo() {
        TokenModel goblin = token("g", null, null, 0);
        TokenModel ana = token("a", "p1", null, 0);
        TokenModel corvo = token("c", "p1", null, 0);
        TokenModel beto = token("b", "p2", null, 0);
        TokenModel todos = token("t", "*", null, 0);
        todos.setOwnerId(TokenModel.EVERYONE);
        TokenModel cima = token("u", "p1", null, 1);
        List<TokenModel> all = List.of(goblin, ana, corvo, beto, todos, cima);
        List<TokenModel> mine = MyTokens.mine(all, t -> "p1".equals(t.getOwnerId()) || t.isForEveryone(), 0);
        assertEquals(List.of(ana, corvo), mine, "nem o de todos, nem outro andar, nem o do outro");
        assertSame(ana, MyTokens.next(mine, null));
        assertSame(corvo, MyTokens.next(mine, ana.getId()));
        assertSame(ana, MyTokens.next(mine, corvo.getId()), "da a volta");
        assertSame(ana, MyTokens.next(mine, "sumiu"));
        assertNull(MyTokens.next(List.of(), null));
    }

    @Test
    void filtroDoChat() {
        LogEntry roll = LogEntry.roll("Ana", "1d20 = 12");
        LogEntry talk = LogEntry.chat("Ana", "oi");
        LogEntry sys = LogEntry.system("Mesa aberta");
        LogEntry whisper = LogEntry.whisper("Beto", "Ana", "segredo");
        assertTrue(ChatFilter.ALL.shows(sys));
        assertTrue(ChatFilter.ROLLS.shows(roll));
        assertFalse(ChatFilter.ROLLS.shows(talk));
        assertTrue(ChatFilter.TALK.shows(talk));
        assertFalse(ChatFilter.TALK.shows(sys));
        assertTrue(ChatFilter.PRIVATE.shows(whisper));
        assertFalse(ChatFilter.PRIVATE.shows(talk));
        assertFalse(ChatFilter.NO_SYSTEM.shows(sys));
        assertTrue(ChatFilter.NO_SYSTEM.shows(roll));
    }

    @Test
    void completarComandos() {
        List<String> s = ChatCommands.complete("/s").stream().map(ChatCommands.Suggestion::command).toList();
        assertEquals(List.of("/sortear"), s);
        assertTrue(ChatCommands.complete("/").size() > 10);
        assertTrue(ChatCommands.complete("/r 1d20").isEmpty(), "ja tem espaco: nao mostra");
        assertTrue(ChatCommands.complete("oi").isEmpty());
        assertTrue(ChatCommands.complete("/moeda").isEmpty(), "ja completo");
        assertEquals("/calc ", ChatCommands.complete("/CA").get(0).command());
        // todo comando sugerido e entendido pelo chat
        for (ChatCommands.Suggestion sg : ChatCommands.SUGGESTIONS) {
            String typed = sg.command().endsWith(" ") ? sg.command() + "Ana oi" : sg.command();
            assertNotEquals(ChatCommands.Type.ERROR, ChatCommands.parse(typed).type(), typed);
        }
    }

    @Test
    void procurarOpcao() {
        assertEquals("musica e cancao", SettingsSearch.normalize("Música e Canção"));
        assertTrue(SettingsSearch.matches("Backup automático da mesa", "backup"));
        assertTrue(SettingsSearch.matches("Cor do seu nome no chat", "CHAT cor"));
        assertFalse(SettingsSearch.matches("Cor do seu nome no chat", "chat tema"));
        assertTrue(SettingsSearch.matches("qualquer coisa", "  "));
    }
}
