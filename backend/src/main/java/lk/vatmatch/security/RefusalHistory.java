package lk.vatmatch.security;

import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lk.vatmatch.history.Action;
import lk.vatmatch.history.History;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * docs/security.md "Who may do what": an approval or an upload that the role refuses is history,
 * with the user's name. Other refused requests are not, and neither is a missing CSRF token, which
 * says nothing about the person.
 */
@Component
class RefusalHistory {

  private static final Logger log = LoggerFactory.getLogger(RefusalHistory.class);
  private static final Pattern PURCHASES = Pattern.compile("/api/months/(\\d{4}-\\d{2})/purchases");

  private final History history;

  RefusalHistory(History history) {
    this.history = history;
  }

  void write(HttpServletRequest request) {
    if (!"POST".equals(request.getMethod())) {
      return;
    }
    String path = request.getRequestURI();
    Map<String, Object> details = new LinkedHashMap<>();
    details.put("code", "WRONG_ROLE");
    Action action;
    if (path.equals("/api/approvals")) {
      action = Action.APPROVAL_REFUSED;
    } else if (path.equals("/api/supplier-documents")) {
      action = Action.IMPORT_REFUSED;
    } else {
      Matcher purchases = PURCHASES.matcher(path);
      if (!purchases.matches()) {
        return;
      }
      action = Action.IMPORT_REFUSED;
      details.put("month", purchases.group(1));
    }
    try {
      history.recordRefusal(action, details);
    } catch (RuntimeException e) {
      // The answer is still 403. A lost event is logged and must not turn it into a 500.
      log.error("The history event of a refused request could not be saved", e);
    }
  }
}
