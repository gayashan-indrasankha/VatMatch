package lk.vatmatch.review;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.sql.DataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;

/**
 * Remembers each SQL statement that the application prepares, in order. Tests use it to count
 * statements and to see which one came first. It wraps the data source, so it sees the real calls.
 * What it costs to know who is asking is left out: the statements of the session and the read of
 * the account come with every signed-in request, whatever it asks for.
 */
@TestConfiguration
public class StatementLog implements BeanPostProcessor {

  private final List<String> statements = new CopyOnWriteArrayList<>();

  private volatile java.util.function.Consumer<String> beforeEach;

  /**
   * Runs once, just before the next statement whose text the callback accepts. A test uses it to
   * let a second connection change data in the middle of one request.
   */
  void beforeNext(java.util.function.Predicate<String> which, Runnable action) {
    beforeEach =
        sql -> {
          if (which.test(sql)) {
            beforeEach = null;
            action.run();
          }
        };
  }

  /** The whole statement, so that no other read of app_user is ever left out. */
  private static final String ACCOUNT_OF_THE_SESSION =
      "SELECT id, auth_version, username, display_name, role, password_hash,"
          + " email IS NOT NULL AND NOT demo AS own FROM app_user"
          + " WHERE state = 'ACTIVE' AND id = ?";

  private static boolean signIn(String sql) {
    return sql.contains("SPRING_SESSION") || sql.equals(ACCOUNT_OF_THE_SESSION);
  }

  private void seen(String sql) {
    if (signIn(sql)) {
      return;
    }
    var callback = beforeEach;
    if (callback != null) {
      callback.accept(sql);
    }
    statements.add(sql);
  }

  public List<String> statements() {
    return statements;
  }

  public void clear() {
    beforeEach = null;
    statements.clear();
  }

  @Override
  public Object postProcessAfterInitialization(Object bean, String name) {
    if (!(bean instanceof DataSource source)) {
      return bean;
    }
    return Proxy.newProxyInstance(
        DataSource.class.getClassLoader(),
        new Class<?>[] {DataSource.class},
        (proxy, method, args) -> {
          Object result = invoke(source, method, args);
          if (result instanceof Connection connection) {
            return Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[] {Connection.class},
                (p, m, a) -> {
                  if (m.getName().equals("prepareStatement")) {
                    seen((String) a[0]);
                  }
                  Object made = invoke(connection, m, a);
                  if (m.getName().equals("createStatement") && made instanceof Statement plain) {
                    return Proxy.newProxyInstance(
                        Statement.class.getClassLoader(),
                        new Class<?>[] {Statement.class},
                        (q, call, b) -> {
                          if (call.getName().startsWith("execute")
                              && b != null
                              && b[0] instanceof String sql) {
                            seen(sql);
                          }
                          return invoke(plain, call, b);
                        });
                  }
                  return made;
                });
          }
          return result;
        });
  }

  private static Object invoke(Object target, java.lang.reflect.Method method, Object[] args)
      throws Throwable {
    try {
      return method.invoke(target, args);
    } catch (java.lang.reflect.InvocationTargetException e) {
      throw e.getCause();
    }
  }
}
