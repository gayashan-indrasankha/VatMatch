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
 */
@TestConfiguration
class StatementLog implements BeanPostProcessor {

  private final List<String> statements = new CopyOnWriteArrayList<>();

  List<String> statements() {
    return statements;
  }

  void clear() {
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
                    statements.add((String) a[0]);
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
                            statements.add(sql);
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
