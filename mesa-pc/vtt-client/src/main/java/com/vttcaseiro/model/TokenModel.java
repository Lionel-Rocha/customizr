package com.vttcaseiro.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Um token no mapa. x/y sao o canto superior esquerdo, em pixels da
 * resolucao nativa do mapa (nao muda com o zoom da tela). widthCells e
 * heightCells definem o tamanho em celulas de grade (1 para a maioria das
 * criaturas, 2+ para criaturas grandes).
 * <p>
 * ownerId segue o mesmo modelo que vimos no Firecast: um dono por vez
 * (string vazia ou null = sem dono especifico / so o mestre controla).
 * Fica pronto pra quando a Fase 2 (rede) decidir quem pode mover o que.
 */
public class TokenModel implements OnFloor {
    /** Andar da cena (0 = base). */
    private int floor;

    @Override public int getFloor() { return floor; }
    @Override public void setFloor(int floor) { this.floor = Math.max(0, floor); }

    private String id;
    private String name;
    private String imagePath;
    /** Bytes da imagem em Base64 (ver com.vttcaseiro.net.ImageCodec) --
     * isso e o que realmente viaja pela rede, porque imagePath e um
     * caminho local que so existe na maquina de quem criou o token.
     * Null quando o token foi criado offline e ninguem codificou nada
     * ainda (nesse caso o jogo local continua usando imagePath direto). */
    private String imageData;
    /** Id do asset de imagem guardado pelo ImageAssetStore da mesa (hash
     * SHA-256 dos bytes + extensao). Quando este campo esta preenchido,
     * a tela resolve a imagem pelo ImageAssetStore (que guarda os bytes
     * UMA VEZ por conteudo na pasta "assets/images" da mesa) em vez de
     * usar imageData -- evita que 10 tokens com o mesmo retrato gravem 10
     * copias identicas dos mesmos bytes dentro de 10 arquivos .json de
     * token diferentes. imageData continua existindo pra compatibilidade
     * com saves antigos e pro caso em que o asset ainda nao foi gravado
     * localmente (por exemplo, um token recebido pela rede antes do asset
     * correspondente terminar de chegar). */
    private String imageAssetId;
    private double x;
    private double y;
    private double widthCells = 1;
    private double heightCells = 1;
    private Integer currentHp;
    private Integer maxHp;
    private String ownerId;

    /** Resultado da rolagem de iniciativa (1d20 + modificador) para o
     * rastreador de combate (ver Main.buildInitiativeTab). Null enquanto
     * ninguem rolou ainda para este token -- a lista trata null como "vai
     * pro fim da fila", nao como zero. So existe localmente nesta mesa por
     * enquanto -- nao viaja pela rede (ver HANDOFF.md). */
    private Integer initiative;

    /** Nomes (Condition.name(), ex.: "POISONED") das condicoes marcadas
     * neste token agora -- ver Condition e view.TokenNode (os selinhos
     * coloridos desenhados em cima do token). Igual initiative, so existe
     * localmente por enquanto (nao viaja pela rede -- ver HANDOFF.md).
     * Field initializer garante lista vazia (nunca null) tanto pra token
     * novo quanto pra um save antigo sem esse campo (Gson so chama este
     * construtor quando o campo nao existe no JSON). */
    private List<String> conditions = new ArrayList<>();

    /** Id da CharacterSheet que este token representa (null para tokens
     * sem ficha -- a maioria dos monstros, por exemplo). Quando uma ficha
     * e arrastada pro mapa (ver MapView.acceptCharacterDrop), o token
     * criado recebe o id dela aqui, pra tela poder abrir a ficha completa
     * a partir do token depois. */
    private String characterSheetId;

    /** Construtor sem argumentos para o Gson usar ao carregar um save (ele
     * preenche os campos por fora depois de criar o objeto). Nao use direto
     * no resto do codigo -- use o construtor com nome/imagem abaixo. */
    public TokenModel() {
        this.id = UUID.randomUUID().toString();
    }

    public TokenModel(String name, String imagePath) {
        this.id = UUID.randomUUID().toString();
        this.name = name;
        this.imagePath = imagePath;
    }

    public String getId() { return id; }

    /** Copia colada (Ctrl+V): mesmo token com id novo. */
    public void regenerateId() {
        this.id = UUID.randomUUID().toString();
    }

    /** Ordem de empilhar no mapa: maior fica por cima (empate: a ordem em que entraram na cena). */
    private int layer;

    public int getLayer() { return layer; }
    public void setLayer(int layer) { this.layer = layer; }

    /** Id novo (copia de um token salvo num encontro pronto vira outro token). */
    public void assignNewId() { this.id = java.util.UUID.randomUUID().toString(); }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    /** Nome que os jogadores veem ("Figura encapuzada"); null = o nome de verdade. O servidor troca antes de mandar. */
    private String publicName;

    public String getPublicName() { return publicName; }
    public void setPublicName(String publicName) {
        this.publicName = publicName == null || publicName.isBlank() ? null : publicName.strip();
    }
    public boolean hasPublicName() { return publicName != null && !publicName.isBlank(); }

    /** PdM que anda com o grupo: aparece com a barra de PV na aba Grupo (so o mestre marca). null = nao. */
    private Boolean ally;

    public boolean isAlly() { return Boolean.TRUE.equals(ally); }
    public void setAlly(boolean on) { this.ally = on ? Boolean.TRUE : null; }

    public String getImagePath() { return imagePath; }
    public void setImagePath(String imagePath) { this.imagePath = imagePath; }

    public String getImageData() { return imageData; }
    public void setImageData(String imageData) { this.imageData = imageData; }

    public String getImageAssetId() { return imageAssetId; }
    public void setImageAssetId(String imageAssetId) { this.imageAssetId = imageAssetId; }

    public double getX() { return x; }
    public void setX(double x) { this.x = x; }

    public double getY() { return y; }
    public void setY(double y) { this.y = y; }

    /** Maior token aceito, em casas de lado (Imenso = 4; folga pra criaturas colossais). */
    public static final int MAX_CELLS = 20;

    /** Menor token: meia casa (Miudo / Tiny do 5e, 2,5 pes). */
    public static final double MIN_CELLS = 0.5;

    /** Lado em casas, de meia em meia (0,5 = Miudo; 1 = Pequeno/Medio; ate {@link #MAX_CELLS}). */
    public static double clampCells(double cells) {
        if (!Double.isFinite(cells)) return 1;
        double half = Math.round(cells * 2) / 2.0;
        return Math.max(MIN_CELLS, Math.min(MAX_CELLS, half));
    }

    public double getWidthCells() { return clampCells(widthCells); }
    public void setWidthCells(double widthCells) { this.widthCells = clampCells(widthCells); }

    /** Giro do token em graus (0 = como a imagem veio), multiplos de qualquer angulo. */
    private double rotation;

    public double getRotation() { return rotation; }
    public void setRotation(double degrees) {
        double r = Double.isFinite(degrees) ? degrees % 360 : 0;
        this.rotation = r < 0 ? r + 360 : r;
    }

    public double getHeightCells() { return clampCells(heightCells); }
    public void setHeightCells(double heightCells) { this.heightCells = clampCells(heightCells); }

    public Integer getCurrentHp() { return currentHp; }
    public void setCurrentHp(Integer currentHp) { this.currentHp = currentHp; }

    public Integer getMaxHp() { return maxHp; }
    public void setMaxHp(Integer maxHp) { this.maxHp = maxHp; }

    /** Dono "todos": qualquer jogador move e mexe (carroca, barco, bau). Nao da a visao do token pra ninguem. */
    public static final String EVERYONE = "*";

    public boolean isForEveryone() { return EVERYONE.equals(ownerId); }

    public String getOwnerId() { return ownerId; }
    public void setOwnerId(String ownerId) { this.ownerId = ownerId; }

    public String getCharacterSheetId() { return characterSheetId; }
    public void setCharacterSheetId(String characterSheetId) { this.characterSheetId = characterSheetId; }

    public Integer getInitiative() { return initiative; }
    public void setInitiative(Integer initiative) { this.initiative = initiative; }

    /** Nunca devolve null -- um save antigo sem este campo ainda assim
     * tem a lista vazia do field initializer (ver comentario do campo). */
    /** PV temporario (mostrado como uma faixa azul em cima da barra de vida). */
    private Integer tempHp;

    /** Efeitos livres que nao sao condicoes oficiais: "Abencoado",
     * "Concentrando: Bola de Fogo", "Furia"... */
    private List<String> effects = new ArrayList<>();

    /** Mostrar PV pra todos (true) ou so pro mestre/dono (false, o padrao
     * pra monstro). Hoje e so uma dica visual da propria maquina. */
    private boolean hpVisibleToAll = true;

    /** Bonus somado ao d20 no "Rolar iniciativa pra todos" (mod. de DES
     * do monstro, ou a iniciativa da ficha ligada). */
    private int initiativeBonus;

    /** Ficha de monstro (MobSheet.getId) de onde este token veio -- clique
     * duplo abre ela, com rolagens que usam as condicoes deste token. */
    private String mobSheetId;

    public String getMobSheetId() { return mobSheetId; }
    public void setMobSheetId(String mobSheetId) { this.mobSheetId = mobSheetId; }

    /** Camada do mestre: token escondido dos jogadores. O SERVIDOR nem manda
     * ele pra quem nao e mestre (nao e so visual -- nao da pra "espiar"). */
    private boolean hiddenFromPlayers;

    public boolean isHiddenFromPlayers() { return hiddenFromPlayers; }
    public void setHiddenFromPlayers(boolean hidden) { this.hiddenFromPlayers = hidden; }

    /** Modificador so deste combatente no rastreador (Alerta, item, efeito da cena): soma na rolagem. */
    private int initiativeModifier;

    /** Cor da linha no rastreador: "green", "yellow", "red" ou null (cinza, o padrao). */
    private String trackerColor;

    public static final java.util.List<String> TRACKER_COLORS = java.util.List.of("green", "yellow", "red");

    public int getInitiativeModifier() { return initiativeModifier; }
    public void setInitiativeModifier(int m) { this.initiativeModifier = Math.max(-50, Math.min(50, m)); }

    public String getTrackerColor() { return trackerColor; }
    public void setTrackerColor(String color) {
        this.trackerColor = color != null && TRACKER_COLORS.contains(color) ? color : null;
    }

    public int getInitiativeBonus() { return initiativeBonus; }
    public void setInitiativeBonus(int initiativeBonus) { this.initiativeBonus = initiativeBonus; }

    public Integer getTempHp() { return tempHp; }
    public void setTempHp(Integer tempHp) { this.tempHp = tempHp; }

    public List<String> getEffects() {
        if (effects == null) effects = new ArrayList<>();
        return effects;
    }
    public void setEffects(List<String> effects) { this.effects = effects == null ? new ArrayList<>() : new ArrayList<>(effects); }

    /** Visao no escuro em pes (0 = nenhuma). So importa com visao dinamica em cena escura. */
    private int visionFeet;
    /** Luz que o token carrega, em pes de raio (tocha ~40, lanterna ~60). */
    private int lightFeet;

    public int getVisionFeet() { return visionFeet; }
    public void setVisionFeet(int feet) { this.visionFeet = Math.max(0, Math.min(1000, feet)); }

    public int getLightFeet() { return lightFeet; }
    public void setLightFeet(int feet) { this.lightFeet = Math.max(0, Math.min(1000, feet)); }

    /** A luz que ele carrega tremula (tocha): so o brilho na tela, o alcance nao muda. */
    private boolean lightFlicker;

    public boolean isLightFlicker() { return lightFlicker; }
    public void setLightFlicker(boolean flicker) { this.lightFlicker = flicker; }

    // ---------------- 5.5e: luz plena + penumbra, sentidos, altura e direcao

    /** Penumbra alem da luz plena ({@code lightFeet} = luz plena). Tocha: 20 plena + 20 penumbra. */
    private int dimLightFeet;
    /** Visao as cegas: percebe sem enxergar (escuridao, invisivel), ate o alcance; parede bloqueia. */
    private int blindsightFeet;
    /** Sentido sismico: sente quem esta no chao (altura 0) ate o alcance, atraves de paredes. */
    private int tremorsenseFeet;
    /** Visao verdadeira: enxerga na escuridao normal e magica ate o alcance. */
    private int truesightFeet;
    /** Altura em pes (voando, escalando; negativo = cavando/abaixo). */
    private int elevationFeet;
    /** Para onde o token olha, em graus (0 = direita, 90 = baixo); null = sem direcao marcada. */
    private Double facingDegrees;

    public int getDimLightFeet() { return dimLightFeet; }
    public void setDimLightFeet(int feet) { this.dimLightFeet = Math.max(0, Math.min(1000, feet)); }
    public int getBlindsightFeet() { return blindsightFeet; }
    public void setBlindsightFeet(int feet) { this.blindsightFeet = Math.max(0, Math.min(1000, feet)); }
    public int getTremorsenseFeet() { return tremorsenseFeet; }
    public void setTremorsenseFeet(int feet) { this.tremorsenseFeet = Math.max(0, Math.min(1000, feet)); }
    public int getTruesightFeet() { return truesightFeet; }
    public void setTruesightFeet(int feet) { this.truesightFeet = Math.max(0, Math.min(1000, feet)); }
    public int getElevationFeet() { return elevationFeet; }
    public void setElevationFeet(int feet) { this.elevationFeet = Math.max(-1000, Math.min(10000, feet)); }
    public Double getFacingDegrees() { return facingDegrees; }
    public void setFacingDegrees(Double degrees) {
        if (degrees == null || !Double.isFinite(degrees)) {
            this.facingDegrees = null;
            return;
        }
        double d = degrees % 360;
        this.facingDegrees = d < 0 ? d + 360 : d;
    }

    /**
     * Abertura da visao em graus, centrada na direcao para onde o token olha (360 = ve em volta, o normal). Com menos
     * de 360 e sem direcao marcada, olha pro norte. A visao as cegas e o sentido sismico nao dependem disso.
     */
    private int visionAngle = 360;

    public int getVisionAngle() { return visionAngle <= 0 ? 360 : visionAngle; }
    public void setVisionAngle(int degrees) { this.visionAngle = Math.max(10, Math.min(360, degrees)); }

    /** Ve em cone (abertura menor que 360)? */
    public boolean hasVisionCone() { return getVisionAngle() < 360; }

    /** Direcao do cone em graus (0 = direita, 90 = baixo): a marcada, ou norte. */
    public double coneFacing() { return facingDegrees != null ? facingDegrees : 270; }

    /** Alcance total da luz (plena + penumbra). */
    public int lightReachFeet() { return lightFeet + dimLightFeet; }

    public boolean isHpVisibleToAll() { return hpVisibleToAll; }
    public void setHpVisibleToAll(boolean v) { this.hpVisibleToAll = v; }

    /** Copia o "estado de jogo" de outro token (o mesmo, vindo da rede):
     * tudo menos id, posicao e dono. */
    /** Formatos do token no mapa. */
    public static final String SQUARE = "square";
    public static final String CIRCLE = "circle";
    public static final String HEX = "hex";
    public static final String OCTAGON = "octagon";

    /** Formato do token (a imagem e recortada nele); null = quadrado. */
    private String shape;

    public String getShape() {
        return CIRCLE.equals(shape) || HEX.equals(shape) || OCTAGON.equals(shape) ? shape : SQUARE;
    }

    public void setShape(String shape) {
        this.shape = CIRCLE.equals(shape) || HEX.equals(shape) || OCTAGON.equals(shape) ? shape : null;
    }

    /**
     * Contorno do formato num retangulo w x h, como pares x,y (null = quadrado/redondo, que nao sao poligono).
     * Hexagono com ponta em cima e embaixo; octogono com os cantos cortados.
     */
    public static double[] outline(String shape, double w, double h) {
        if (HEX.equals(shape)) return new double[]{w / 2, 0, w, h / 4, w, h * 3 / 4, w / 2, h, 0, h * 3 / 4, 0, h / 4};
        if (OCTAGON.equals(shape)) {
            double kx = w * 0.2929, ky = h * 0.2929;
            return new double[]{kx, 0, w - kx, 0, w, ky, w, h - ky, w - kx, h, kx, h, 0, h - ky, 0, ky};
        }
        return null;
    }

    /** Forma que o token assumiu (id do monstro); null = a dele mesmo. Como ele era fica so com o mestre. */
    private String formId;
    /** Na forma, INT, SAB e CAR continuam as dele (Wild Shape). */
    private boolean formKeepsMind;
    /** Token que invocou este (null = nao e invocacao). */
    private String summonerId;
    /** A invocacao depende da concentracao de quem invocou. */
    private boolean summonConcentration;

    public String getFormId() { return formId; }
    public boolean isFormKeepsMind() { return formKeepsMind; }

    public void setForm(String mobId, boolean keepsMind) {
        formId = shortId(mobId);
        formKeepsMind = formId != null && keepsMind;
    }

    /** Token que este segue: anda junto quando ele anda (null = ninguem). */
    private String followingId;

    public String getFollowingId() { return followingId; }

    public void setFollowingId(String tokenId) {
        followingId = shortId(tokenId);
        if (followingId != null && followingId.equals(id)) followingId = null;
    }

    public String getSummonerId() { return summonerId; }
    public boolean isSummonConcentration() { return summonConcentration; }

    public void setSummoner(String tokenId, boolean concentration) {
        summonerId = shortId(tokenId);
        summonConcentration = summonerId != null && concentration;
    }

    private static String shortId(String id) {
        return id == null || id.isBlank() || id.length() > 100 ? null : id;
    }

    public void copyStateFrom(TokenModel other) {
        if (other == null) return;
        // a forma acabou e antes dela nao havia imagem: tira a da forma
        if (formId != null && other.formId == null && other.imageAssetId == null) {
            this.imageAssetId = null;
            this.imagePath = other.imagePath;
            this.imageData = other.imageData;
        }
        setFloor(other.floor);
        setForm(other.formId, other.formKeepsMind);
        setSummoner(other.summonerId, other.summonConcentration);
        setFollowingId(other.followingId);
        this.name = other.name;
        setShape(other.shape);
        this.layer = other.layer;
        this.currentHp = other.currentHp;
        this.maxHp = other.maxHp;
        this.tempHp = other.tempHp;
        this.initiative = other.initiative;
        this.initiativeBonus = other.initiativeBonus;
        setInitiativeModifier(other.initiativeModifier);
        setTrackerColor(other.trackerColor);
        this.widthCells = clampCells(other.widthCells);
        this.heightCells = clampCells(other.heightCells);
        this.hpVisibleToAll = other.hpVisibleToAll;
        this.characterSheetId = other.characterSheetId;
        this.mobSheetId = other.mobSheetId;
        this.hiddenFromPlayers = other.hiddenFromPlayers;
        setVisionFeet(other.visionFeet); // (pelos setters: valor da rede fica no limite)
        setLightFeet(other.lightFeet);
        setDimLightFeet(other.dimLightFeet);
        this.lightFlicker = other.lightFlicker;
        setBlindsightFeet(other.blindsightFeet);
        setTremorsenseFeet(other.tremorsenseFeet);
        setTruesightFeet(other.truesightFeet);
        setElevationFeet(other.elevationFeet);
        setFacingDegrees(other.facingDegrees);
        setVisionAngle(other.getVisionAngle());
        setRotation(other.rotation);
        // imagem nova (Trocar imagem / retrato da ficha) tambem viaja; id de asset so no formato seguro
        if (other.imageAssetId != null && other.imageAssetId.matches("[0-9a-f]{64}\\.(png|jpg|jpeg|gif|webp|bmp)")) {
            this.imageAssetId = other.imageAssetId;
        }
        setConditions(other.conditions == null ? null : new ArrayList<>(other.conditions));
        setMarkers(other.markers);
        setEffects(other.effects);
        setAuras(other.auras);
        setBars(other.bars);
    }

    /** Condicao oficial presente? (nomes de {@link Condition}). */
    public boolean hasCondition(Condition condition) {
        return conditions != null && conditions.contains(condition.name());
    }

    /** Barras extras (ki, furia, municao...), ate TokenBar.MAX_PER_TOKEN, abaixo da de PV. */
    private List<TokenBar> bars;

    public List<TokenBar> getBars() {
        if (bars == null) bars = new ArrayList<>();
        bars.removeIf(java.util.Objects::isNull);
        while (bars.size() > TokenBar.MAX_PER_TOKEN) bars.remove(bars.size() - 1);
        return bars;
    }

    public void setBars(List<TokenBar> list) {
        List<TokenBar> copy = new ArrayList<>();
        if (list != null) for (TokenBar b : list) if (b != null && copy.size() < TokenBar.MAX_PER_TOKEN) copy.add(b.copy());
        this.bars = copy;
    }

    /** Auras deste token (efeito que vale pra quem estiver perto, ver AuraService). */
    private List<Aura> auras;

    public List<Aura> getAuras() {
        if (auras == null) auras = new ArrayList<>();
        auras.removeIf(java.util.Objects::isNull);
        while (auras.size() > 10) auras.remove(auras.size() - 1);
        return auras;
    }

    public void setAuras(List<Aura> list) {
        this.auras = list == null ? new ArrayList<>() : new ArrayList<>(list);
    }

    public List<String> getConditions() {
        if (conditions == null) conditions = new ArrayList<>();
        return conditions;
    }
    /** Marcadores so visuais (nome do icone: "Flying", "On-Fire"...); nao mudam nenhuma regra. */
    private List<String> markers;

    public List<String> getMarkers() {
        return markers == null ? new ArrayList<>() : new ArrayList<>(markers);
    }

    public void setMarkers(List<String> names) {
        List<String> out = new ArrayList<>();
        if (names != null) {
            for (String n : names) {
                if (out.size() < 20 && com.vttcaseiro.net.StatusIconSet.validName(n) && !out.contains(n)) out.add(n);
            }
        }
        this.markers = out.isEmpty() ? null : out;
    }

    public void setConditions(List<String> conditions) {
        this.conditions = conditions == null ? new ArrayList<>() : conditions;
    }
}
