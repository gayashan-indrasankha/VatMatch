package lk.vatmatch.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import lk.vatmatch.DatabaseTestBase;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * docs/design.md "Reload and bookmarks": an address that is neither a file nor below /api gets the
 * page. The test has its own small page, because the built screens are not part of this build.
 */
@SpringBootTest(properties = "vatmatch.demo=false")
@AutoConfigureMockMvc
class ScreenAddressIT extends DatabaseTestBase {

  private static final Path SCREENS = screens();

  private static Path screens() {
    try {
      Path dir = Files.createTempDirectory("vatmatch-screens");
      Files.writeString(dir.resolve("index.html"), "<html><title>the page of the screens</title>");
      Files.createDirectories(dir.resolve("assets"));
      Files.writeString(dir.resolve("assets/app.js"), "console.log('app');");
      return dir;
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  @DynamicPropertySource
  static void staticFiles(DynamicPropertyRegistry registry) {
    registry.add("spring.web.resources.static-locations", () -> "file:" + SCREENS + "/");
  }

  @Autowired MockMvc mvc;

  @Test
  @Tag("R17")
  void opensTheScreenOfAnAddressAfterAReload() throws Exception {
    for (String address :
        new String[] {"/sign-in", "/months/2026-10", "/months/2026-10/records/17", "/history"}) {
      mvc.perform(get(address))
          .andExpect(status().isOk())
          .andExpect(content().string(Matchers.containsString("the page of the screens")));
    }
  }

  @Test
  void sendsTheRootToThePage() throws Exception {
    // Spring's welcome page forwards. MockMvc shows the forward and does not follow it.
    mvc.perform(get("/")).andExpect(status().isOk()).andExpect(forwardedUrl("index.html"));
  }

  @Test
  void stillServesARealFileAsTheFile() throws Exception {
    mvc.perform(get("/assets/app.js"))
        .andExpect(status().isOk())
        .andExpect(content().string("console.log('app');"));
  }

  @Test
  void doesNotAnswerAMissingFileWithThePage() throws Exception {
    mvc.perform(get("/assets/missing.js")).andExpect(status().isNotFound());
  }

  @Test
  @Tag("R17")
  void refusesAnUnknownAddressBelowApiInTheErrorFormatAndNeverWithThePage() throws Exception {
    mvc.perform(get("/api/unknown"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("NOT_SIGNED_IN"));
    MockHttpSession preparer = SignIn.as(mvc, "preparer", PREPARER_PASSWORD);
    mvc.perform(get("/api/unknown").session(preparer))
        .andExpect(status().isForbidden())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("WRONG_ROLE"))
        .andExpect(content().string(Matchers.not(Matchers.containsString("the page"))));
  }

  @Test
  @Tag("R17")
  void answersNotFoundInTheErrorFormatWhereARuleAllowsButNothingIsThere() throws Exception {
    // A rule allows this path for everybody who is signed in, and demo mode is off, so there is
    // no handler. It must not fall through to the page.
    MockHttpSession preparer = SignIn.as(mvc, "preparer", PREPARER_PASSWORD);

    mvc.perform(get("/api/demo/samples/anything").session(preparer))
        .andExpect(status().isNotFound())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("NOT_FOUND"))
        .andExpect(content().string(Matchers.not(Matchers.containsString("the page"))));
  }

  @Test
  void refusesAPostToAScreenAddress() throws Exception {
    mvc.perform(post("/months/2026-10").with(SignIn.csrf(mvc)))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void keepsTheActuatorClosedExceptHealth() throws Exception {
    mvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
  }

  @Test
  @Tag("R17")
  void sendsTheSecurityHeadersWithThePageAndWithEveryKindOfAnswer() throws Exception {
    MockHttpSession preparer = SignIn.as(mvc, "preparer", PREPARER_PASSWORD);
    var answers =
        java.util.List.of(
            mvc.perform(get("/months/2026-10")),
            mvc.perform(get("/assets/app.js")),
            mvc.perform(get("/api/info")),
            mvc.perform(get("/api/me")),
            mvc.perform(get("/api/unknown").session(preparer)),
            mvc.perform(get("/api/demo/samples/x").session(preparer)),
            mvc.perform(post("/api/login").content("{}")));
    for (var answer : answers) {
      answer
          .andExpect(
              header()
                  .string(
                      "Content-Security-Policy",
                      "default-src 'self'; img-src 'self' data:; frame-ancestors 'none';"
                          + " base-uri 'self'; form-action 'self'"))
          .andExpect(header().string("X-Content-Type-Options", "nosniff"))
          .andExpect(header().string("Referrer-Policy", "same-origin"));
    }
  }

  @Test
  @Tag("R17")
  void sendsStrictTransportSecurityOnASecureRequestOnly() throws Exception {
    mvc.perform(get("/api/info").secure(true))
        .andExpect(header().string("Strict-Transport-Security", "max-age=31536000"));
    mvc.perform(get("/api/info")).andExpect(header().doesNotExist("Strict-Transport-Security"));
  }

  @Test
  @Tag("R17")
  void answersTheErrorAddressItselfInTheErrorFormat() throws Exception {
    mvc.perform(get("/error"))
        .andExpect(status().isNotFound())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("NOT_FOUND"))
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(header().string("X-Content-Type-Options", "nosniff"));
  }
}
