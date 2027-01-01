package lk.vatmatch.security;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.ConversionService;
import org.springframework.core.convert.support.GenericConversionService;
import org.springframework.core.serializer.support.SerializingConverter;

/**
 * How Spring Session writes a value to the database and reads it back (T15). A session holds the id
 * and the version of an account, so only those two types can be read. Java serialisation would
 * otherwise build any object that somebody with access to the session tables puts there, and
 * building some objects runs code.
 */
@Configuration
class SessionValues {

  /** Number is the parent of both. Everything that is not named is refused before it is built. */
  private static final ObjectInputFilter ONLY_THESE =
      ObjectInputFilter.Config.createFilter(
          "maxarray=0;java.lang.Long;java.lang.Integer;java.lang.Number;!*");

  /** Spring Session takes the bean of this name for every value of a session. */
  @Bean
  ConversionService springSessionConversionService() {
    var conversions = new GenericConversionService();
    conversions.addConverter(Object.class, byte[].class, new SerializingConverter());
    conversions.addConverter(byte[].class, Object.class, SessionValues::read);
    return conversions;
  }

  private static Object read(byte[] bytes) {
    try (var in = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
      in.setObjectInputFilter(ONLY_THESE);
      Object value = in.readObject();
      // A text is read without asking the filter, so the type is checked here as well.
      if (value instanceof Long || value instanceof Integer) {
        return value;
      }
      throw new IllegalStateException("A session holds a value of another type.");
    } catch (IOException | ClassNotFoundException e) {
      throw new IllegalStateException("A session holds a value that cannot be read.", e);
    }
  }
}
