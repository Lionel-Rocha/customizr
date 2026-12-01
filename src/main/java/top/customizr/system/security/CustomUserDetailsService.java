package top.customizr.system.security; // Note que o pacote tem que ser o mesmo

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import top.customizr.system.model.User;
import top.customizr.system.repository.UserRepository;

@Service
public class CustomUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;
    /** Quem pode mexer no catalogo de todos (itens, magias, classes...): nomes separados por virgula (ADMIN_USERS). */
    private final java.util.Set<String> admins;

    public CustomUserDetailsService(UserRepository userRepository,
                                    @Value("${customizr.admin-users:${ADMIN_USERS:}}") String adminUsers) {
        this.userRepository = userRepository;
        java.util.Set<String> set = new java.util.HashSet<>();
        for (String n : adminUsers == null ? new String[0] : adminUsers.split(",")) {
            if (!n.isBlank()) set.add(n.strip().toLowerCase(java.util.Locale.ROOT));
        }
        this.admins = set;
    }

    /** Este nome esta na lista de administradores (ADMIN_USERS)? */
    public boolean isAdminName(String name) {
        return name != null && admins.contains(name.strip().toLowerCase(java.util.Locale.ROOT));
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        User user = userRepository.findByName(username)
                .orElseThrow(() -> new UsernameNotFoundException("Usuário não encontrado: " + username));

        return org.springframework.security.core.userdetails.User.builder()
                .username(user.getName())
                .password(user.getPassword()) // Lembre-se de adicionar este campo no seu User
                .roles(isAdminName(user.getName()) ? new String[]{"USER", "ADMIN"} : new String[]{"USER"})
                .build();
    }
}