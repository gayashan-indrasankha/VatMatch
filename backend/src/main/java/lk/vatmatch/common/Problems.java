package lk.vatmatch.common;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * The one error format: RFC 9457 with a code from docs/api.yaml. Controllers get it from {@link
 * ApiExceptionHandler}. This class is for the filters, which run before any controller and so must
 * write the body themselves.
 */
@Component
public class Problems {

  private final JsonMapper json;

  Problems(JsonMapper json) {
    this.json = json;
  }

  /** The sentence for a status that the application answers without a sentence of its own. */
  public static String sentenceFor(HttpStatusCode status) {
    int value = status.value();
    if (value == 400) {
      return "The request is not valid. Check what you sent and try again.";
    }
    if (value == 401) {
      return "You are not signed in, or your session has ended. Sign in and try again.";
    }
    if (value == 403) {
      return "Your role may not do this.";
    }
    if (value == 404) {
      return "There is nothing at this address.";
    }
    if (value == 405 || value == 406 || value == 415) {
      return "This address does not take a request like this one.";
    }
    if (value == 413) {
      return "The upload is larger than 20 MB.";
    }
    return "Something went wrong on the server. Try again later.";
  }

  /** The code of docs/api.yaml that fits a status, for the statuses that Spring chooses itself. */
  public static String codeFor(HttpStatusCode status) {
    int value = status.value();
    return switch (value) {
      case 401 -> "NOT_SIGNED_IN";
      case 403 -> "WRONG_ROLE";
      case 404 -> "NOT_FOUND";
      case 413 -> "TOO_LARGE";
      case 503 -> "BUSY";
      default -> status.is4xxClientError() ? "INVALID_REQUEST" : "UNEXPECTED_ERROR";
    };
  }

  public static ProblemDetail of(HttpStatusCode status, String code, String detail) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setProperty("code", code);
    return problem;
  }

  public void write(HttpServletResponse response, HttpStatus status, String code, String detail)
      throws IOException {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("type", "about:blank");
    body.put("title", status.getReasonPhrase());
    body.put("status", status.value());
    body.put("detail", detail);
    body.put("code", code);
    response.setStatus(status.value());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    response.setCharacterEncoding("UTF-8");
    response.getWriter().write(json.writeValueAsString(body));
  }
}
