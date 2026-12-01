package top.customizr.system;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import top.customizr.system.model.Campaign;
import top.customizr.system.model.Source;
import top.customizr.system.model.User;
import top.customizr.system.repository.SourceRepository;
import top.customizr.system.repository.UserRepository;
import top.customizr.system.security.CustomUserDetailsService;
import top.customizr.system.security.JwtService;
import top.customizr.system.service.CampaignService;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Revisao de 26/11: cadastro, nome unico, catalogo so de administrador e campanha so de quem esta nela. */
@SpringBootTest
@AutoConfigureMockMvc
class SiteSecurityTests {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private SourceRepository sourceRepository;
    @Autowired private CampaignService campaignService;
    @Autowired private JwtService jwtService;
    @Autowired private CustomUserDetailsService userDetailsService;

    private String tokenFor(String name) {
        if (userRepository.findByName(name).isEmpty()) userRepository.save(new User(name, "senha"));
        return "Bearer " + jwtService.generateToken(userDetailsService.loadUserByUsername(name));
    }

    @Test
    void signupCannotOverwriteSomeoneElsesAccount() throws Exception {
        User victim = userRepository.save(new User("vitima-" + UUID.randomUUID(), "senha-original"));
        String hackerName = "hacker-" + UUID.randomUUID();
        mockMvc.perform(post("/user/create").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + victim.getUserId() + "\",\"name\":\"" + hackerName + "\",\"password\":\"x\"}"))
                .andExpect(status().isOk());
        User after = userRepository.findById(victim.getUserId()).orElseThrow();
        assertEquals(victim.getName(), after.getName(), "a conta da vitima continua dela");
        User created = userRepository.findByName(hackerName).orElseThrow();
        assertNotEquals(victim.getUserId(), created.getUserId(), "o cadastro sempre cria um usuario novo");
    }

    @Test
    void repeatedOrBlankNamesAreRefused() throws Exception {
        String name = "unico-" + UUID.randomUUID();
        mockMvc.perform(post("/user/create").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"password\":\"a\"}")).andExpect(status().isOk());
        mockMvc.perform(post("/user/create").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name.toUpperCase() + "\",\"password\":\"b\"}")).andExpect(status().isConflict());
        mockMvc.perform(post("/user/create").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"  \",\"password\":\"b\"}")).andExpect(status().isBadRequest());
        assertEquals(1, userRepository.findAll().stream().filter(u -> u.getName().equalsIgnoreCase(name)).count());
    }

    @Test
    void onlyAdminsChangeTheSharedCatalog() throws Exception {
        String user = tokenFor("comum-" + UUID.randomUUID());
        String admin = tokenFor("admin-teste");
        String body = "{\"name\":\"Espada Teste\",\"type\":\"WEAPON\",\"rarity\":\"COMMON\",\"priceGp\":1}";
        mockMvc.perform(post("/item/create").header("Authorization", user).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/item/" + UUID.randomUUID())
                .header("Authorization", user)).andExpect(status().isForbidden());
        mockMvc.perform(post("/content/feats/import").header("Authorization", user).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isForbidden());
        // administrador passa da porta (o que acontece depois e com o servico)
        int code = mockMvc.perform(post("/item/create").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andReturn().getResponse().getStatus();
        assertNotEquals(403, code);
        assertNotEquals(401, code);
        // ler continua livre pra quem esta logado
        mockMvc.perform(get("/item/all").header("Authorization", user)).andExpect(status().isOk());
    }

    @Test
    void campaignDataAndBooksOnlyForItsPeople() throws Exception {
        String masterName = "mestre-" + UUID.randomUUID();
        String master = tokenFor(masterName);
        String outsider = tokenFor("intruso-" + UUID.randomUUID());
        Campaign c = campaignService.createCampaign("Mesa Secreta", masterName);
        mockMvc.perform(get("/campaign/" + c.getCode()).header("Authorization", outsider)).andExpect(status().isForbidden());
        mockMvc.perform(get("/campaign/" + c.getCode()).header("Authorization", master)).andExpect(status().isOk());
        mockMvc.perform(get("/character/" + c.getId() + "/characters").header("Authorization", outsider)).andExpect(status().isForbidden());
        mockMvc.perform(get("/character/" + c.getId() + "/characters").header("Authorization", master)).andExpect(status().isOk());

        Source book = sourceRepository.save(new Source("Livro Teste " + UUID.randomUUID(), "LT" + (System.nanoTime() % 1000)));
        String req = "{\"sourceUuid\":\"" + book.getId() + "\",\"campaignUuid\":\"" + c.getId() + "\"}";
        mockMvc.perform(post("/campaign/addSource").header("Authorization", outsider).contentType(MediaType.APPLICATION_JSON)
                .content(req)).andExpect(status().isForbidden());
        mockMvc.perform(post("/campaign/addSource").header("Authorization", master).contentType(MediaType.APPLICATION_JSON)
                .content(req)).andExpect(status().isNoContent());
    }

    private org.springframework.test.web.servlet.ResultActions signup(String name, String password) throws Exception {
        return mockMvc.perform(post("/user/create").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"password\":\"" + password + "\"}"));
    }

    private org.springframework.test.web.servlet.ResultActions login(String name, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + name + "\",\"password\":\"" + password + "\"}"));
    }

    /** 401 manda a tela pro login; antes vinha 500 (vencido) ou 403 (sem login) e a pessoa ficava presa no erro. */
    @Test
    void missingExpiredOrBrokenLoginIs401() throws Exception {
        mockMvc.perform(get("/user/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/user/me").header("Authorization", "Bearer abc.def.ghi")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/user/me").header("Authorization", "Bearer ")).andExpect(status().isUnauthorized());

        String name = "sessao-" + UUID.randomUUID();
        String valid = tokenFor(name);
        mockMvc.perform(get("/user/me").header("Authorization", valid)).andExpect(status().isOk());
        long normal = (long) org.springframework.test.util.ReflectionTestUtils.getField(jwtService, "jwtExpiration");
        String expired;
        try {
            org.springframework.test.util.ReflectionTestUtils.setField(jwtService, "jwtExpiration", -60_000L);
            expired = tokenFor(name);
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(jwtService, "jwtExpiration", normal);
        }
        mockMvc.perform(get("/user/me").header("Authorization", expired)).andExpect(status().isUnauthorized());
        // conta apagada com o login ainda valendo
        userRepository.delete(userRepository.findByName(name).orElseThrow());
        mockMvc.perform(get("/user/me").header("Authorization", valid)).andExpect(status().isUnauthorized());
        // um login velho guardado no navegador nao atrapalha entrar de novo
        String other = "volta-" + UUID.randomUUID();
        signup(other, "senha").andExpect(status().isOk());
        mockMvc.perform(post("/api/auth/login").header("Authorization", expired).contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + other + "\",\"password\":\"senha\"}")).andExpect(status().isOk());
    }

    @Test
    void nobodySignsUpWithAnAdminName() throws Exception {
        signup("Admin-Teste", "x").andExpect(status().isConflict());
        signup("  ADMIN-TESTE ", "x").andExpect(status().isConflict());
    }

    @Test
    void onlyAdminsCreateBooks() throws Exception {
        String body = "{\"name\":\"Livro " + UUID.randomUUID() + "\",\"code\":\"L" + (System.nanoTime() % 10000) + "\"}";
        mockMvc.perform(post("/source/create").header("Authorization", tokenFor("comum-" + UUID.randomUUID()))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mockMvc.perform(post("/source/create").header("Authorization", tokenFor("admin-teste"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
    }

    @Test
    void longPasswordsAndTheReasonOfTheError() throws Exception {
        var message = org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.message");
        signup("longa-" + UUID.randomUUID(), "a".repeat(73)).andExpect(status().isBadRequest())
                .andExpect(message.value(org.hamcrest.Matchers.containsString("Senha grande demais")));
        signup("acento-" + UUID.randomUUID(), "é".repeat(37)).andExpect(status().isBadRequest());
        signup("hash-" + UUID.randomUUID(), "$2a$10$qualquer").andExpect(status().isBadRequest());
        String name = "limite-" + UUID.randomUUID();
        signup(name, "a".repeat(72)).andExpect(status().isOk());
        login(name, "a".repeat(72)).andExpect(status().isOk());
        signup(name, "b").andExpect(status().isConflict()).andExpect(message.value("Esse nome já está em uso. Escolha outro."));
    }

    @Test
    void tooManyWrongPasswordsBlockOnlyThatAccount() throws Exception {
        String victim = "alvo-" + UUID.randomUUID(), other = "outra-" + UUID.randomUUID();
        signup(victim, "certa").andExpect(status().isOk());
        signup(other, "certa").andExpect(status().isOk());
        int max = top.customizr.system.security.LoginLimiter.MAX_FAILURES;
        for (int i = 0; i < max - 1; i++) login(victim, "errada").andExpect(status().isUnauthorized());
        login(victim, "certa").andExpect(status().isOk()); // acertou antes do limite: zera
        for (int i = 0; i < max; i++) login(victim, "errada").andExpect(status().isUnauthorized());
        login(victim, "certa").andExpect(status().isTooManyRequests());
        login(other, "certa").andExpect(status().isOk());
    }
}
