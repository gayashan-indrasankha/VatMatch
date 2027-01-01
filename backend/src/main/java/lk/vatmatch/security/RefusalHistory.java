package lk.vatmatch.security;

import jakarta.servlet.http.HttpServletRequest;
import java.util.regex.Pattern;
import lk.vatmatch.common.LoggedErrors;
import lk.vatmatch.history.Action;
import lk.vatmatch.history.EventLimit;
import lk.vatmatch.history.History;
import lk.vatmatch.history.HistoryDetails;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;

/**
 * docs/security.md "Who may do what": an approval or an upload that the role refuses is history,
 * with the user's name. Other refused requests are not, and neither is a missing CSRF token, which
 * says nothing about the person.
 *
 * <p>The requests are recognised with the same kind of matcher as the rules in {@link
 * SecurityConfiguration}, which compare the decoded path. The raw address would miss
 * /api/approval%73, which the rule refuses as well.
 */
@Component
class RefusalHistory {

  private static final Logger log = LoggerFactory.getLogger(RefusalHistory.class);
  private static final Pattern MONTH = Pattern.compile("\\d{4}-(0[1-9]|1[0-2])");

  private final History history;
  private final EventLimit limit;
  private final RequestMatcher approvals = post("/api/approvals");
  private final RequestMatcher documents = post("/api/supplier-documents");
  private final RequestMatcher purchases = post("/api/months/{month}/purchases");

  RefusalHistory(History history, EventLimit limit) {
    this.history = history;
    this.limit = limit;
  }

  private static RequestMatcher post(String pattern) {
    return PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, pattern);
  }

  /**
   * @throws lk.vatmatch.common.DemoFullException at the limit of the demo: no event is written
   */
  void write(HttpServletRequest request) {
    Action action;
    String month = null;
    if (approvals.matches(request)) {
      action = Action.APPROVAL_REFUSED;
    } else if (documents.matches(request)) {
      action = Action.IMPORT_REFUSED;
    } else {
      RequestMatcher.MatchResult result = purchases.matcher(request);
      if (!result.isMatch()) {
        return;
      }
      action = Action.IMPORT_REFUSED;
      // The event is written either way. A month that is not one is left out, not stored.
      String candidate = result.getVariables().get("month");
      if (candidate != null && MONTH.matcher(candidate).matches()) {
        month = candidate;
      }
    }
    limit.requireRoomForRefusal();
    try {
      history.recordRefusal(action, HistoryDetails.refusal("WRONG_ROLE", month));
    } catch (RuntimeException e) {
      // The answer is still 403. A lost event is logged and must not turn it into a 500.
      log.error(
          "The history event of a refused request could not be saved",
          LoggedErrors.withoutMessages(e));
    }
  }
}
