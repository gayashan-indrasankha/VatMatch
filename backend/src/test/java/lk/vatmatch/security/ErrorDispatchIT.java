package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import lk.vatmatch.DatabaseTestBase;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * An error that is raised after Spring is done, as a 413 for an upload is, is forwarded by the
 * container to /error with the method of the original request. The access rules run again for that
 * forward, and it must keep its status. Real server: MockMvc does not forward.
 *
 * <p>Known limit: the rules match the forward by the original path (here an authenticated one), so
 * this test also passes when the ERROR rule in SecurityConfiguration is removed. It does fail when
 * a rule refuses /error itself, which is what it guards against.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"vatmatch.demo=false", "vatmatch.test.fail-with-413=true"})
@Import(ErrorDispatchIT.Fails.class)
class ErrorDispatchIT extends DatabaseTestBase {

  /** Stands in for an upload endpoint of a later task. Only exists in this test. */
  @Hidden
  @RestController
  @ConditionalOnProperty("vatmatch.test.fail-with-413")
  static class Fails {
    @PostMapping("/api/demo/reset")
    void fail(HttpServletResponse response) throws IOException {
      response.sendError(413);
    }
  }

  @LocalServerPort int port;

  private HttpResponse<String> send(
      String method, String path, String cookies, String token, String body) throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Content-Type", "application/json");
    if (!cookies.isEmpty()) {
      request.header("Cookie", cookies);
    }
    if (token != null) {
      request.header("X-XSRF-TOKEN", token);
    }
    request.method(
        method,
        body == null
            ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(body));
    return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private static String value(HttpResponse<?> response, String name) {
    String cookie =
        response.headers().allValues("Set-Cookie").stream()
            .filter(c -> c.startsWith(name + "=") && !c.startsWith(name + "=;"))
            .findFirst()
            .orElseThrow();
    return cookie.substring(cookie.indexOf('=') + 1, cookie.indexOf(';'));
  }

  @Test
  @Tag("R17")
  void keepsTheStatusOfAnErrorThatAPostRaisedAfterSpringWasDone() throws Exception {
    String token = value(send("GET", "/api/info", "", null, null), "XSRF-TOKEN");
    String xsrf = "XSRF-TOKEN=" + token;
    HttpResponse<String> login =
        send(
            "POST",
            "/api/login",
            xsrf,
            token,
            "{\"username\":\"preparer\",\"password\":\"" + PREPARER_PASSWORD + "\"}");
    String session = value(login, "JSESSIONID");
    String fresh = value(login, "XSRF-TOKEN");

    HttpResponse<String> answer =
        send(
            "POST",
            "/api/demo/reset",
            "XSRF-TOKEN=" + fresh + "; JSESSIONID=" + session,
            fresh,
            "{}");

    assertThat(answer.statusCode()).isEqualTo(413);
    assertThat(answer.headers().firstValue("Content-Type").orElse(""))
        .startsWith("application/problem+json");
    assertThat(answer.body()).contains("\"code\":\"TOO_LARGE\"");
    assertThat(answer.headers().firstValue("X-Content-Type-Options")).contains("nosniff");
  }
}
