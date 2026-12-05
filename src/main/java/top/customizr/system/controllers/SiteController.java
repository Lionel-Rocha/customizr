package top.customizr.system.controllers;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * O site (Angular) vai junto com a API, em /app/ (o Dockerfile monta o front e poe em static/app). Assim ele chama a
 * API no mesmo endereco, sem CORS. As telas do site (/app/entrar, /app/mesas, /app/mesa/1...) abrem o index.html e o
 * Angular mostra a tela certa; arquivos de verdade (js, css, imagens) o Spring serve direto.
 */
@Controller
public class SiteController {

    @GetMapping("/")
    public String root() {
        return "redirect:/app/";
    }

    @GetMapping({"/app", "/app/", "/app/entrar", "/app/mesas", "/app/mesa/{id}"})
    public String site() {
        return "forward:/app/index.html";
    }
}
