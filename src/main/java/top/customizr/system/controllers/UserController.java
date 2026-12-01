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

    public UserController(UserRepository userRepository){
        this.userRepository = userRepository;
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
