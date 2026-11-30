package dev.techlabs.staffplatform.identity.data;

/** Existing backend JSON contract. This DTO alone never authorizes a feature. */
public final class Session {
  public String accessToken, expiresAt;
  public User user;
  public static final class User {
    public String id, username, role;
    public boolean enabled;
    public Long version;
  }
}
