package com.vttcaseiro.view;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Mesas online que voce ja entrou: guardadas pra entrar com um clique, sem a senha de mestre. */
class SavedJoinsTest {
    @Test
    void savesListsRenamesAndForgets(@TempDir Path base) throws Exception {
        MesaSelectorView.JoinRequest byCode = new MesaSelectorView.JoinRequest("Pedro", "ponte.exemplo", "55070", "K7P-Q2X",
                "senha-da-mesa", true, true, "segredo-do-mestre", false);
        Path f1 = MesaSelectorView.onlineFolder(base, byCode);
        SavedJoins.save(f1, byCode);
        Thread.sleep(5);
        MesaSelectorView.JoinRequest byHost = new MesaSelectorView.JoinRequest("Pedro", "26.1.2.3", "55055", "", "", false,
                false, "", false);
        Path f2 = MesaSelectorView.onlineFolder(base, byHost);
        SavedJoins.save(f2, byHost);

        List<SavedJoins.Saved> list = SavedJoins.list(base);
        assertEquals(2, list.size());
        assertEquals("Mesa 26.1.2.3", list.get(0).label(), "a ultima usada vem primeiro");
        SavedJoins.Saved code = list.get(1);
        assertEquals("Mesa K7P-Q2X", code.label());
        assertEquals("K7P-Q2X", code.request().relayCode());
        assertEquals("senha-da-mesa", code.request().tablePassword());
        assertTrue(code.request().asGm());
        assertEquals("", code.request().masterPassword());
        assertFalse(Files.readString(f1.resolve(SavedJoins.FILE)).contains("segredo-do-mestre"), "senha de mestre nunca fica gravada");

        SavedJoins.rename(f1, "Mesa da Ana");
        SavedJoins.save(f1, byCode); // entrar de novo nao perde o nome
        assertEquals("Mesa da Ana", SavedJoins.read(f1).orElseThrow().label());

        SavedJoins.forget(f2);
        assertEquals(1, SavedJoins.list(base).size());
        assertTrue(Files.isDirectory(f2), "a copia local da mesa continua");
    }
}
