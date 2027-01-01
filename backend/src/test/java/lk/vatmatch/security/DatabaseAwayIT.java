package lk.vatmatch.security;

import static org.assertj.core.api.SoftAssertions.assertSoftly;

import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import lk.vatmatch.DatabaseTestBase;
import lk.vatmatch.VatMatchApplication;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * A person is signed in and the database goes away. What needs no database still answers, and the
 * rest says so in the error format (T18). The application has its own database here, which the test
 * closes, and a small page in place of the built screens.
 */
@Tag("T18")
class DatabaseAwayIT extends DatabaseTestBase {

  private static ConfigurableApplicationContext application;
  private static Connections connections;
  private static Http http;
  private static Http.Who preparer;

  @BeforeAll
  static void signInAndTakeTheDatabaseAway() throws Exception {
    Path screens = screens();
    String database = "away_" + System.nanoTime();
    admin("CREATE DATABASE " + database);
    application =
        new SpringApplicationBuilder(VatMatchApplication.class, Connections.class)
            .web(WebApplicationType.SERVLET)
            .run(
                "--vatmatch.demo=false",
                "--vatmatch.company.tin=" + COMPANY_TIN,
                "--vatmatch.company.name=Made Up Traders",
                "--vatmatch.preparer.hash=" + hash(PREPARER_PASSWORD),
                "--vatmatch.approver.hash=" + hash(APPROVER_PASSWORD),
                "--spring.datasource.url="
                    + "jdbc:postgresql://%s:%d/%s"
                        .formatted(POSTGRES.getHost(), POSTGRES.getMappedPort(5432), database),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword(),
                // How long one request waits before it gives up. The default is 30 seconds.
                "--spring.datasource.hikari.connection-timeout=1000",
                "--spring.web.resources.static-locations=file:" + screens + "/",
                "--server.port=0",
                "--spring.main.banner-mode=off");
    connections = application.getBean(Connections.class);
    http =
        new Http(
            application.getEnvironment().getRequiredProperty("local.server.port", Integer.class));
    preparer = http.signIn("preparer", PREPARER_PASSWORD);

    admin("ALTER DATABASE " + database + " WITH ALLOW_CONNECTIONS false");
    admin(
        "SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '%s'"
            .formatted(database));
    connections.pool.getHikariPoolMXBean().softEvictConnections();
  }

  @AfterAll
  static void stop() {
    application.close();
  }

  @Test
  void answersThePageItsFilesInfoAndHealthWithoutAskingForAConnection() throws Exception {
    connections.asked.set(0);

    for (String path : new String[] {"/", "/assets/app.js", "/api/info", "/actuator/health"}) {
      HttpResponse<String> answer = get(path);

      assertSoftly(softly -> {
        softly.assertThat(answer.statusCode()).as(path).isEqualTo(200);
        softly.assertThat(connections.asked.getAndSet(0)).as(path + " connections").isZero();
      });
    }
  }

  @Test
  void answersWhatNeedsTheDatabaseInTheErrorFormatAfterOneWait() throws Exception {
    for (String path : new String[] {"/api/me", "/api/months"}) {
      connections.asked.set(0);

      HttpResponse<String> answer = get(path);

      assertSoftly(softly -> {
        softly.assertThat(answer.statusCode()).as(path).isEqualTo(500);
        softly
            .assertThat(answer.headers().firstValue("Content-Type").orElse(""))
            .as(path)
            .startsWith("application/problem+json");
        softly.assertThat(answer.body()).as(path).contains("\"code\":\"UNEXPECTED_ERROR\"");
        softly.assertThat(connections.asked.get()).as(path + " connections").isEqualTo(1);
      });
    }
  }

  /** With the cookies of the person who was signed in, as their browser sends them. */
  private static HttpResponse<String> get(String path) throws Exception {
    return http.send("GET", path, preparer.cookies(), null, null, null);
  }

  private static Path screens() throws IOException {
    Path screens = Files.createTempDirectory("vatmatch-screens");
    Files.writeString(screens.resolve("index.html"), "<html><title>the page</title>");
    Files.createDirectories(screens.resolve("assets"));
    Files.writeString(screens.resolve("assets/app.js"), "console.log('app');");
    return screens;
  }

  private static String hash(String password) {
    return new BCryptPasswordEncoder().encode(password);
  }

  private static void admin(String sql) throws Exception {
    try (var connection =
            DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        var statement = connection.createStatement()) {
      statement.execute(sql);
    }
  }

  /** Counts how often the application asks its pool for a connection. */
  static class Connections implements BeanPostProcessor {

    final AtomicInteger asked = new AtomicInteger();
    HikariDataSource pool;

    @Override
    public Object postProcessAfterInitialization(Object bean, String name) {
      if (!(bean instanceof HikariDataSource source)) {
        return bean;
      }
      pool = source;
      // AutoCloseable, so that the context still closes the pool.
      return Proxy.newProxyInstance(
          DataSource.class.getClassLoader(),
          new Class<?>[] {DataSource.class, AutoCloseable.class},
          (proxy, method, args) -> {
            if (method.getName().equals("getConnection")) {
              asked.incrementAndGet();
            }
            try {
              return method.invoke(source, args);
            } catch (InvocationTargetException e) {
              throw e.getCause();
            }
          });
    }
  }
}
