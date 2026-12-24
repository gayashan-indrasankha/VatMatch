package lk.vatmatch.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import jakarta.servlet.http.Cookie;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Signs in through the real endpoint, so the tests use the real session. */
final class SignIn {

  private SignIn() {}

  /**
   * The cookie and the header of a page that did what the screens do: read the cookie that a first
   * request sets, and repeat it. The test helper csrf() of Spring Security is not used, because it
   * replaces the token store of the filter that all tests of this context share.
   */
  static RequestPostProcessor csrf(MockMvc mvc) throws Exception {
    Cookie cookie = mvc.perform(get("/api/info")).andReturn().getResponse().getCookie("XSRF-TOKEN");
    return request -> {
      request.setCookies(cookie);
      request.addHeader("X-XSRF-TOKEN", cookie.getValue());
      return request;
    };
  }

  static MvcResult attempt(MockMvc mvc, MockHttpSession session, String username, String password)
      throws Exception {
    return mvc.perform(
            post("/api/login")
                .session(session)
                .with(csrf(mvc))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, password)))
        .andReturn();
  }

  /** Returns the session of a person who signed in. Fails if the sign-in was refused. */
  static MockHttpSession as(MockMvc mvc, String username, String password) throws Exception {
    MockHttpSession session = new MockHttpSession();
    MvcResult result = attempt(mvc, session, username, password);
    if (result.getResponse().getStatus() != 200) {
      throw new AssertionError(
          "Sign-in of " + username + " answered " + result.getResponse().getStatus());
    }
    return session;
  }
}
