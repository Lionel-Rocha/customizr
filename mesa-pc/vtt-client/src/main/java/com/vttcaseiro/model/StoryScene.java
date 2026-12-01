package com.vttcaseiro.model;

import com.google.gson.Gson;
import com.vttcaseiro.library.AudioAssetStore;
import com.vttcaseiro.library.ImageAssetStore;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Cena de historia: uma imagem na tela de todos, com retratos, um texto e uma musica. O mestre prepara na
 * {@link Campaign} (nunca vai junto com ela) e mostra quando quiser; os jogadores so recebem {@link #forPlayers()}.
 */
public class StoryScene {

    public static final int MAX_PORTRAITS = 6;

    public static class Portrait {
        public String name = "";
        public String imageAssetId;
        /** Do lado direito da tela. */
        public boolean right;
    }

    public String id = UUID.randomUUID().toString();
    /** Titulo (aparece na tela). */
    public String title = "";
    public String text = "";
    public String imageAssetId;
    public List<Portrait> portraits = new ArrayList<>();
    /** Musica que comeca junto (vai pelo som da mesa, nao dentro da cena). */
    public String musicId;
    public String musicName;
    public String gmNotes = "";

    /** O que vai pra tela de todos. */
    public StoryScene forPlayers() {
        StoryScene s = new Gson().fromJson(new Gson().toJson(this), StoryScene.class);
        s.sanitize();
        s.gmNotes = "";
        s.musicId = null;
        s.musicName = null;
        return s;
    }

    /** Todas as imagens usadas (pra mandar ou pedir as que faltam). */
    public List<String> images() {
        List<String> out = new ArrayList<>();
        if (imageAssetId != null) out.add(imageAssetId);
        for (Portrait p : portraits) if (p.imageAssetId != null) out.add(p.imageAssetId);
        return out;
    }

    public void sanitize() {
        if (id == null || id.isBlank() || id.length() > 80) id = UUID.randomUUID().toString();
        title = clip(title, 120);
        text = clip(text, 4000);
        gmNotes = clip(gmNotes, Campaign.MAX_TEXT);
        if (!ImageAssetStore.isValidAssetId(imageAssetId)) imageAssetId = null;
        portraits = portraits == null ? new ArrayList<>() : new ArrayList<>(portraits);
        portraits.removeIf(java.util.Objects::isNull);
        while (portraits.size() > MAX_PORTRAITS) portraits.remove(portraits.size() - 1);
        for (Portrait p : portraits) {
            p.name = clip(p.name, 80);
            if (!ImageAssetStore.isValidAssetId(p.imageAssetId)) p.imageAssetId = null;
        }
        if (musicId != null && !AudioAssetStore.isValidId(musicId)) musicId = null;
        musicName = musicId == null ? null : clip(musicName, 200);
    }

    private static String clip(String s, int max) {
        return s == null ? "" : s.length() > max ? s.substring(0, max) : s;
    }
}
