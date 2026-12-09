package com.vttcaseiro.service;

import com.vttcaseiro.app.LogEntry;
import com.vttcaseiro.library.ChatLogStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** /sortear, /moeda, /calc e a conversa salva em texto. */
class Round11LogicTest {

    @Test
    void newChatCommands() {
        assertEquals(ChatCommands.Type.DRAW, ChatCommands.parse("/sortear").type());
        ChatCommands.Command c = ChatCommands.parse("/sortear Ana, Beto; porta");
        assertEquals(ChatCommands.Type.DRAW, c.type());
        assertEquals(List.of("Ana", "Beto", "porta"), ChatCommands.drawOptions(c.text()));
        assertEquals(List.of("A"), ChatCommands.drawOptions(" A , ,A"), "vazios e repetidos saem");
        assertEquals(ChatCommands.Type.COIN, ChatCommands.parse("/moeda").type());
        assertEquals(ChatCommands.Type.CALC, ChatCommands.parse("/calc (2d6+3)*2").type());
        assertEquals("(2d6+3)*2", ChatCommands.parse("/calc (2d6+3)*2").text());
        assertEquals(ChatCommands.Type.ERROR, ChatCommands.parse("/calc").type());
        assertTrue(ChatCommands.HELP.contains("/sortear"));
    }

    @Test
    void conversationIsSavedAsTextPerDay(@TempDir Path dir) throws Exception {
        ChatLogStore store = new ChatLogStore(dir);
        store.append(LogEntry.chat("Ana", "Oi\nmesa"));
        store.append(LogEntry.system("Começou o combate."));
        List<Path> files;
        try (var s = Files.list(store.textDir())) {
            files = s.toList();
        }
        assertEquals(1, files.size());
        assertTrue(files.get(0).getFileName().toString().matches("\\d{4}-\\d{2}-\\d{2}\\.txt"));
        String text = Files.readString(files.get(0), StandardCharsets.UTF_8);
        assertTrue(text.matches("(?s)\\[\\d\\d:\\d\\d] Ana: Oi\\R {8}mesa\\R\\[\\d\\d:\\d\\d] \\* Começou o combate\\.\\R"), text);
        assertEquals(2, store.loadLast(10).size(), "o historico de sempre continua");
    }
}
