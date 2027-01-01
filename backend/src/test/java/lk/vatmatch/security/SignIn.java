package lk.vatmatch.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import jakarta.servlet.http.Cookie;
import java.util.Arrays;
import java.util.stream.Stream;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Signs in through the real endpoint, so the tests use the real session and its cookie. */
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
      // Added to the others: a session cookie of the request stays.
      request.setCookies(
          Stream.concat(
                  Stream.ofNullable(request.getCookies()).flatMap(Arrays::stream),
                  Stream.of(cookie))
              .toArray(Cookie[]::new));
      request.addHeader("X-XSRF-TOKEN", cookie.getValue());
      return request;
    };
  }

  /**
   * @param session the cookie of the session that the browser has already, or none
   */
  static MvcResult attempt(MockMvc mvc, String username, String password, Cookie... session)
      throws Exception {
    var request =
        post("/api/login")
            .with(csrf(mvc))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, password));
    if (session.length > 0) {
      request.cookie(session);
    }
    return mvc.perform(request).andReturn();
  }

  /** Returns the session cookie of a person who signed in. Fails if the sign-in was refused. */
  static Cookie as(MockMvc mvc, String username, String password) throws Exception {
    MvcResult result = attempt(mvc, username, password);
    Cookie session = result.getResponse().getCookie("SESSION");
    if (result.getResponse().getStatus() != 200 || session == null) {
      throw new AssertionError(
          "Sign-in of " + username + " answered " + result.getResponse().getStatus());
    }
    return session;
  }
}
