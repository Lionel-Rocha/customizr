package com.vttcaseiro.service;

import com.vttcaseiro.app.Log;
import com.vttcaseiro.character.CharacterSheet;
import com.vttcaseiro.character.CharacterTrait;
import com.vttcaseiro.library.SheetHistory;
import com.vttcaseiro.repository.MesaRepository;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Dono das fichas abertas nesta sessao e da ponte com o
 * {@link MesaRepository}. Antes isso era um {@code Map} solto dentro do
 * Main.java, com cada metodo (criar, abrir, salvar) decidindo por conta
 * propria o que fazer com ele. Agora e um unico lugar com uma API clara.
 */
public class CharacterService {
    private static final Log log = Log.of(CharacterService.class);

    private final MesaRepository repository;
    private final Map<String, CharacterSheet> openCharacters = new LinkedHashMap<>();
    /** id da ficha -> nome do ARQUIVO dela agora (ja sem acentos, como {@link MesaRepository#fileNameOf}). */
    private final Map<String, String> savedNames = new LinkedHashMap<>();

    public CharacterService(MesaRepository repository) {
        this.repository = repository;
    }

    /** Cria uma ficha nova (com um traco de exemplo, pra ter o que testar
     * ate existir uma tela de edicao de verdade) e ja salva na mesa.
     *
     * @throws IllegalArgumentException se o nome for vazio
     * @throws IOException              se nao conseguir salvar
     */
    public CharacterSheet create(String name) throws IOException {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("O nome do personagem não pode ser vazio.");
        }
        CharacterSheet sheet = new CharacterSheet(name.trim());
        save(sheet);
        return sheet;
    }

    public void save(CharacterSheet sheet) throws IOException {
        if (sheet.getName() == null || sheet.getName().isBlank()) {
            throw new IOException("O nome do personagem não pode ser vazio.");
        }
        String wanted = MesaRepository.fileNameOf(sheet.getName());
        String current = currentFile(sheet.getId());
        String target = keepsFile(current, wanted) ? current : wanted;
        if (!target.equals(current) && takenByAnother(target, sheet.getId())) {
            // Nao grava por cima da ficha de OUTRO personagem que ja usa esse nome.
            throw new IOException("Já existe uma ficha chamada \"" + sheet.getName() + "\" nesta mesa.");
        }
        write(sheet, current, target);
        log.info("Ficha salva: " + sheet.getName());
    }

    /** Grava no arquivo {@code target} e, se ela mudou de nome, tira o arquivo antigo (so depois de gravar o novo). */
    private void write(CharacterSheet sheet, String current, String target) throws IOException {
        repository.getSheetHistory().beforeSave(sheet, current);
        repository.saveCharacter(sheet, target);
        savedNames.put(sheet.getId(), target);
        openCharacters.put(sheet.getId(), sheet);
        // no Windows "Lyra" e "LYRA" sao o mesmo arquivo: nao pode apagar o que acabou de gravar
        if (current != null && !current.equalsIgnoreCase(target)) repository.deleteCharacter(current);
    }

    /** O arquivo atual ainda serve pra esse nome? ("Personagem" ou "Personagem 2", de quando o nome ja tinha dono) */
    private static boolean keepsFile(String current, String wanted) {
        return current != null && (current.equals(wanted)
                || current.startsWith(wanted + " ") && current.substring(wanted.length() + 1).matches("\\d{1,4}"));
    }

    /** Arquivo desta ficha: o que ja se sabe ou, se ainda nao foi aberta agora, procurando pelo id no disco. */
    private String currentFile(String id) {
        String known = savedNames.get(id);
        if (known != null) return known;
        for (String file : list()) {
            if (id.equals(idIn(file))) {
                savedNames.put(id, file);
                return file;
            }
        }
        return null;
    }

    /** Id da ficha deste arquivo (null = nao existe ou nao abre). */
    public String idOf(String file) {
        return file == null ? null : idIn(file);
    }

    private String idIn(String file) {
        for (Map.Entry<String, String> e : savedNames.entrySet()) if (e.getValue().equalsIgnoreCase(file)) return e.getKey();
        try {
            return repository.loadCharacter(file).getId();
        } catch (IOException | RuntimeException ex) {
            return null; // arquivo ilegivel
        }
    }

    /** Esse arquivo existe e e de outra ficha? (ilegivel conta: pode ser uma ficha que ainda da pra recuperar) */
    private boolean takenByAnother(String file, String id) {
        return list().stream().anyMatch(file::equalsIgnoreCase) && !id.equals(idIn(file));
    }

    /** Todas as fichas da mesa (a copia em memoria, quando ela ja esta aberta). */
    public List<CharacterSheet> all() {
        List<CharacterSheet> out = new java.util.ArrayList<>();
        for (String file : list()) {
            try {
                CharacterSheet sheet = repository.loadCharacter(file);
                CharacterSheet open = openCharacters.get(sheet.getId());
                out.add(open != null ? open : sheet);
            } catch (IOException | RuntimeException ex) {
                log.warn("Ficha ilegivel ignorada (" + file + "): " + ex.getMessage());
            }
        }
        return out;
    }

    public CharacterSheet open(String name) throws IOException {
        CharacterSheet sheet = repository.loadCharacter(name);
        openCharacters.put(sheet.getId(), sheet);
        savedNames.put(sheet.getId(), MesaRepository.fileNameOf(name));
        return sheet;
    }

    /** Guarda esta instancia como a aberta (a da janela da ficha, pra nao ter duas copias divergindo). */
    public void keepOpen(CharacterSheet sheet) {
        if (sheet != null && sheet.getId() != null) openCharacters.put(sheet.getId(), sheet);
    }

    public Optional<CharacterSheet> findOpen(String characterId) {
        return Optional.ofNullable(openCharacters.get(characterId));
    }

    /**
     * Acha a ficha pelo id: primeiro nas ja carregadas nesta sessao, depois
     * lendo as fichas da mesa do disco (e guardando no cache). Usado pelo
     * token ligado a uma ficha que ninguem abriu ainda nesta sessao.
     */
    public Optional<CharacterSheet> findById(String characterId) {
        if (characterId == null) return Optional.empty();
        CharacterSheet cached = openCharacters.get(characterId);
        if (cached != null) return Optional.of(cached);
        for (String name : list()) {
            try {
                CharacterSheet sheet = repository.loadCharacter(name);
                if (characterId.equals(sheet.getId())) {
                    openCharacters.put(sheet.getId(), sheet);
                    savedNames.put(sheet.getId(), name);
                    return Optional.of(sheet);
                }
            } catch (IOException | RuntimeException ex) {
                log.warn("Ficha ilegivel ignorada (" + name + "): " + ex.getMessage());
            }
        }
        return Optional.empty();
    }

    /**
     * Guarda uma ficha que chegou da REDE. Diferente de save(), aceita trocar
     * o objeto em memoria (a versao da rede e a nova), e nunca recusa por
     * nome repetido -- quem manda nela e o dono, nao esta maquina.
     */
    public void storeFromNetwork(CharacterSheet sheet) throws IOException {
        String wanted = MesaRepository.fileNameOf(sheet.getName() == null || sheet.getName().isBlank() ? "Personagem" : sheet.getName());
        String current = currentFile(sheet.getId());
        String target = keepsFile(current, wanted) ? current : wanted;
        // outro personagem ja usa esse nome: as duas fichas convivem ("Personagem" e "Personagem 2")
        for (int n = 2; !target.equals(current) && takenByAnother(target, sheet.getId()); n++) target = wanted + " " + n;
        write(sheet, current, target);
    }

    /** Apaga a ficha da mesa (o arquivo). Tokens ligados a ela ficam no mapa, so sem ficha. */
    public void delete(String name) throws IOException {
        if (name == null || !list().contains(name)) throw new IOException("Ficha não encontrada: " + name);
        String id = idIn(name);
        if (id != null) repository.getSheetHistory().keepNow(id, name); // da pra recuperar depois
        repository.deleteCharacter(name);
        savedNames.entrySet().removeIf(e -> {
            if (!name.equals(MesaRepository.fileNameOf(e.getValue()))) return false;
            openCharacters.remove(e.getKey());
            return true;
        });
        log.info("Ficha apagada: " + name);
    }

    /**
     * Troca o nome do personagem (e do arquivo). Se a ficha estiver aberta, mude pela instancia aberta
     * ({@code openInstance}) pra janela e a mesa nao divergirem.
     *
     * @throws IllegalArgumentException nome vazio
     * @throws IOException              nome ja usado por outra ficha, ou erro ao salvar
     */
    public CharacterSheet rename(String name, String newName, CharacterSheet openInstance) throws IOException {
        if (newName == null || newName.isBlank()) throw new IllegalArgumentException("O nome do personagem não pode ser vazio.");
        CharacterSheet sheet = openInstance != null ? openInstance : open(name);
        savedNames.putIfAbsent(sheet.getId(), MesaRepository.fileNameOf(name));
        String before = sheet.getName();
        sheet.setName(newName.trim());
        try {
            save(sheet);
        } catch (IOException ex) {
            sheet.setName(before);
            throw ex;
        }
        return sheet;
    }

    /** Copia a ficha com outro nome (outro personagem: id novo). Bom pra NPCs parecidos. */
    public CharacterSheet duplicate(String name, String newName) throws IOException {
        if (newName == null || newName.isBlank()) throw new IllegalArgumentException("O nome do personagem não pode ser vazio.");
        if (list().contains(MesaRepository.fileNameOf(newName.trim()))) {
            throw new IOException("Já existe uma ficha chamada \"" + newName.trim() + "\" nesta mesa.");
        }
        CharacterSheet copy = repository.loadCharacter(name);
        copy.assignNewId();
        copy.setName(newName.trim());
        save(copy);
        return copy;
    }

    /** Apaga a copia local da ficha com esse id (o mestre escondeu dos jogadores). Devolve o nome, ou null. */
    public String removeById(String characterId) throws IOException {
        repository.getSheetHistory().forget(characterId); // escondida: as versoes antigas tambem saem daqui
        Optional<CharacterSheet> s = findById(characterId);
        if (s.isEmpty()) return null;
        String saved = currentFile(characterId);
        String name = saved != null ? saved : s.get().getName();
        repository.deleteCharacter(name);
        savedNames.remove(characterId);
        openCharacters.remove(characterId);
        return name;
    }

    /** Apagada da mesa por outra pessoa: some daqui tambem, mas fica no historico (da pra recuperar). Devolve o nome. */
    public String deleteById(String characterId) throws IOException {
        Optional<CharacterSheet> s = findById(characterId);
        if (s.isEmpty()) return null;
        String saved = currentFile(characterId);
        String name = saved != null ? saved : MesaRepository.fileNameOf(s.get().getName());
        delete(name);
        openCharacters.remove(characterId);
        savedNames.remove(characterId);
        return name;
    }

    /** Versoes guardadas da ficha, da mais nova pra mais velha. */
    public List<SheetHistory.Version> versions(CharacterSheet sheet) {
        return repository.getSheetHistory().versions(sheet.getId());
    }

    public CharacterSheet loadVersion(SheetHistory.Version version) throws IOException {
        return repository.getSheetHistory().load(version);
    }

    /**
     * Volta a ficha pra uma versao antiga (a de agora fica no historico). O nome, o dono e se ela esta escondida
     * continuam como estao hoje. Devolve a ficha que passou a valer.
     */
    public CharacterSheet restore(CharacterSheet current, SheetHistory.Version version) throws IOException {
        CharacterSheet old = loadVersion(version);
        if (!old.getId().equals(current.getId())) throw new IOException("Esta versão é de outra ficha.");
        repository.getSheetHistory().keepNow(current.getId(), currentFile(current.getId()));
        old.setName(current.getName());
        old.setPlayerName(current.getPlayerName());
        old.setOwnerPlayerId(current.getOwnerPlayerId());
        old.setHiddenFromPlayers(current.isHiddenFromPlayers());
        save(old);
        log.info("Ficha voltou pra uma versao antiga: " + old.getName());
        return old;
    }

    /** Fichas apagadas que ainda dao pra recuperar. */
    public List<SheetHistory.Deleted> deleted() {
        java.util.Set<String> existing = new java.util.HashSet<>();
        for (String file : list()) {
            String id = idIn(file);
            if (id != null) existing.add(id);
        }
        return repository.getSheetHistory().deleted(existing);
    }

    /** Traz de volta uma ficha apagada. Se o nome ja tem dono, as duas ficam ("Lyra" e "Lyra 2"). */
    public CharacterSheet recover(SheetHistory.Deleted deleted) throws IOException {
        CharacterSheet sheet = loadVersion(deleted.version());
        if (findById(sheet.getId()).isPresent()) throw new IOException("Essa ficha já está na mesa.");
        storeFromNetwork(sheet);
        log.info("Ficha recuperada: " + sheet.getName());
        return sheet;
    }

    public List<String> list() {
        try {
            return repository.listCharacters();
        } catch (IOException ex) {
            log.warn("Não foi possível listar fichas: " + ex.getMessage());
            return List.of();
        }
    }
}
