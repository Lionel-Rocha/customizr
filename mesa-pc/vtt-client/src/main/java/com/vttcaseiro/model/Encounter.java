package com.vttcaseiro.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * O combate em andamento numa cena: rodada, de quem e o turno e os efeitos
 * com duracao ("Bencao: 10 rodadas"). Vive dentro da {@link SceneModel}
 * (entao e salvo com a cena) e viaja pela rede inteiro em "encounter_sync".
 * A ORDEM nao e guardada: e sempre a iniciativa atual dos tokens (ver
 * EncounterService.order), entao editar uma iniciativa ja reordena.
 */
public class Encounter {

    /** Efeito que acaba sozinho depois de N rodadas. */
    public static class TimedEffect {
        private String id = UUID.randomUUID().toString();
        private String tokenId;
        private String name;
        private int remainingRounds;

        public TimedEffect() {
        }

        public TimedEffect(String tokenId, String name, int rounds) {
            this.tokenId = tokenId;
            this.name = name;
            this.remainingRounds = rounds;
        }

        public String getId() { return id; }
        public String getTokenId() { return tokenId; }
        public String getName() { return name; }
        public int getRemainingRounds() { return remainingRounds; }
        public void setRemainingRounds(int r) { this.remainingRounds = r; }
    }

    private boolean active;
    /** Monstros iguais (mesma ficha de monstro) rolam uma iniciativa so e jogam no mesmo turno. */
    private boolean groupMonsters;

    public boolean isGroupMonsters() { return groupMonsters; }
    public void setGroupMonsters(boolean group) { this.groupMonsters = group; }
    private int round;
    private String currentTokenId;
    private List<TimedEffect> timedEffects = new ArrayList<>();

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public int getRound() { return round; }
    public void setRound(int round) { this.round = round; }

    public String getCurrentTokenId() { return currentTokenId; }
    public void setCurrentTokenId(String id) { this.currentTokenId = id; }

    /** Ids dos tokens que ja usaram a reacao (volta no comeco do turno de cada um). */
    private List<String> reactionsUsed = new ArrayList<>();

    public boolean isReactionUsed(String tokenId) {
        return reactionsUsed != null && reactionsUsed.contains(tokenId);
    }

    /** @return mudou alguma coisa? */
    public boolean setReactionUsed(String tokenId, boolean used) {
        if (tokenId == null || used == isReactionUsed(tokenId)) return false;
        if (reactionsUsed == null) reactionsUsed = new ArrayList<>(); // cena salva antes disto existir
        return used ? reactionsUsed.add(tokenId) : reactionsUsed.remove(tokenId);
    }

    public void clearReactions() {
        reactionsUsed = new ArrayList<>();
    }

    /** Habilidades com Recharge ja gastas: "idDoToken|Fire Breath" (o d6 devolve no comeco da vez do monstro). */
    private List<String> rechargeUsed = new ArrayList<>();

    public boolean isRechargeUsed(String tokenId, String ability) {
        return rechargeUsed != null && rechargeUsed.contains(tokenId + "|" + ability);
    }

    /** @return mudou alguma coisa? */
    public boolean setRechargeUsed(String tokenId, String ability, boolean used) {
        if (tokenId == null || ability == null || used == isRechargeUsed(tokenId, ability)) return false;
        if (rechargeUsed == null) rechargeUsed = new ArrayList<>(); // cena salva antes disto existir
        String key = tokenId + "|" + ability;
        return used ? rechargeUsed.add(key) : rechargeUsed.remove(key);
    }

    /** Relogio do turno: segundos por turno (0 = desligado), pausado e quantas vezes o mestre reiniciou. */
    private int turnSeconds;
    private boolean timerPaused;
    private int timerResets;

    public int getTurnSeconds() { return turnSeconds; }
    public void setTurnSeconds(int s) { this.turnSeconds = Math.max(0, Math.min(3600, s)); }
    public boolean isTimerPaused() { return timerPaused; }
    public void setTimerPaused(boolean p) { this.timerPaused = p; }
    public int getTimerResets() { return timerResets; }
    public void restartTimer() { timerResets++; timerPaused = false; }

    public List<TimedEffect> getTimedEffects() {
        if (timedEffects == null) timedEffects = new ArrayList<>();
        return timedEffects;
    }
}
