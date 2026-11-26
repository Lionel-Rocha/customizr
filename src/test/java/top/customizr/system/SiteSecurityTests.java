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
}
