package top.customizr.system.controllers;

import jakarta.persistence.EntityNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import top.customizr.system.dto.UserSignupRequest;
import org.springframework.web.bind.annotation.*;
import top.customizr.system.model.User;
import top.customizr.system.repository.UserRepository;

import java.util.UUID;

@RestController
@RequestMapping("user")
public class UserController {

    private UserRepository userRepository;

    private final top.customizr.system.security.CustomUserDetailsService userDetailsService;

    public UserController(UserRepository userRepository,
                          top.customizr.system.security.CustomUserDetailsService userDetailsService){
        this.userRepository = userRepository;
        this.userDetailsService = userDetailsService;
    }

    /** Quem esta logado (a tela da mesa usa pra saber quais tokens sao seus). */
    @GetMapping("/me")
    public User me(@org.springframework.security.core.annotation.AuthenticationPrincipal
                   org.springframework.security.core.userdetails.UserDetails loggedUser) {
        return userRepository.findByName(loggedUser.getUsername())
                .orElseThrow(() -> new EntityNotFoundException("Usuário não encontrado."));
    }

    /** Nome mais longo que isso nao cabe nas telas (e nao e nome de ninguem). */
    static final int MAX_NAME = 80;
    static final int MAX_PASSWORD_BYTES = 72;

    @PostMapping("/create")
    public User create(@RequestBody UserSignupRequest request) {
        String name = request == null || request.name() == null ? "" : request.name().strip();
        String password = request == null || request.password() == null ? "" : request.password();
        if (name.isEmpty() || password.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Informe nome e senha.");
        }
        if (name.length() > MAX_NAME) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nome grande demais (máximo " + MAX_NAME + " letras).");
        }
        // o BCrypt so usa os primeiros 72 bytes (e recusa mais que isso); letra com acento ocupa 2
        if (password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Senha grande demais (máximo " + MAX_PASSWORD_BYTES
                    + " letras; as com acento contam mais).");
        }
        if (password.startsWith("$2a$")) { // seria confundida com uma senha ja criptografada
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A senha não pode começar com \"$2a$\".");
        }
        if (userDetailsService.isAdminName(name)) {
            // senao quem cadastrasse primeiro um nome do ADMIN_USERS virava administrador
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Esse nome é reservado. Escolha outro.");
        }
        if (userRepository.existsByNameIgnoreCase(name)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Esse nome já está em uso. Escolha outro.");
        }
        // sempre um usuario NOVO (id gerado aqui): o corpo da requisicao nao escolhe id
        return userRepository.save(new User(name, password));
    }

    @GetMapping("/{userId}")
    public User getUser(@PathVariable UUID userId){
        User user = userRepository.findById(userId).orElseThrow(() -> new EntityNotFoundException("Usuário não encontrado."));
        return user;
    }
}
