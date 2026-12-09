package com.vttcaseiro.model;

import java.util.ArrayList;
import java.util.List;

/** Um mapa: imagem de fundo, grade e a lista de tokens nele. Guardar isso
 * separado da parte visual (JavaFX) e proposital -- quando a Fase 2 (rede)
 * chegar, e este objeto que vai ser serializado/enviado, nao os Nodes da tela. */
public class SceneModel {
    private String name = "Novo mapa";
    private String backgroundImagePath;
    /** Bytes da imagem de fundo em Base64 (ver com.vttcaseiro.net.ImageCodec).
     * Ainda nao e preenchido em lugar nenhum do codigo -- isso e o proximo
     * passo depois da reestruturacao de servicos: codificar aqui quando o
     * mestre hospeda, e preferir isto a backgroundImagePath ao desenhar o
     * mapa num cliente que nao e o criador. */
    private String backgroundImageData;
    /** Id do asset no ImageAssetStore da mesa (ver com.vttcaseiro.library.
     * ImageAssetStore) -- mesma ideia de TokenModel.imageAssetId. Se dois
     * mapas usarem a mesma imagem de fundo (uma reaproveitada de outra
     * sessao, por exemplo), os bytes ficam guardados uma unica vez. */
    private String backgroundImageAssetId;
    private GridSettings grid = new GridSettings();
    private List<TokenModel> tokens = new ArrayList<>();
    /** Combate em andamento (rodada/turno/efeitos com duracao). */
    private Encounter encounter = new Encounter();

    public Encounter getEncounter() {
        if (encounter == null) encounter = new Encounter();
        return encounter;
    }

    /** Neblina de guerra (casas reveladas). */
    private Fog fog = new Fog();
    /** Paredes e portas (bloqueiam visao e movimento). */
    private List<Wall> walls = new ArrayList<>();
    /** Visao dinamica: cada jogador so ve o que os tokens dele enxergam. */
    private boolean visionEnabled;
    /** Clima animado por cima do mapa: "" (nenhum), chuva, tempestade, neve, neblina, cinzas. */
    private String weather;

    public static final String[] WEATHERS = {"", "chuva", "tempestade", "neve", "neblina", "cinzas"};

    public String getWeather() {
        for (String w : WEATHERS) if (w.equals(weather)) return w;
        return "";
    }

    public void setWeather(String weather) {
        this.weather = weather == null || weather.isBlank() ? null : weather;
    }
    /** Cena escura: so enxerga ate a visao no escuro / luz do token. */
    private boolean dark;
    public static final int MAX_WALLS = 3000;

    /** Objetos soltos no mapa (imagens por cima do fundo). Ordem = ordem de desenho. */
    private List<MapObject> objects = new ArrayList<>();
    public static final int MAX_OBJECTS = 500;

    public List<MapObject> getObjects() {
        if (objects == null) objects = new ArrayList<>();
        return objects;
    }

    public void setObjects(List<MapObject> list) {
        objects = new ArrayList<>();
        if (list == null) return;
        for (MapObject o : list) {
            if (o == null || objects.size() >= MAX_OBJECTS) continue;
            o.sanitize();
            if (o.getAssetId() != null || o.isScar()) objects.add(o);
        }
    }

    public java.util.Optional<MapObject> findObject(String id) {
        return getObjects().stream().filter(o -> o.getId().equals(id)).findFirst();
    }

    public List<MapObject> visibleObjects(boolean gm) {
        if (gm) return new ArrayList<>(getObjects());
        List<MapObject> out = new ArrayList<>();
        for (MapObject o : getObjects()) if (!o.isHidden()) out.add(o);
        return out;
    }

    /** Pins (pontos de informacao / atalhos pra outras cenas). */
    private List<MapPin> pins = new ArrayList<>();
    public static final int MAX_PINS = 500;
    public static final int MAX_ZONES = 300;

    /** Zonas (armadilha, portal, dano, terreno dificil, aviso). So o mestre ve as que nao sao visiveis. */
    private List<MapZone> zones = new ArrayList<>();

    public List<MapZone> getZones() {
        if (zones == null) zones = new ArrayList<>();
        return zones;
    }

    public void setZones(List<MapZone> list) {
        zones = new ArrayList<>(list == null ? List.of() : list);
        zones.removeIf(java.util.Objects::isNull);
        if (zones.size() > MAX_ZONES) zones = new ArrayList<>(zones.subList(0, MAX_ZONES));
    }

    public java.util.Optional<MapZone> findZone(String id) {
        return getZones().stream().filter(z -> z.getId().equals(id)).findFirst();
    }

    /** As zonas que um jogador pode ver (so as marcadas como visiveis). */
    public List<MapZone> visibleZones(boolean gm) {
        if (gm) return new ArrayList<>(getZones());
        List<MapZone> out = new ArrayList<>();
        for (MapZone z : getZones()) if (z.isVisibleToPlayers()) out.add(z);
        return out;
    }

    public List<MapPin> getPins() {
        if (pins == null) pins = new ArrayList<>();
        return pins;
    }

    public void setPins(List<MapPin> list) {
        pins = new ArrayList<>();
        if (list == null) return;
        for (MapPin p : list) {
            if (p == null || pins.size() >= MAX_PINS) continue;
            p.sanitize();
            pins.add(p);
        }
    }

    public java.util.Optional<MapPin> findPin(String id) {
        return getPins().stream().filter(p -> p.getId().equals(id)).findFirst();
    }

    /** Os pins que um jogador pode ver (sem os ocultos). */
    public List<MapPin> visiblePins(boolean gm) {
        if (gm) return new ArrayList<>(getPins());
        List<MapPin> out = new ArrayList<>();
        for (MapPin p : getPins()) if (!p.isHidden()) out.add(p);
        return out;
    }

    public List<Wall> getWalls() {
        if (walls == null) walls = new ArrayList<>();
        return walls;
    }

    public void setWalls(List<Wall> list) {
        walls = new ArrayList<>(list == null ? List.of() : list);
        if (walls.size() > MAX_WALLS) walls = new ArrayList<>(walls.subList(0, MAX_WALLS));
    }

    public java.util.Optional<Wall> findWall(String id) {
        return getWalls().stream().filter(w -> w.getId().equals(id)).findFirst();
    }

    public boolean isVisionEnabled() { return visionEnabled; }

    /** Cena escondida (mestre preparando): jogador recebe so uma cena vazia com o aviso, nada do que tem nela. */
    private boolean hiddenFromPlayers;

    public boolean isHiddenFromPlayers() { return hiddenFromPlayers; }

    /** Entrada do grupo (centro, em pixels do mapa): ao abrir a cena, o grupo da cena anterior aparece aqui. */
    private Double entryX;
    private Double entryY;
    private int entryFloor;

    public boolean hasEntry() {
        return entryX != null && entryY != null && Double.isFinite(entryX) && Double.isFinite(entryY);
    }
    public double getEntryX() { return hasEntry() ? entryX : 0; }
    public double getEntryY() { return hasEntry() ? entryY : 0; }
    public int getEntryFloor() { return Math.max(0, entryFloor); }
    public void setEntry(double x, double y, int floor) {
        this.entryX = x;
        this.entryY = y;
        this.entryFloor = Math.max(0, floor);
    }
    public void clearEntry() {
        entryX = null;
        entryY = null;
        entryFloor = 0;
    }
    public void setHiddenFromPlayers(boolean hidden) { this.hiddenFromPlayers = hidden; }
    public void setVisionEnabled(boolean visionEnabled) { this.visionEnabled = visionEnabled; }

    public boolean isDark() { return dark; }
    public void setDark(boolean dark) { this.dark = dark; }

    /** Cena em penumbra (crepusculo, luar forte): tudo e penumbra, a visao no escuro vira luz plena. Escura manda. */
    private boolean dim;
    /** A visao dos tokens dos jogadores revela a neblina do mestre sozinha (e fica revelado). */
    private boolean fogByVision;

    /** Luzes fixas no mapa (tocha na parede, fogueira...). */
    private List<MapLight> lights = new ArrayList<>();
    public static final int MAX_LIGHTS = 300;

    public List<MapLight> getLights() {
        if (lights == null) lights = new ArrayList<>();
        return lights;
    }

    public void setLights(List<MapLight> list) {
        List<MapLight> out = new ArrayList<>();
        if (list != null) {
            for (MapLight l : list) {
                if (l == null || out.size() >= MAX_LIGHTS) continue;
                l.sanitize();
                out.add(l);
            }
        }
        lights = out;
    }

    public java.util.Optional<MapLight> findLight(String id) {
        return getLights().stream().filter(l -> l.getId().equals(id)).findFirst();
    }

    /** Sons presos no mapa (fogueira, cachoeira...): cada pessoa ouve conforme a distancia do token. */
    private List<MapSound> sounds = new ArrayList<>();
    public static final int MAX_SOUNDS = 40;

    public List<MapSound> getSounds() {
        if (sounds == null) sounds = new ArrayList<>();
        return sounds;
    }

    public void setSounds(List<MapSound> list) {
        List<MapSound> out = new ArrayList<>();
        if (list != null) {
            for (MapSound x : list) {
                if (x == null || out.size() >= MAX_SOUNDS) continue;
                x.sanitize();
                out.add(x);
            }
        }
        sounds = out;
    }

    public java.util.Optional<MapSound> findSound(String id) {
        return getSounds().stream().filter(x -> x.getId().equals(id)).findFirst();
    }

    public boolean isDim() { return dim && !dark; }
    public void setDim(boolean dim) { this.dim = dim; }
    public boolean isFogByVision() { return fogByVision; }
    public void setFogByVision(boolean fogByVision) { this.fogByVision = fogByVision; }

    /** Desenhos a mao livre e textos no mapa. */
    private List<Drawing> drawings = new ArrayList<>();
    public static final int MAX_DRAWINGS = 2000;

    public List<Drawing> getDrawings() {
        if (drawings == null) drawings = new ArrayList<>();
        return drawings;
    }

    /** Acrescenta (ou troca, mesmo id). false se a cena ja esta cheia de desenhos. */
    public boolean addDrawing(Drawing d) {
        if (d == null || d.getId() == null) return false;
        getDrawings().removeIf(x -> d.getId().equals(x.getId()));
        if (drawings.size() >= MAX_DRAWINGS) return false;
        drawings.add(d);
        return true;
    }

    public boolean removeDrawing(String id) {
        return id != null && getDrawings().removeIf(x -> id.equals(x.getId()));
    }

    /** Apaga os desenhos de {@code ownerId}, ou todos se null. Devolve quantos. */
    public int clearDrawings(String ownerId) {
        int before = getDrawings().size();
        if (ownerId == null) drawings.clear();
        else drawings.removeIf(x -> ownerId.equals(x.getOwnerId()));
        return before - drawings.size();
    }

    public java.util.Optional<Drawing> findDrawing(String id) {
        return getDrawings().stream().filter(x -> x.getId().equals(id)).findFirst();
    }

    public Fog getFog() {
        if (fog == null) fog = new Fog();
        return fog;
    }

    /** Troca a neblina do andar dela. */
    public void setFog(Fog fog) {
        if (fog == null || fog.getFloor() == 0) {
            this.fog = fog == null ? new Fog() : fog;
        } else if (knownFloor(fog.getFloor()) != 0) {
            floorFogs().removeIf(f -> f.getFloor() == fog.getFloor());
            floorFogs().add(fog);
        }
    }

    // ---------------------------------------------------------------- andares

    public static final int MAX_FLOORS = 10;

    /** Um andar: mesmo tamanho e mesma grade, com imagem, paredes, luzes, neblina... so dele. */
    public static class Floor {
        public int id;
        public String name = "";
        /** Imagem de fundo (o andar 0 usa a da cena). */
        public String imageAssetId;
    }

    /** De baixo pra cima; vazia = cena comum, so com a base. */
    private List<Floor> floors;
    /** Neblina dos andares alem da base. */
    private List<Fog> floorFogs;

    private List<Fog> floorFogs() {
        if (floorFogs == null) floorFogs = new ArrayList<>();
        floorFogs.removeIf(java.util.Objects::isNull);
        return floorFogs;
    }

    /** Copia da lista, sempre valida: com a base e sem repetidos (ou vazia). */
    public List<Floor> getFloors() {
        if (floors == null || floors.isEmpty()) return new ArrayList<>();
        List<Floor> out = new ArrayList<>();
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        boolean base = false;
        for (Floor f : floors) {
            if (f == null || f.id < 0 || !seen.add(f.id) || f.id != 0 && out.size() - (base ? 1 : 0) >= MAX_FLOORS - 1) continue;
            if (f.name == null) f.name = "";
            if (f.name.length() > 60) f.name = f.name.substring(0, 60);
            base |= f.id == 0;
            out.add(f);
        }
        return base && out.size() > 1 ? out : new ArrayList<>();
    }

    public boolean hasFloors() {
        return floors != null && floors.size() > 1 && !getFloors().isEmpty();
    }

    public java.util.Optional<Floor> findFloor(int id) {
        return getFloors().stream().filter(f -> f.id == id).findFirst();
    }

    /** O proprio andar, ou a base se ele nao existe (mais). */
    public int knownFloor(int id) {
        return id != 0 && findFloor(id).isPresent() ? id : 0;
    }

    public int floorOf(OnFloor x) {
        return x.getFloor() == 0 ? 0 : knownFloor(x.getFloor());
    }

    /** So os deste andar (a propria lista, se a cena nao tem andares). */
    public <T extends OnFloor> List<T> onFloor(List<T> list, int floor) {
        if (!hasFloors()) return list;
        java.util.Set<Integer> known = new java.util.HashSet<>();
        for (Floor f : getFloors()) known.add(f.id);
        List<T> out = new ArrayList<>();
        for (T x : list) if ((known.contains(x.getFloor()) ? x.getFloor() : 0) == floor) out.add(x);
        return out;
    }

    /** Andar novo em cima de todos (ou embaixo). @return null se ja tem o maximo */
    public Floor addFloor(String name, boolean top) {
        List<Floor> list = getFloors();
        if (list.size() >= MAX_FLOORS) return null;
        if (list.isEmpty()) {
            Floor base = new Floor();
            base.name = "Térreo";
            list.add(base);
            floorFogs().clear();
            adoptLostFloors(java.util.Set.of(0)); // sobra de um andar antigo nao pode cair num novo
        }
        Floor f = new Floor();
        f.id = list.stream().mapToInt(x -> x.id).max().orElse(0) + 1;
        f.name = name == null ? "" : name;
        list.add(top ? list.size() : 0, f);
        floors = list;
        Fog fresh = new Fog();
        fresh.setFloor(f.id);
        fresh.setEnabled(getFog().isEnabled()); // se a cena usa neblina, o andar novo comeca coberto
        setFog(fresh);
        return f;
    }

    /** Sobe (ou desce) o andar na lista. */
    public boolean moveFloor(int id, boolean up) {
        List<Floor> list = getFloors();
        for (int i = 0; i < list.size(); i++) {
            int to = up ? i + 1 : i - 1;
            if (list.get(i).id != id || to < 0 || to >= list.size()) continue;
            java.util.Collections.swap(list, i, to);
            floors = list;
            return true;
        }
        return false;
    }

    /** Apaga o andar com tudo que tem nele, menos os tokens, que vao pra base (e ela nao da pra apagar). */
    public boolean removeFloor(int id) {
        if (id == 0 || knownFloor(id) == 0) return false;
        List<Floor> list = getFloors();
        list.removeIf(f -> f.id == id);
        java.util.function.Predicate<OnFloor> here = x -> x.getFloor() == id;
        getWalls().removeIf(here);
        getLights().removeIf(here);
        getSounds().removeIf(here);
        getObjects().removeIf(here);
        getPins().removeIf(here);
        getZones().removeIf(here);
        getDrawings().removeIf(here);
        for (MapZone z : getZones()) if (Integer.valueOf(id).equals(z.getTargetFloor())) z.setTargetFloor(null);
        floorFogs().removeIf(f -> f.getFloor() == id);
        floors = list.size() > 1 ? list : null;
        java.util.Set<Integer> left = new java.util.HashSet<>();
        left.add(0);
        for (Floor f : list) left.add(f.id);
        adoptLostFloors(left);
        return true;
    }

    /** O que sobrou apontando pra um andar que nao existe fica na base. */
    private void adoptLostFloors(java.util.Set<Integer> known) {
        for (List<? extends OnFloor> list : List.of(tokens, getWalls(), getLights(), getSounds(), getObjects(), getPins(), getZones(), getDrawings())) {
            for (OnFloor x : list) if (!known.contains(x.getFloor())) x.setFloor(0);
        }
    }

    /** A neblina deste andar (nunca null). */
    public Fog fogAt(int floor) {
        int f = knownFloor(floor);
        if (f == 0) return getFog();
        for (Fog x : floorFogs()) if (x.getFloor() == f) return x;
        Fog fresh = new Fog();
        fresh.setFloor(f);
        floorFogs().add(fresh);
        return fresh;
    }

    public void setEncounter(Encounter encounter) { this.encounter = encounter == null ? new Encounter() : encounter; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getBackgroundImagePath() { return backgroundImagePath; }
    public void setBackgroundImagePath(String backgroundImagePath) { this.backgroundImagePath = backgroundImagePath; }

    public String getBackgroundImageData() { return backgroundImageData; }
    public void setBackgroundImageData(String backgroundImageData) { this.backgroundImageData = backgroundImageData; }

    public String getBackgroundImageAssetId() { return backgroundImageAssetId; }
    public void setBackgroundImageAssetId(String backgroundImageAssetId) { this.backgroundImageAssetId = backgroundImageAssetId; }

    public GridSettings getGrid() { return grid; }

    public List<TokenModel> getTokens() { return tokens; }

    /** Um token com o mesmo id ja presente e substituido (nunca duplica --
     * a mesma mensagem add_token pode chegar duas vezes numa reconexao). */
    public void addToken(TokenModel token) {
        if (token == null) return;
        for (int i = 0; i < tokens.size(); i++) {
            if (tokens.get(i).getId().equals(token.getId())) {
                tokens.set(i, token);
                return;
            }
        }
        tokens.add(token);
    }

    public java.util.Optional<TokenModel> findToken(String id) {
        if (id == null) return java.util.Optional.empty();
        return tokens.stream().filter(t -> id.equals(t.getId())).findFirst();
    }

    public void removeToken(TokenModel token) { tokens.remove(token); }
}
