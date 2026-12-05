package top.customizr.system.model;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import top.customizr.system.security.JwtAuthenticationFilter;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthFilter;
    private final UserDetailsService userDetailsService;

    public SecurityConfig(JwtAuthenticationFilter jwtAuthFilter, UserDetailsService userDetailsService) {
        this.jwtAuthFilter = jwtAuthFilter;
        this.userDetailsService = userDetailsService;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(auth -> auth
                        // respostas assincronas (transmissao ao vivo /live/.../events) ja foram autorizadas
                        // na requisicao original; o filtro JWT nao roda de novo nesses despachos
                        .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ASYNC).permitAll()
                        .requestMatchers("/h2-console/**").permitAll()
                        .requestMatchers("/error").permitAll()
                        // tela da mesa (arquivos estaticos); os dados ela busca na API com o token
                        .requestMatchers(org.springframework.http.HttpMethod.GET, "/mesa", "/mesa/**").permitAll()
                        // o site (Angular, montado junto no Dockerfile); os dados ele tambem busca na API com o token
                        .requestMatchers(org.springframework.http.HttpMethod.GET, "/", "/app", "/app/**").permitAll()
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/user/create").permitAll()
                        .requestMatchers("/api/auth/**").permitAll() // Endpoints de login/registro
                        // catalogo de todos (itens, magias, classes, especies, antecedentes, talentos, bestiario):
                        // so administrador (ADMIN_USERS) cria, importa, altera ou apaga. Ler continua livre.
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/item/import", "/item/update-from-dump",
                                "/item/create", "/spell/create", "/spell/import", "/spell/class-lists/import", "/class/import",
                                "/class/subclass-features", "/class-spell/add", "/content/**", "/monster/import",
                                "/source/create").hasRole("ADMIN")
                        .requestMatchers(org.springframework.http.HttpMethod.PUT, "/item/update/**", "/spell/update/**").hasRole("ADMIN")
                        .requestMatchers(org.springframework.http.HttpMethod.DELETE, "/item/*", "/spell/*").hasRole("ADMIN")
                        .anyRequest().authenticated()
                )
                // sem login (ou com ele vencido) = 401, que manda a tela pro login; 403 fica so pra "sem permissao"
                .exceptionHandling(e -> e.authenticationEntryPoint(
                        new org.springframework.security.web.authentication.HttpStatusEntryPoint(
                                org.springframework.http.HttpStatus.UNAUTHORIZED)))
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                // Aqui chamamos o método sem argumentos, pois ele usa os Beans da própria classe
                .authenticationProvider(authenticationProvider())
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);

        // Necessário para o H2 Console funcionar
        http.headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()));

        return http.build();
    }

    @Bean
    public AuthenticationProvider authenticationProvider() {
        // Passa o userDetailsService injetado no construtor
        DaoAuthenticationProvider authProvider = new DaoAuthenticationProvider(userDetailsService);
        // Passa o passwordEncoder criado abaixo
        authProvider.setPasswordEncoder(passwordEncoder());
        return authProvider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}