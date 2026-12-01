package top.customizr.system.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import top.customizr.system.model.User;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByName(String name);

    /** Nome ja usado (sem diferenciar maiuscula): dois iguais quebravam o login dos dois. */
    boolean existsByNameIgnoreCase(String name);
}
