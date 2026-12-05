package top.customizr.system;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** O site vai junto com a API (Dockerfile): abre sem login em /app/ e as telas dele caem no index.html. */
@SpringBootTest
@AutoConfigureMockMvc
class SiteHostingTests {

    @Autowired private MockMvc mockMvc;

    @Test
    void theRootGoesToTheSite() throws Exception {
        mockMvc.perform(get("/")).andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/app/"));
    }

    @Test
    void theSitePagesOpenWithoutLogin() throws Exception {
        for (String page : new String[] {"/app", "/app/", "/app/entrar", "/app/mesas", "/app/mesa/12"}) {
            mockMvc.perform(get(page)).andExpect(status().isOk()).andExpect(forwardedUrl("/app/index.html"));
        }
    }

    @Test
    void theApiStillNeedsLogin() throws Exception {
        mockMvc.perform(get("/campaign/")).andExpect(status().isUnauthorized());
    }
}
