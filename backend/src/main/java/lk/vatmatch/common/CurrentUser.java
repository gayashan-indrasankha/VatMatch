package lk.vatmatch.common;

/**
 * The signed-in person, as every package sees them. The shape is the schema User in docs/api.yaml.
 */
public record CurrentUser(String username, String displayName, Role role)
    implements java.io.Serializable {}
