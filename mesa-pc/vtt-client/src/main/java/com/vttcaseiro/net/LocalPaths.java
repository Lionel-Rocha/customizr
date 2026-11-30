package com.vttcaseiro.net;

import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.mob.MobSheet;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;

/**
 * Caminho de arquivo e so do computador de cada um ("C:\\Users\\Ana\\foto.png"): nao abre no dos outros, mostra o nome
 * do usuario, e um caminho de rede malicioso faria o programa de outra pessoa tentar abrir um servidor estranho.
 * Na mesa a imagem vai pelo id (hash); os caminhos saem de tudo que chega pela rede.
 */
final class LocalPaths {
    private LocalPaths() {
    }

    static void strip(NetMessage m) {
        if (m == null) return;
        strip(m.token);
        strip(m.scene);
        CharacterSheet c = m.character;
        if (c != null) c.setPortraitImagePath(null);
        MobSheet mob = m.mob;
        if (mob != null) mob.setPortraitImagePath(null);
    }

    static void strip(SceneModel scene) {
        if (scene == null) return;
        scene.setBackgroundImagePath(null);
        for (TokenModel t : scene.getTokens()) strip(t);
    }

    static void strip(TokenModel t) {
        if (t != null) t.setImagePath(null);
    }
}
