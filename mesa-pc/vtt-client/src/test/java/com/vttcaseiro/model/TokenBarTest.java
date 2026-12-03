package com.vttcaseiro.model;

import com.google.gson.Gson;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Barras extras do token: no maximo 4, valores no limite, cor so #RRGGBB, e viajam pela rede (copyStateFrom/JSON). */
class TokenBarTest {

    @Test
    void keepsAtMostFourAndClampsValues() {
        TokenModel t = new TokenModel("Monge", null);
        List<TokenBar> many = new ArrayList<>();
        for (int i = 0; i < 6; i++) many.add(new TokenBar("B" + i, 3, 5, "#FF0000", true));
        t.setBars(many);
        assertEquals(TokenBar.MAX_PER_TOKEN, t.getBars().size());
        TokenBar b = new TokenBar("Ki", 50, 5, "red; -fx-effect: x", false);
        assertEquals(5, b.getValue(), "valor nao passa do maximo");
        assertEquals("#5B8DEF", b.getColor(), "cor invalida vira o padrao");
        b.setValue(-3);
        assertEquals(0, b.getValue());
    }

    @Test
    void barsTravelWithTheToken() {
        TokenModel t = new TokenModel("Barbaro", null);
        t.setBars(List.of(new TokenBar("Fúria", 2, 3, "#D9544C", true), new TokenBar("Segredo", 1, 1, "#00FF00", false)));
        TokenModel remote = new Gson().fromJson(new Gson().toJson(t), TokenModel.class);
        TokenModel local = new TokenModel("Barbaro", null);
        local.copyStateFrom(remote);
        assertEquals(2, local.getBars().size());
        assertEquals("Fúria", local.getBars().get(0).getName());
        assertEquals(2, local.getBars().get(0).getValue());
        assertFalse(local.getBars().get(1).isShared());
        remote.getBars().get(0).setValue(0);
        assertEquals(2, local.getBars().get(0).getValue(), "copia, nao a mesma barra");
    }
}
