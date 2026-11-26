package top.customizr.system.dto;

/**
 * Cadastro: so nome e senha. (Antes o corpo virava um User inteiro, e mandar o "userId" de outra pessoa
 * sobrescrevia o nome e a senha dela.)
 */
public record UserSignupRequest(String name, String password) {
}
