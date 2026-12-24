package lk.vatmatch.imports;

import java.util.concurrent.Semaphore;
import lk.vatmatch.common.BusyException;
import org.springframework.stereotype.Component;

/**
 * At most two uploads are read and saved at the same time (T8). A third does not wait: it gets 503
 * at once, so a crowd of uploads cannot fill the memory or the connections.
 */
@Component
public class UploadGate {

  static final int PLACES = 2;
  private static final int RETRY_AFTER_SECONDS = 10;

  private final Semaphore places = new Semaphore(PLACES);

  /** Takes a place or throws {@link BusyException}. Use it in try-with-resources. */
  public Place enter() {
    if (!places.tryAcquire()) {
      throw new BusyException(RETRY_AFTER_SECONDS);
    }
    return new Place(places);
  }

  public static final class Place implements AutoCloseable {
    private final Semaphore places;
    private boolean open = true;

    private Place(Semaphore places) {
      this.places = places;
    }

    @Override
    public void close() {
      if (open) {
        open = false;
        places.release();
      }
    }
  }
}
