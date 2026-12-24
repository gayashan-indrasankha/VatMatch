package lk.vatmatch;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class InfoIT extends DatabaseTestBase {

  @Autowired MockMvc mvc;

  @Test
  @Tag("R19")
  void answersWithoutSigningIn() throws Exception {
    mvc.perform(get("/api/info"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.version").isNotEmpty())
        .andExpect(jsonPath("$.commit").isNotEmpty())
        .andExpect(jsonPath("$.demo").value(false))
        .andExpect(jsonPath("$.demoAccounts").isEmpty());
  }

  @Test
  @Tag("T13")
  void refusesAPathThatHasNoRuleWithoutSigningIn() throws Exception {
    mvc.perform(get("/api/records")).andExpect(status().isForbidden());
  }
}
