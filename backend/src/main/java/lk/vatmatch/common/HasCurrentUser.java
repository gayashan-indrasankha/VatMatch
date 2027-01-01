package lk.vatmatch.common;

/**
 * Implemented by what the package security puts into the security context. It lets {@link SignedIn}
 * read the user without common or any other package knowing the security classes.
 */
public interface HasCurrentUser {
  CurrentUser currentUser();
}
