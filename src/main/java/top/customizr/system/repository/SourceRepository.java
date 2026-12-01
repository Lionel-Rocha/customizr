package top.customizr.system.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import top.customizr.system.model.Source;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface SourceRepository extends JpaRepository<Source, UUID> {
    Optional<Source> getSourceByCode(String code);

    Optional<Source> findFirstByCodeIgnoreCase(String code);

    /**
     * Pros importadores: o codigo exato ou, se nao houver, o mesmo sem ligar pra maiusculas. O 5etools usa "FRHoF" e
     * "WoW"; procurar so em maiusculas nao achava o livro e criava outro igual.
     */
    default Optional<Source> findByCode(String code) {
        return getSourceByCode(code).or(() -> findFirstByCodeIgnoreCase(code));
    }
}
