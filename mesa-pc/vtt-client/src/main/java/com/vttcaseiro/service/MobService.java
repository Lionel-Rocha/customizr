package com.vttcaseiro.service;

import com.vttcaseiro.app.Log;
import com.vttcaseiro.mob.MobSheet;
import com.vttcaseiro.repository.MesaRepository;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Espelha CharacterService, so que para MobSheet -- mesma logica de "dono
 * do que esta aberto nesta sessao + ponte com o MesaRepository", so que
 * pra monstros/NPCs em vez de fichas de jogador. Separado de proposito em
 * vez de generalizar os dois services num so: as regras de negocio de
 * criar um monstro (sem trait de exemplo, CR inicial padrao) sao
 * diferentes das de criar uma ficha de jogador.
 */
public class MobService {
    private static final Log log = Log.of(MobService.class);

    private final MesaRepository repository;
    private final Map<String, MobSheet> openMobs = new LinkedHashMap<>();

    public MobService(MesaRepository repository) {
        this.repository = repository;
    }

    /**
     * @throws IllegalArgumentException se o nome for vazio
     * @throws IOException              se nao conseguir salvar
     */
    public MobSheet create(String name) throws IOException {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("O nome do monstro nao pode ser vazio.");
        }
        MobSheet mob = new MobSheet(name.trim());
        save(mob);
        return mob;
    }

    /** Grava no arquivo do proprio monstro. Outro com o mesmo nome fica intacto: os dois convivem ("Goblin", "Goblin 2"). */
    public synchronized void save(MobSheet mob) throws IOException {
        index();
        String wanted = MesaRepository.fileNameOf(mob.getName());
        String current = fileOf.get(mob.getId());
        String target = keepsFile(current, wanted, mob.getId()) ? current : wanted;
        for (int n = 2; !target.equals(current) && takenByAnother(target, mob.getId()); n++) target = wanted + " " + n;
        repository.saveMob(mob, target);
        remember(mob.getId(), target);
        openMobs.put(mob.getId(), mob);
        if (current != null && !current.equals(target)) {
            List<String> files = list();
            if (!current.equalsIgnoreCase(target)) {
                repository.deleteMob(current);
                idOf.remove(key(current));
            } else if (files.contains(current) && files.contains(target)) {
                repository.deleteMob(current); // disco que separa maiusculas (no Windows os dois sao o mesmo arquivo)
            } else if (!files.contains(target)) {
                fileOf.put(mob.getId(), current); // o disco manteve as maiusculas de antes
            }
        }
        log.info("Monstro salvo: " + mob.getName());
    }

    /** id do monstro -> nome do arquivo dele. */
    private final Map<String, String> fileOf = new LinkedHashMap<>();
    /** arquivo (sem diferenciar maiusculas) -> id do monstro ("" = ilegivel). Cada arquivo e lido uma vez so. */
    private final Map<String, String> idOf = new LinkedHashMap<>();

    private static String key(String file) {
        return file.toLowerCase(java.util.Locale.ROOT);
    }

    private void remember(String id, String file) {
        idOf.put(key(file), id);
        fileOf.put(id, file);
    }

    /** Confere a pasta: arquivo novo entra, arquivo que sumiu sai. */
    private void index() {
        List<String> files = list();
        java.util.Set<String> now = new java.util.HashSet<>();
        for (String f : files) now.add(key(f));
        idOf.keySet().retainAll(now);
        fileOf.values().removeIf(f -> !now.contains(key(f)));
        for (String f : files) {
            if (idOf.containsKey(key(f))) continue;
            String id = null;
            try {
                id = repository.loadMob(f).getId();
            } catch (IOException | RuntimeException ignored) {
                // ilegivel: conta como ocupado (pode dar pra recuperar)
            }
            idOf.put(key(f), id == null ? "" : id);
            if (id != null) fileOf.putIfAbsent(id, f);
        }
    }

    private boolean takenByAnother(String file, String id) {
        String owner = idOf.get(key(file));
        return owner != null && !owner.equals(id);
    }

    /** O arquivo de agora ainda serve? ("Goblin", ou "Goblin 2" enquanto outro monstro usa "Goblin") */
    private boolean keepsFile(String current, String wanted, String id) {
        if (current == null) return false;
        return current.equals(wanted) || (current.startsWith(wanted + " ")
                && current.substring(wanted.length() + 1).matches("\\d{1,4}") && takenByAnother(wanted, id));
    }

    /** Ja existe um monstro nesse nome de arquivo? */
    public boolean nameTaken(String name) {
        String wanted = MesaRepository.fileNameOf(name);
        return list().stream().anyMatch(wanted::equalsIgnoreCase);
    }

    public synchronized MobSheet open(String name) throws IOException {
        MobSheet mob = repository.loadMob(name);
        openMobs.put(mob.getId(), mob);
        remember(mob.getId(), name);
        return mob;
    }

    public synchronized Optional<MobSheet> findOpen(String mobId) {
        return Optional.ofNullable(openMobs.get(mobId));
    }

    /** Pelo id: cache primeiro, depois os arquivos da mesa (mesmo jeito do
     * CharacterService.findById). */
    public synchronized Optional<MobSheet> findById(String mobId) {
        if (mobId == null) return Optional.empty();
        Optional<MobSheet> open = findOpen(mobId);
        if (open.isPresent()) return open;
        index();
        String file = fileOf.get(mobId);
        if (file == null) return Optional.empty();
        try {
            return Optional.of(open(file));
        } catch (IOException | RuntimeException ex) {
            return Optional.empty();
        }
    }

    private void forget(String file) {
        String id = idOf.remove(key(file));
        if (id == null) return;
        openMobs.remove(id);
        fileOf.remove(id);
    }

    /** Apaga o monstro da mesa (o arquivo). Tokens que ja estao no mapa continuam. */
    public synchronized void delete(String name) throws IOException {
        if (name == null || !list().contains(name)) throw new IOException("Monstro não encontrado: " + name);
        index();
        repository.deleteMob(name);
        forget(name);
        log.info("Monstro apagado: " + name);
    }

    /**
     * Troca o nome do monstro (e do arquivo).
     *
     * @throws IllegalArgumentException nome vazio ou ja usado
     */
    public synchronized MobSheet rename(String name, String newName) throws IOException {
        if (newName == null || newName.isBlank()) throw new IllegalArgumentException("O nome do monstro não pode ser vazio.");
        String target = MesaRepository.fileNameOf(newName.trim());
        if (!target.equalsIgnoreCase(name) && nameTaken(target)) {
            throw new IllegalArgumentException("Já existe um monstro chamado \"" + target + "\".");
        }
        MobSheet mob = open(name);
        String before = mob.getName();
        mob.setName(newName.trim());
        try {
            save(mob); // grava no arquivo novo e so entao tira o antigo
        } catch (IOException | RuntimeException ex) {
            mob.setName(before);
            throw ex;
        }
        return mob;
    }

    /** Copia o monstro com outro nome (ex.: "Goblin chefe" a partir do "Goblin"), com id novo, pra editar a copia. */
    public synchronized MobSheet duplicate(String name, String newName) throws IOException {
        if (newName == null || newName.isBlank()) throw new IllegalArgumentException("O nome do monstro não pode ser vazio.");
        if (nameTaken(newName.trim())) {
            throw new IllegalArgumentException("Já existe um monstro chamado \"" + newName.trim() + "\".");
        }
        MobSheet copy = repository.loadMob(name);
        copy.assignNewId();
        copy.setName(newName.trim());
        save(copy);
        return copy;
    }

    /** Sugestao de nome livre pra copia: "Goblin 2", "Goblin 3"... */
    public String freeCopyName(String name) {
        int n = 2;
        while (nameTaken(name + " " + n)) n++;
        return name + " " + n;
    }

    /** Apaga a copia local do monstro com esse id (o mestre escondeu dos jogadores). Devolve o nome, ou null. */
    public synchronized String removeById(String mobId) throws IOException {
        Optional<MobSheet> m = findById(mobId);
        if (m.isEmpty()) return null;
        index();
        String file = fileOf.get(mobId);
        if (file != null) {
            repository.deleteMob(file);
            forget(file);
        }
        openMobs.remove(mobId);
        return m.get().getName();
    }

    public List<String> list() {
        try {
            return repository.listMobs();
        } catch (IOException ex) {
            log.warn("Nao foi possivel listar monstros: " + ex.getMessage());
            return List.of();
        }
    }
}
