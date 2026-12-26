package com.vttcaseiro.net;

import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.mob.MobSheet;
import com.vttcaseiro.model.SceneModel;
import com.vttcaseiro.model.TokenModel;
import com.vttcaseiro.party.Party;

/**
 * Uma mensagem do protocolo. E um "envelope" simples -- todos os campos
 * existem na mesma classe e cada tipo de mensagem so usa os que precisa
 * (os outros ficam null). Mais simples de serializar com o Gson (nao
 * precisa de adapter nenhum, um {@code gson.toJson(msg)} direto ja
 * funciona) e mais facil de estender depois.
 * <p>
 * Se um dia isso crescer muito (muitos tipos, muitos campos so usados por
 * um tipo cada), vale trocar por uma classe por tipo de mensagem com um
 * adapter de tipo polimorfico do Gson -- mas pro tamanho desse projeto,
 * essa simplicidade vale mais que a pureza.
 */
public class NetMessage {
    /** Versao do protocolo. Sobe quando um campo muda de significado (nao
     * so quando um campo novo e ADICIONADO, isso e sempre seguro). Um
     * cliente/servidor de versao diferente ainda consegue ler o que
     * entende e ignorar o resto -- o Gson simplesmente deixa campos
     * desconhecidos de lado -- mas pelo menos da pra registrar/alertar a
     * diferenca em vez de falhar calado. */
    /** 2 = update_token, rolagem com rotulo, sussurro/escondida, dono de
     * ficha/token, encounter_sync. O servidor recusa versao menor que
     * {@link #MIN_PROTOCOL_VERSION} com uma mensagem clara (antes aceitava
     * qualquer coisa e o cliente antigo so "nao via" metade da mesa). */
    public static final int PROTOCOL_VERSION = 3;
    public static final int MIN_PROTOCOL_VERSION = 3;

    public String type;

    // hello / chat / roll / roll_result
    public String player;
    public String text;

    // so hello
    public String playerId;
    public Boolean isGm;
    /** Hello: entrar so pra assistir (ve o que os jogadores veem, conversa, nao mexe em nada). */
    public Boolean spectator;
    /** scene_sync: e a mesma cena (so mudou a grade ou o tamanho); ninguem perde o zoom nem a posicao. */
    public Boolean keepView;
    /** status_icons: nome do icone de condicao -> id da imagem. */
    public java.util.Map<String, String> statusIcons;
    public Integer protocolVersion;
    /** Senha da mesa (pra entrar) -- null/vazio e tratado como "mesa sem
     * senha" (ver GameServer.passwordMatches), nao como senha errada. */
    public String password;
    /** So preenchido quando isGm=true -- senha SEPARADA da de entrar na
     * mesa, pra confirmar quem pode controlar como mestre (CA/mapas
     * globais, mover token de qualquer um). Sem ela correta, o servidor
     * aceita a conexao normalmente mas rebaixa pra jogador comum -- ver
     * GameServer, caso "hello". */
    public String masterPassword;

    // challenge (servidor -> cliente, primeira mensagem) / hello (resposta):
    // a senha nunca viaja, so a prova HMAC dela sobre o desafio (PasswordProof).
    public String challenge;
    public String passwordProof;
    public String masterProof;
    /** Hello: chave secreta da instalacao (o servidor guarda so a impressao dela; ver PlayerKeys). */
    public String playerSecret;

    // move_token / remove_token
    public String tokenId;
    public Double x;
    /** "gm_request": pedido de um jogador pro mestre (dano/cura/salvaguarda num token alheio). */
    public com.vttcaseiro.model.GmRequest gmRequest;
    /** "objects_sync": objetos soltos da cena (sem os ocultos pra quem nao e mestre). */
    public java.util.List<com.vttcaseiro.model.MapObject> objects;

    /** "pins_sync": pins da cena (o servidor tira os ocultos pra quem nao e mestre). */
    public java.util.List<com.vttcaseiro.model.MapPin> pins;

    /**
     * Grupo dividido. "scene_sync": nome (arquivo) da cena e se e uma cena separada do grupo (so pro mestre).
     * "split_scene": o mestre leva o jogador {@link #playerId} pra cena {@code sceneKey} (null = volta pro grupo).
     * "gm_view": o mestre olha uma cena separada (null = a do grupo). "side_scene_closed": cena separada que ficou
     * vazia (vai com a cena, pro mestre gravar).
     */
    public String sceneKey;
    public Boolean sideView;

    /**
     * "map_ping" com {@code pull}: o mestre puxa a tela de todos pra aquele ponto. "camera_lock": so
     * existe pra soltar a tela de quem ainda usa uma versao que deixava o mestre travar a camera dos outros.
     */
    public Boolean pull;
    public Boolean locked;
    public Double zoom;

    /** "chat" falado num idioma do jogo: quem nao conhece (pela ficha) recebe o texto embaralhado. */
    public String language;

    /** "poll" (text = id, label = pergunta, player = quem criou) e "poll_vote" (text = id, pollVote = opcao). */
    public java.util.List<String> pollOptions;
    public java.util.List<Integer> pollCounts;
    public Integer pollVote;

    /** "shops_sync": lojas abertas. "shop_request": jogador quer comprar/vender (o mestre aplica). */
    public java.util.List<com.vttcaseiro.model.Shop> shops;
    public ShopRequest shopRequest;

    /** Pedido de compra/venda numa loja. */
    public static class ShopRequest {
        public String shopId;
        public String item;
        public int quantity = 1;
        public String sheetId;
        public boolean sell;
        /** Preenchido pelo servidor: quem pediu. */
        public String player;
    }

    /** "story": a cena de historia que esta na tela de todos (null = nenhuma). */
    public com.vttcaseiro.model.StoryScene story;

    /** "limit": limite anonimo da mesa. O servidor repassa so isto, nunca quem mandou. */
    public LimitRequest limit;

    public static class LimitRequest {
        public boolean remove;
        /** LINE ou VEIL. */
        public String kind;
        public String text;
        /** Chave de quem escreveu (pra tirar depois); so o mestre recebe e guarda so o hash. */
        public String key;
    }

    /** "session_answer": o jogador diz se pode numa data da proxima sessao (quem grava e o mestre que hospeda). */
    public SessionAnswer sessionAnswer;

    public static class SessionAnswer {
        public String planId;
        public String optionId;
        /** YES, MAYBE, NO ou null (tirar). */
        public String answer;
        /** Preenchidos pelo servidor: quem respondeu. */
        public String playerId;
        public String player;
    }

    /** "zones_sync": zonas da cena (o servidor tira as escondidas pra quem nao e mestre). */
    public java.util.List<com.vttcaseiro.model.MapZone> zones;

    /** "walls_sync": paredes + visao da cena. */
    public java.util.List<com.vttcaseiro.model.Wall> walls;
    public Boolean visionOn;
    public Boolean sceneDark;
    /** Cena em penumbra e neblina revelada pela visao (vao junto com as paredes). */
    public Boolean sceneDim;
    public Boolean fogByVision;
    /** Luzes fixas do mapa (vao junto com as paredes). */
    public java.util.List<com.vttcaseiro.model.MapLight> lights;
    /** Sons presos no mapa (vao junto com as paredes). */
    public java.util.List<com.vttcaseiro.model.MapSound> sounds;
    /** "audio": musica/ambiente/efeito do mestre. */
    public com.vttcaseiro.model.AudioCommand audio;
    /** "drawing_add". */
    public com.vttcaseiro.model.Drawing drawing;
    /** "handout_sync" (entrada do diario revelada). */
    public com.vttcaseiro.model.Handout handout;
    /** "board_state": o quadro de investigacao inteiro; "board_op": uma mudanca nele. */
    public com.vttcaseiro.model.InvestigationBoard board;
    public com.vttcaseiro.model.InvestigationBoard.Op boardOp;
    public Double y;

    // add_token
    public TokenModel token;

    // scene_sync
    public SceneModel scene;

    // roll
    public String expression;
    /** null = rolagem normal (usa "expression"); "advantage"/"disadvantage"
     * ignora "expression" e usa "modifier" com DiceRoller.rollWithAdvantage/
     * Disadvantage no servidor. */
    public String rollMode;
    public Integer modifier;

    // roll_result
    public String detail;
    public Integer total;

    // roll / roll_result: rotulo da rolagem ("Elora - Furtividade") e o d20
    // natural (pra marcar critico/falha critica no chat). Campos opcionais:
    // um cliente antigo que nao manda/le eles continua funcionando.
    public String label;
    public Integer naturalD20;

    // chat / roll / roll_result privados (todos opcionais):
    //  whisperTo = nome do destinatario de um sussurro ("mestre" = todos os
    //              mestres); o servidor so entrega pra quem mandou + ele.
    //  hidden    = rolagem escondida: so quem rolou e os mestres veem.
    public String whisperTo;
    public Boolean hidden;
    /** Chat "falando como" (personagem do jogador, ou qualquer PdM pro mestre). O servidor confere. */
    public String speakAs;
    /** Rolagem as cegas: o resultado vai so pros mestres (quem rolou recebe so o aviso). */
    public Boolean blind;

    // encounter_sync -- rodada/turno/efeitos com duracao (so o mestre manda).
    public com.vttcaseiro.model.Encounter encounter;

    // fog_sync -- neblina de guerra (so o mestre manda).
    public com.vttcaseiro.model.Fog fog;

    // presence -- alem dos nomes, id e papel de cada um (o mestre precisa do
    // id pra "Dar controle a..." um token/ficha).
    public java.util.List<PlayerInfo> players;

    public static class PlayerInfo {
        public String playerId;
        public String name;
        public boolean gm;

        public PlayerInfo() {
        }

        /** So pro mestre: em que cena separada o jogador esta (null = com o grupo). */
        public String sceneKey;

        public PlayerInfo(String playerId, String name, boolean gm) {
            this.playerId = playerId;
            this.name = name;
            this.gm = gm;
        }

        /** Esta so assistindo. */
        public boolean spectator;

        /** Mestre que o mestre nomeou (entrou sem a senha de mestre). */
        public boolean coGm;

        /** Saiu um pouco (/ausente), com o recado dele (pode ser vazio). */
        public boolean away;
        public String awayNote;
        /** Cor do nome no chat que o jogador escolheu ("#RRGGBB"; null = a padrao). */
        public String nameColor;

        static PlayerInfo of(PlayerSession s) {
            PlayerInfo p = new PlayerInfo(s.playerId(), s.playerName(), s.gm());
            p.spectator = s.spectator();
            return p;
        }
    }

    // presence
    public java.util.List<String> onlinePlayers;

    // character_sync -- ficha de personagem inteira (inclui o inventario
    // individual dela, ver CharacterSheet.getInventory()). O id da ficha
    // (CharacterSheet.getId()) e quem decide se isso e uma ficha nova ou
    // a atualizacao de uma ja conhecida -- ver GameServer.sharedCharacters.
    public CharacterSheet character;

    // mob_sync -- ficha de monstro inteira (inclui o loot dela).
    public MobSheet mob;
    /** Gerenciador de campanha (campaign_sync): o servidor manda pro jogador so a parte publica. */
    public com.vttcaseiro.model.Campaign campaign;

    // party_sync -- a Party da mesa (inclui o inventario COMPARTILHADO do
    // grupo, ver Party.getSharedInventory()). So existe uma Party por
    // mesa, entao nao precisa de id pra saber qual e qual.
    public Party party;
    // party_sync de quem mexeu: o bau como estava antes da mudanca (o ultimo que chegou do servidor). Com ele, o
    // servidor aplica so a diferenca em cima do bau de agora (dois mexendo juntos nao perdem nada). Ver PartyChestMerge.
    public com.vttcaseiro.inventory.Inventory partyBase;

    // image_data / image_request -- ver com.vttcaseiro.library.ImageAssetStore.
    // assetId e o hash+extensao (ex.: "ab12...ef.png"); assetBase64 so
    // existe em image_data (image_request so pede, nao manda nada).
    public String assetId;
    public String assetBase64;

    public NetMessage() {
    }

    public static NetMessage hello(String player, String playerId, boolean isGm) {
        return hello(player, playerId, isGm, null, null);
    }

    public static NetMessage hello(String player, String playerId, boolean isGm, String password, String masterPassword) {
        NetMessage m = new NetMessage();
        m.type = "hello";
        m.player = player;
        m.playerId = playerId;
        m.isGm = isGm;
        // Compatibilidade de assinatura: a senha em texto NAO vai mais na
        // mensagem -- quem chama passa a prova pelo hello(..., challenge).
        m.protocolVersion = PROTOCOL_VERSION;
        return m;
    }

    /** Hello com as provas das senhas sobre o desafio recebido. */
    public static NetMessage hello(String player, String playerId, boolean isGm, String password,
                                   String masterPassword, String challenge) {
        NetMessage m = hello(player, playerId, isGm);
        m.passwordProof = PasswordProof.prove(password, challenge);
        m.masterProof = PasswordProof.prove(masterPassword, challenge);
        return m;
    }

    public static NetMessage challenge(String challenge) {
        NetMessage m = new NetMessage();
        m.type = "challenge";
        m.challenge = challenge;
        m.protocolVersion = PROTOCOL_VERSION;
        return m;
    }

    /** Entrou: o id e o papel que o servidor deu (podem ser diferentes do que foi pedido). */
    public static NetMessage welcome(PlayerSession s) {
        NetMessage m = new NetMessage();
        m.type = "welcome";
        m.player = s.playerName(); // pode ter mudado ("Ana (2)")
        m.playerId = s.playerId();
        m.isGm = s.gm();
        m.spectator = s.spectator();
        return m;
    }

    /** Mestre tira um jogador da mesa. */
    public static NetMessage kick(String playerId) {
        NetMessage m = new NetMessage();
        m.type = "kick";
        m.playerId = playerId;
        return m;
    }

    /** Mestre muda o papel de quem esta na mesa: "mestre" (co-mestre), "jogador" ou "espectador". */
    public static NetMessage setRole(String playerId, String role) {
        NetMessage m = new NetMessage();
        m.type = "set_role";
        m.playerId = playerId;
        m.text = role;
        return m;
    }

    /** Pra quem foi tirado: o programa dele nao tenta voltar sozinho. */
    public static NetMessage kicked(String reason) {
        NetMessage m = new NetMessage();
        m.type = "kicked";
        m.text = reason;
        return m;
    }

    /** "away": {@code away} true = saiu um pouco (texto = recado, opcional); false = voltou. */
    public Boolean away;

    /** "typing": true = esta escrevendo no chat; false = parou (mandou ou apagou). */
    public Boolean typing;

    /** "map_measure": a regua de alguem (x1,y1,x2,y2,... no mapa; o texto da distancia vai em text). */
    public java.util.List<Double> path;
    /** "map_measure": soltou o mouse (a regua fica um pouco e some). */
    public Boolean done;

    /** Mais pontos que isso numa regua e descartado (ninguem mede com 60 dobras). */
    public static final int MEASURE_MAX_POINTS = 120;

    public static NetMessage mapMeasure(java.util.List<Double> path, String text, boolean done) {
        NetMessage m = new NetMessage();
        m.type = "map_measure";
        m.path = path;
        m.text = text;
        m.done = done;
        return m;
    }

    public static NetMessage typing(boolean on) {
        NetMessage m = new NetMessage();
        m.type = "typing";
        m.typing = on;
        return m;
    }

    public static NetMessage away(boolean on, String note) {
        NetMessage m = new NetMessage();
        m.type = "away";
        m.away = on;
        m.text = on && note != null && !note.isBlank() ? note.strip() : null;
        return m;
    }

    public static NetMessage presence(java.util.List<String> onlinePlayers) {
        NetMessage m = new NetMessage();
        m.type = "presence";
        m.onlinePlayers = onlinePlayers;
        return m;
    }

    public static NetMessage ping() {
        NetMessage m = new NetMessage();
        m.type = "ping";
        return m;
    }

    public static NetMessage pong() {
        NetMessage m = new NetMessage();
        m.type = "pong";
        return m;
    }

    public static NetMessage sceneSync(SceneModel scene) {
        NetMessage m = new NetMessage();
        m.type = "scene_sync";
        m.scene = scene;
        return m;
    }

    public static NetMessage moveToken(String tokenId, double x, double y) {
        NetMessage m = new NetMessage();
        m.type = "move_token";
        m.tokenId = tokenId;
        m.x = x;
        m.y = y;
        return m;
    }

    public static NetMessage addToken(TokenModel token) {
        NetMessage m = new NetMessage();
        m.type = "add_token";
        m.token = token;
        return m;
    }

    /** Estado do token (PV, condicoes, efeitos, iniciativa...) sem posicao. */
    public static NetMessage updateToken(TokenModel token) {
        NetMessage m = new NetMessage();
        m.type = "update_token";
        m.token = token;
        return m;
    }

    public static NetMessage encounterSync(com.vttcaseiro.model.Encounter encounter) {
        NetMessage m = new NetMessage();
        m.type = "encounter_sync";
        m.encounter = encounter;
        return m;
    }

    public static NetMessage objectsSync(java.util.List<com.vttcaseiro.model.MapObject> objects) {
        NetMessage m = new NetMessage();
        m.type = "objects_sync";
        m.objects = new java.util.ArrayList<>(objects);
        return m;
    }

    public static NetMessage pinsSync(java.util.List<com.vttcaseiro.model.MapPin> pins) {
        NetMessage m = new NetMessage();
        m.type = "pins_sync";
        m.pins = new java.util.ArrayList<>(pins);
        return m;
    }

    public static NetMessage wallsSync(SceneModel s) {
        NetMessage m = new NetMessage();
        m.type = "walls_sync";
        m.walls = new java.util.ArrayList<>(s.getWalls());
        m.visionOn = s.isVisionEnabled();
        m.sceneDark = s.isDark();
        m.sceneDim = s.isDim();
        m.fogByVision = s.isFogByVision();
        m.lights = new java.util.ArrayList<>(s.getLights());
        m.sounds = new java.util.ArrayList<>(s.getSounds());
        return m;
    }

    /** "map_cursor": onde esta o mouse de alguem no mapa (x/y null = saiu do mapa). O servidor poe o nome. */
    public static NetMessage mapCursor(Double x, Double y) {
        NetMessage m = new NetMessage();
        m.type = "map_cursor";
        m.x = x;
        m.y = y;
        return m;
    }

    public static NetMessage doorToggle(String wallId) {
        NetMessage m = new NetMessage();
        m.type = "door_toggle";
        m.text = wallId;
        return m;
    }

    public static NetMessage audio(com.vttcaseiro.model.AudioCommand c) {
        NetMessage m = new NetMessage();
        m.type = "audio";
        m.audio = c;
        return m;
    }

    public static NetMessage drawingAdd(com.vttcaseiro.model.Drawing d) {
        NetMessage m = new NetMessage();
        m.type = "drawing_add";
        m.drawing = d;
        return m;
    }

    public static NetMessage drawingRemove(String id) {
        NetMessage m = new NetMessage();
        m.type = "drawing_remove";
        m.text = id;
        return m;
    }

    /** ownerId null = apagar todos. */
    public static NetMessage drawingClear(String ownerId) {
        NetMessage m = new NetMessage();
        m.type = "drawing_clear";
        m.text = ownerId;
        return m;
    }

    public static NetMessage handoutSync(com.vttcaseiro.model.Handout h) {
        NetMessage m = new NetMessage();
        m.type = "handout_sync";
        m.handout = h;
        return m;
    }

    /** "group_note": anotacao de jogador compartilhada com o grupo (no Diario de todos). */
    public static NetMessage groupNote(com.vttcaseiro.model.Handout h) {
        NetMessage m = new NetMessage();
        m.type = "group_note";
        m.handout = h;
        return m;
    }

    public static NetMessage boardState(com.vttcaseiro.model.InvestigationBoard b) {
        NetMessage m = new NetMessage();
        m.type = "board_state";
        m.board = b;
        return m;
    }

    public static NetMessage boardOp(com.vttcaseiro.model.InvestigationBoard.Op op) {
        NetMessage m = new NetMessage();
        m.type = "board_op";
        m.boardOp = op;
        return m;
    }

    public static NetMessage groupNoteRemove(String id) {
        NetMessage m = new NetMessage();
        m.type = "group_note_remove";
        m.text = id;
        return m;
    }

    /** Anotacao que ja abre na tela de quem recebe ("olhem isto"). */
    public static NetMessage handoutShow(com.vttcaseiro.model.Handout h) {
        NetMessage m = handoutSync(h);
        m.pull = true;
        return m;
    }

    public static NetMessage handoutRemove(String id) {
        NetMessage m = new NetMessage();
        m.type = "handout_remove";
        m.text = id;
        return m;
    }

    public static NetMessage gmRequest(com.vttcaseiro.model.GmRequest request) {
        NetMessage m = new NetMessage();
        m.type = "gm_request";
        m.gmRequest = request;
        return m;
    }

    /** "Olha aqui!" no mapa: um circulo pulsante que todo mundo ve. */
    /** "map_fx": efeito visual de magia (so enfeite). */
    public com.vttcaseiro.model.MapEffect effect;

    public static NetMessage mapEffect(com.vttcaseiro.model.MapEffect e) {
        NetMessage m = new NetMessage();
        m.type = "map_fx";
        m.effect = e;
        return m;
    }

    public static NetMessage mapPing(double x, double y) {
        NetMessage m = new NetMessage();
        m.type = "map_ping";
        m.x = x;
        m.y = y;
        return m;
    }

    public static NetMessage fogSync(com.vttcaseiro.model.Fog fog) {
        NetMessage m = new NetMessage();
        m.type = "fog_sync";
        m.fog = fog;
        return m;
    }

    public static NetMessage removeToken(String tokenId) {
        NetMessage m = new NetMessage();
        m.type = "remove_token";
        m.tokenId = tokenId;
        return m;
    }

    public static NetMessage roll(String player, String expression) {
        NetMessage m = new NetMessage();
        m.type = "roll";
        m.player = player;
        m.expression = expression;
        return m;
    }

    public static NetMessage rollAdvantage(String player, int modifier) {
        NetMessage m = new NetMessage();
        m.type = "roll";
        m.player = player;
        m.rollMode = "advantage";
        m.modifier = modifier;
        return m;
    }

    public static NetMessage rollDisadvantage(String player, int modifier) {
        NetMessage m = new NetMessage();
        m.type = "roll";
        m.player = player;
        m.rollMode = "disadvantage";
        m.modifier = modifier;
        return m;
    }

    public static NetMessage rollResult(String player, String detail, int total) {
        NetMessage m = new NetMessage();
        m.type = "roll_result";
        m.player = player;
        m.detail = detail;
        m.total = total;
        return m;
    }

    public static NetMessage chat(String player, String text) {
        NetMessage m = new NetMessage();
        m.type = "chat";
        m.player = player;
        m.text = text;
        return m;
    }

    /** Id que o servidor da a cada mensagem do chat (pras reacoes). */
    public String chatId;
    /** Imagem do chat e figurinha (aparece solta, maior, sem legenda). */
    public Boolean sticker;

    /** Reacoes que o chat aceita (uma de cada por pessoa; mandar de novo tira). */
    public static final java.util.List<String> REACTIONS = java.util.List.of("👍", "❤️", "😂", "😮", "😢", "🔥");

    /** Reagir (ou tirar a reacao) numa mensagem do chat. */
    /** Resposta: id da mensagem respondida; o servidor preenche quem escreveu e um pedaco do texto. */
    public String replyId;
    public String replyAuthor;
    public String replyText;
    /** So na copia de quem mandou: "esta mensagem e sua" (pra editar/apagar). */
    public Boolean own;
    /** Mensagens fixadas no topo do chat (chat_pins). */
    public java.util.List<ChatPin> chatPins;

    /** Uma mensagem fixada: id, quem escreveu e o texto. */
    public record ChatPin(String chatId, String author, String text) {
    }

    /** Muda o texto de uma mensagem minha (o servidor confere se e minha). */
    public static NetMessage chatEdit(String chatId, String text) {
        NetMessage m = new NetMessage();
        m.type = "chat_edit";
        m.chatId = chatId;
        m.text = text;
        return m;
    }

    /** Apaga uma mensagem (minha; o mestre apaga qualquer uma). */
    public static NetMessage chatDelete(String chatId) {
        NetMessage m = new NetMessage();
        m.type = "chat_delete";
        m.chatId = chatId;
        return m;
    }

    /** Fixa (pin = true) ou tira do topo. So o mestre. */
    public static NetMessage chatPin(String chatId, boolean pin) {
        NetMessage m = new NetMessage();
        m.type = "chat_pin";
        m.chatId = chatId;
        m.locked = pin; // reaproveita o campo: true = fixar
        return m;
    }

    /** A lista inteira de fixadas (o servidor manda pra todos). */
    public static NetMessage chatPins(java.util.List<ChatPin> pins) {
        NetMessage m = new NetMessage();
        m.type = "chat_pins";
        m.chatPins = new java.util.ArrayList<>(pins);
        return m;
    }

    public static NetMessage chatReact(String chatId, String emoji) {
        NetMessage m = new NetMessage();
        m.type = "chat_react";
        m.chatId = chatId;
        m.text = emoji;
        return m;
    }

    /** Figurinha no chat (a imagem vai antes por image_data, igual a imagem). */
    public static NetMessage chatSticker(String player, String assetId, String whisperTo) {
        NetMessage m = chatImage(player, "", assetId, whisperTo);
        m.sticker = true;
        return m;
    }

    /** Imagem no chat: os bytes vao antes por image_data; aqui so o id e a legenda. */
    public static NetMessage chatImage(String player, String caption, String assetId, String whisperTo) {
        NetMessage m = chat(player, caption == null ? "" : caption);
        m.assetId = assetId;
        m.whisperTo = whisperTo;
        return m;
    }

    public static NetMessage characterSync(CharacterSheet character) {
        NetMessage m = new NetMessage();
        m.type = "character_sync";
        m.character = character;
        return m;
    }

    public static NetMessage campaignSync(com.vttcaseiro.model.Campaign c) {
        NetMessage m = new NetMessage();
        m.type = "campaign_sync";
        m.campaign = c;
        return m;
    }

    /** A ficha (text = id) saiu da vista deste jogador: ele apaga a copia que tinha recebido. */
    public static NetMessage characterRemove(String id) {
        NetMessage m = new NetMessage();
        m.type = "character_remove";
        m.text = id;
        return m;
    }

    /** "character_remove" de verdade: a ficha foi apagada pra todos (sem isto, ela so foi escondida deste jogador). */
    public Boolean sheetDeleted;
    /** "character_sync" de uma ficha recuperada: volta a valer mesmo tendo sido apagada. */
    public Boolean sheetRestored;

    /** A ficha (text = id) foi apagada da mesa por {@code by} (null = ja estava apagada quando este programa entrou). */
    public static NetMessage characterDeleted(String id, String by) {
        NetMessage m = characterRemove(id);
        m.sheetDeleted = true;
        m.player = by;
        return m;
    }

    /** Pede de volta a ficha apagada (text = id) que o servidor ainda guarda. */
    public static NetMessage characterRestore(String id) {
        NetMessage m = new NetMessage();
        m.type = "character_restore";
        m.text = id;
        return m;
    }

    /** O monstro (text = id) saiu da vista deste jogador. */
    public static NetMessage mobRemove(String id) {
        NetMessage m = new NetMessage();
        m.type = "mob_remove";
        m.text = id;
        return m;
    }

    public static NetMessage mobSync(MobSheet mob) {
        NetMessage m = new NetMessage();
        m.type = "mob_sync";
        m.mob = mob;
        return m;
    }

    public static NetMessage partySync(Party party) {
        NetMessage m = new NetMessage();
        m.type = "party_sync";
        m.party = party;
        return m;
    }

    /** Mesmo tipo "scene_sync" usado pra mandar a cena atual pra quem
     * acabou de entrar -- reusado aqui pro MESTRE avisar quem ja esta
     * conectado que a cena/mapa trocou no meio da sessao (ver
     * GameServer.handleIncoming, caso "scene_sync" recebido de um
     * cliente em vez de so mandado pra um). */
    public static NetMessage sceneSwitch(SceneModel scene) {
        return sceneSync(scene);
    }

    public static NetMessage imageData(String assetId, String base64) {
        NetMessage m = new NetMessage();
        m.type = "image_data";
        m.assetId = assetId;
        m.assetBase64 = base64;
        return m;
    }

    public static NetMessage splitScene(String playerId, String sceneKey, SceneModel scene) {
        NetMessage m = new NetMessage();
        m.type = "split_scene";
        m.playerId = playerId;
        m.sceneKey = sceneKey;
        m.scene = scene;
        return m;
    }

    public static NetMessage poll(String id, String author, String question, java.util.List<String> options,
                                  java.util.List<Integer> counts, Integer myVote) {
        NetMessage m = new NetMessage();
        m.type = "poll";
        m.text = id;
        m.player = author;
        m.label = question;
        m.pollOptions = options;
        m.pollCounts = counts;
        m.pollVote = myVote;
        return m;
    }

    public static NetMessage pollVote(String id, int option) {
        NetMessage m = new NetMessage();
        m.type = "poll_vote";
        m.text = id;
        m.pollVote = option;
        return m;
    }

    /** "scene_list": nomes das cenas que os jogadores podem ver na lista (o mestre ja tirou as escondidas). */
    public java.util.List<String> sceneNames;

    public static NetMessage sceneList(java.util.List<String> names) {
        NetMessage m = new NetMessage();
        m.type = "scene_list";
        m.sceneNames = names;
        return m;
    }

    public static NetMessage shopsSync(java.util.List<com.vttcaseiro.model.Shop> shops) {
        NetMessage m = new NetMessage();
        m.type = "shops_sync";
        m.shops = shops;
        return m;
    }

    public static NetMessage story(com.vttcaseiro.model.StoryScene s) {
        NetMessage m = new NetMessage();
        m.type = "story";
        m.story = s;
        return m;
    }

    public static NetMessage limit(LimitRequest r) {
        NetMessage m = new NetMessage();
        m.type = "limit";
        m.limit = r;
        return m;
    }

    /** "name_color": a cor do meu nome no chat ({@code text} = "#RRGGBB" ou null pra tirar). */
    public static NetMessage nameColor(String color) {
        NetMessage m = new NetMessage();
        m.type = "name_color";
        m.text = color;
        return m;
    }

    /** "chat_lock": o mestre silencia ({@code locked} true) ou libera o chat dos jogadores. */
    public static NetMessage chatLock(boolean on) {
        NetMessage m = new NetMessage();
        m.type = "chat_lock";
        m.locked = on;
        return m;
    }

    /** "call_all": o mestre chama todo mundo (som e aviso); {@code player} = quem chamou. */
    public static NetMessage callAll(String who) {
        NetMessage m = new NetMessage();
        m.type = "call_all";
        m.player = who;
        return m;
    }

    /** "rename": o jogador pede outro nome ({@code text}); o servidor responde so pra ele com o nome dado ({@code player}). */
    public static NetMessage rename(String wanted) {
        NetMessage m = new NetMessage();
        m.type = "rename";
        m.text = wanted;
        return m;
    }

    /** "#RRGGBB" ou null. */
    public static String validColor(String c) {
        return c != null && c.matches("#[0-9A-Fa-f]{6}") ? c.toUpperCase(java.util.Locale.ROOT) : null;
    }

    /** Pausa da mesa ({@code locked} = pausada). Nunca leva o nome de quem pediu. */
    public static NetMessage tablePause(boolean on) {
        NetMessage m = new NetMessage();
        m.type = "table_pause";
        m.locked = on;
        return m;
    }

    public static NetMessage sessionAnswer(SessionAnswer a) {
        NetMessage m = new NetMessage();
        m.type = "session_answer";
        m.sessionAnswer = a;
        return m;
    }

    public static NetMessage shopRequest(ShopRequest r) {
        NetMessage m = new NetMessage();
        m.type = "shop_request";
        m.shopRequest = r;
        return m;
    }

    public static NetMessage mapPull(double x, double y) {
        NetMessage m = mapPing(x, y);
        m.pull = true;
        return m;
    }

    /** Solta a camera de quem tem uma versao antiga (nela o mestre podia travar a vista de todos). */
    public static NetMessage cameraUnlock() {
        NetMessage m = new NetMessage();
        m.type = "camera_lock";
        m.locked = false;
        m.x = 0.0;
        m.y = 0.0;
        m.zoom = 1.0;
        return m;
    }

    public static NetMessage zonesSync(java.util.List<com.vttcaseiro.model.MapZone> zones) {
        NetMessage m = new NetMessage();
        m.type = "zones_sync";
        m.zones = zones;
        return m;
    }

    /** Pro mestre: o token {@code tokenId} entrou na zona {@code text} (na cena {@code sceneKey}; null = do grupo). */
    public static NetMessage zoneEvent(com.vttcaseiro.model.MapZone zone, TokenModel token, String sceneKey, String ownerName) {
        NetMessage m = new NetMessage();
        m.type = "zone_event";
        m.zones = java.util.List.of(zone);
        m.token = token;
        m.sceneKey = sceneKey;
        m.player = ownerName;
        return m;
    }

    public static NetMessage gmView(String sceneKey) {
        NetMessage m = new NetMessage();
        m.type = "gm_view";
        m.sceneKey = sceneKey;
        return m;
    }

    public static NetMessage sideSceneClosed(String sceneKey, SceneModel scene) {
        NetMessage m = new NetMessage();
        m.type = "side_scene_closed";
        m.sceneKey = sceneKey;
        m.scene = scene;
        return m;
    }

    /** "image_prefetch": imagens da proxima cena da fila; quem nao tem pede aos poucos (a troca de cena fica instantanea). */
    public java.util.List<String> assetIds;

    public static NetMessage imagePrefetch(java.util.List<String> ids) {
        NetMessage m = new NetMessage();
        m.type = "image_prefetch";
        m.assetIds = ids;
        return m;
    }

    public static NetMessage imageRequest(String assetId) {
        NetMessage m = new NetMessage();
        m.type = "image_request";
        m.assetId = assetId;
        return m;
    }
}
