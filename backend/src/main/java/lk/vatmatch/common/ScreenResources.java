package lk.vatmatch.common;

import java.io.IOException;
import java.util.List;
import org.springframework.boot.autoconfigure.web.WebProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

/**
 * Serves the built screens. An address that is neither a file nor below /api gets the page itself,
 * so a reload or a bookmark of a screen works. An address below /api never does, and ends as a 404
 * problem.
 */
@Configuration
class ScreenResources implements WebMvcConfigurer {

  /** Paths that belong to the server, so a missing one is an error and not a screen. */
  private static final List<String> SERVER_PREFIXES =
      List.of("api/", "actuator/", "v3/", "swagger-ui/", "error/");

  private final WebProperties.Resources resources;

  ScreenResources(WebProperties webProperties) {
    this.resources = webProperties.getResources();
  }

  @Override
  public void addResourceHandlers(ResourceHandlerRegistry registry) {
    registry
        .addResourceHandler("/**")
        .addResourceLocations(resources.getStaticLocations())
        .resourceChain(true)
        .addResolver(new PageForScreens());
  }

  static boolean isScreenAddress(String path) {
    String name = path.substring(path.lastIndexOf('/') + 1);
    return !name.contains(".")
        && SERVER_PREFIXES.stream().noneMatch(path::startsWith)
        && !path.equals("api")
        && !path.equals("actuator");
  }

  private static class PageForScreens extends PathResourceResolver {
    @Override
    protected Resource getResource(String resourcePath, Resource location) throws IOException {
      Resource found = super.getResource(resourcePath, location);
      if (found != null || !isScreenAddress(resourcePath)) {
        return found;
      }
      Resource page = location.createRelative("index.html");
      return page.isReadable() ? page : null;
    }
  }
}
