package com.vttcaseiro.service;

import com.google.gson.Gson;
import com.vttcaseiro.mob.MobSheet;
import com.vttcaseiro.model.Campaign;
import com.vttcaseiro.model.OriginalForm;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FormServiceTest {

    private static final String A = "a".repeat(64) + ".png";
    private static final String B = "b".repeat(64) + ".png";

    private static MobSheet mob(String name, String size) {
        MobSheet m = new MobSheet();
        m.setName(name);
        m.setSize(size);
        m.getSenses().add("Darkvision 60 ft.");
        return m;
    }

    @Test
    void summonsStandAroundWithoutOverlapping() {
        SceneModel scene = new SceneModel();
        double cell = scene.getGrid().getCellSize();
        TokenModel druid = new TokenModel("Lyra", null);
        druid.setOwnerId("ana");
        druid.setInitiative(14);
        scene.addToken(druid); // no canto do mapa: nada pode sair dele
        TokenModel other = new TokenModel("Wolf", null);
        other.setX(cell);
        scene.addToken(other);
        List<TokenModel> made = FormService.summon(scene, druid, mob("Wolf", "Grande"), 4, true, true, cell * 12, cell * 12);
        assertEquals(List.of("Wolf 2", "Wolf 3", "Wolf 4", "Wolf 5"), made.stream().map(TokenModel::getName).toList());
        made.forEach(scene::addToken);
        for (TokenModel t : made) {
            assertEquals("ana", t.getOwnerId());
            assertEquals(14, t.getInitiative());
            assertTrue(t.isHpVisibleToAll() && t.isSummonConcentration());
            assertTrue(t.getX() >= 0 && t.getY() >= 0 && t.getX() + 2 * cell <= cell * 12 + 1 && t.getY() + 2 * cell <= cell * 12 + 1);
            for (TokenModel o : scene.getTokens()) {
                if (o == t) continue;
                boolean apart = t.getX() + 2 * cell <= o.getX() + 1 || o.getX() + o.getWidthCells() * cell <= t.getX() + 1
                        || t.getY() + 2 * cell <= o.getY() + 1 || o.getY() + o.getHeightCells() * cell <= t.getY() + 1;
                assertTrue(apart, t.getName() + " em cima de " + o.getName());
            }
        }
        assertEquals(4, FormService.summonsOf(scene, druid).size());
        assertTrue(FormService.summonsOf(scene, other).isEmpty());
        assertEquals(FormService.MAX_SUMMONS, FormService.summon(scene, druid, mob("Rat", "Miúdo"), 999, false, false, 0, 0).size());
        TokenModel hidden = new TokenModel("Vulto", null);
        hidden.setHiddenFromPlayers(true);
        assertTrue(FormService.summon(scene, hidden, mob("Shadow", "Médio"), 1, false, false, 0, 0).get(0).isHiddenFromPlayers(),
                "quem esta escondido nao se entrega invocando");
    }

    @Test
    void theFormComesBackExactlyAsItWas() {
        TokenModel t = new TokenModel("Lyra", null);
        t.setImageAssetId(A);
        t.setWidthCells(1.5);
        t.setHeightCells(1);
        t.setVisionFeet(120);
        t.setCurrentHp(22);
        TokenModel remote = new Gson().fromJson(new Gson().toJson(t), TokenModel.class);
        OriginalForm o = FormService.transform(t, mob("Bear", "Grande"), B, true, true);
        assertEquals(B, t.getImageAssetId());
        assertEquals(2, t.getWidthCells());
        assertEquals(60, t.getVisionFeet());
        assertEquals(22, t.getCurrentHp(), "o PV nao muda");
        assertTrue(t.isFormKeepsMind());
        assertFalse(new Gson().toJson(t).contains(A), "o token nao leva a imagem original (um disfarce seria descoberto)");
        remote.copyStateFrom(t);
        assertEquals(t.getFormId(), remote.getFormId());

        FormService.revert(t, o, null, null);
        assertEquals(A, t.getImageAssetId());
        assertEquals(1.5, t.getWidthCells());
        assertEquals(120, t.getVisionFeet());
        assertNull(t.getFormId());
        assertFalse(t.isFormKeepsMind());
        remote.copyStateFrom(t);
        assertEquals(A, remote.getImageAssetId());
    }

    @Test
    void tokensWithoutAPictureAlsoComeBack() {
        TokenModel t = new TokenModel("Vulto", null);
        TokenModel remote = new Gson().fromJson(new Gson().toJson(t), TokenModel.class);
        OriginalForm o = FormService.transform(t, mob("Cat", "Miúdo"), B, false, false);
        remote.copyStateFrom(t);
        assertEquals(B, remote.getImageAssetId());
        FormService.revert(t, o, null, null);
        remote.copyStateFrom(t);
        assertNull(remote.getImageAssetId(), "a imagem da forma sai tambem pros outros");

        // sem saber como era (token copiado): usa o bloco dele
        MobSheet dragon = mob("Dragon", "Enorme");
        dragon.setPortraitImageAssetId(A);
        FormService.transform(t, mob("Cat", "Miúdo"), B, false, false);
        FormService.revert(t, null, null, dragon);
        assertEquals(A, t.getImageAssetId());
        assertEquals(3, t.getWidthCells());
        FormService.transform(t, dragon, null, false, false);
        assertEquals(A, t.getImageAssetId(), "forma sem imagem: fica a de agora");
        FormService.revert(t, null, null, null);
        assertNull(t.getFormId());
    }

    @Test
    void playersNeverReceiveTheOriginals() {
        Campaign c = new Campaign();
        c.getOriginalForms().put("t1", new OriginalForm());
        c.getOriginalForms().put("t2", null);
        c.sanitize();
        assertEquals(1, c.getOriginalForms().size());
        assertTrue(c.publicCopy().getOriginalForms().isEmpty());
        assertEquals(1, c.getOriginalForms().size());
        assertTrue(new Gson().fromJson("{}", Campaign.class).getOriginalForms().isEmpty());
    }
}
