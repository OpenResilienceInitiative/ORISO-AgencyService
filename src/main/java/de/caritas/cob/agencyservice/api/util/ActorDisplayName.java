package de.caritas.cob.agencyservice.api.util;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * The display name of a human actor for audit logs (ORISO-Admin#1368), read from the Keycloak
 * {@code profile} scope claims: {@code name}, else {@code given_name} + {@code family_name}.
 *
 * <p>Logs must never show a login or an e-mail address. A candidate is therefore dropped (null)
 * if it equals one of the caller's logins ({@code username}, {@code preferred_username}, {@code
 * email}, case-insensitive), contains {@code @} or the encoded {@code _at_}, or is an encoded
 * username ({@code enc.}). There is deliberately no fallback to the login: no name means null.
 */
public final class ActorDisplayName {

  static final String CLAIM_NAME = "name";
  static final String CLAIM_GIVEN_NAME = "given_name";
  static final String CLAIM_FAMILY_NAME = "family_name";

  private ActorDisplayName() {}

  /**
   * @param claims the token claims
   * @param username the decoded login of the caller, may be null
   * @return the display name, or null if none is known or it looks like a login
   */
  public static String fromClaims(Map<String, Object> claims, String username) {
    if (claims == null) {
      return null;
    }
    var logins = Stream.of(username, string(claims, "username"),
            string(claims, "preferred_username"), string(claims, "email"))
        .filter(Objects::nonNull)
        .map(login -> login.trim().toLowerCase(Locale.ROOT))
        .toList();
    var fullName = acceptable(normalize(string(claims, CLAIM_NAME)), logins);
    if (fullName != null) {
      return fullName;
    }
    var joined = Stream.of(string(claims, CLAIM_GIVEN_NAME), string(claims, CLAIM_FAMILY_NAME))
        .map(ActorDisplayName::normalize)
        .filter(Objects::nonNull)
        .reduce((given, family) -> given + " " + family)
        .orElse(null);
    return acceptable(joined, logins);
  }

  private static String acceptable(String candidate, List<String> logins) {
    if (candidate == null) {
      return null;
    }
    var lower = candidate.toLowerCase(Locale.ROOT);
    if (lower.contains("@") || lower.contains("_at_") || lower.startsWith("enc.")
        || logins.contains(lower)) {
      return null;
    }
    return candidate;
  }

  private static String normalize(String value) {
    if (value == null) {
      return null;
    }
    var cleaned = value.replaceAll("\\p{Cntrl}", " ").trim().replaceAll("\\s+", " ");
    return cleaned.isEmpty() ? null : cleaned;
  }

  private static String string(Map<String, Object> claims, String claim) {
    var value = claims.get(claim);
    return value == null ? null : value.toString();
  }
}
