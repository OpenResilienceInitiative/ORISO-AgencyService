package de.caritas.cob.agencyservice.api.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The display name of a human actor for audit logs (ORISO-Admin#1368), read from the Keycloak
 * {@code profile} scope claims: {@code name}, else {@code given_name} + {@code family_name}.
 *
 * <p>Logs must never show a login or an e-mail address. The logins are {@code username}, {@code
 * preferred_username}, {@code email} and the e-mail's local part. A candidate (the full name, or
 * each name part before they are joined) is dropped if it
 *
 * <ul>
 *   <li>equals a login (case-insensitive),
 *   <li>contains a login that looks like an account handle (has {@code . _ - @} or a digit; a
 *       plain first-name login such as {@code erika} would otherwise hide every real name),
 *   <li>contains {@code @} or the encoded {@code _at_}, or is an encoded username ({@code enc.}).
 * </ul>
 *
 * <p>Normalisation: control and format characters (e.g. U+200B, U+202E) are removed, characters
 * outside the Basic Multilingual Plane (emoji) are dropped because a utf8mb3 column cannot hold
 * them, any run of whitespace or separators becomes one space, and the result is stripped. There
 * is deliberately no fallback to the login: no acceptable name means null.
 */
public final class ActorDisplayName {

  static final String CLAIM_NAME = "name";
  static final String CLAIM_GIVEN_NAME = "given_name";
  static final String CLAIM_FAMILY_NAME = "family_name";

  private static final Pattern INVISIBLE = Pattern.compile("[\\p{Cc}\\p{Cf}]");
  private static final Pattern SPACES = Pattern.compile("[\\p{Z}\\s]+");
  private static final Pattern HANDLE = Pattern.compile("[._\\-@\\d]");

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
    var logins = logins(claims, username);
    var fullName = acceptable(normalize(string(claims, CLAIM_NAME)), logins);
    if (fullName != null) {
      return fullName;
    }
    return Stream.of(string(claims, CLAIM_GIVEN_NAME), string(claims, CLAIM_FAMILY_NAME))
        .map(part -> acceptable(normalize(part), logins))
        .filter(Objects::nonNull)
        .reduce((given, family) -> given + " " + family)
        .orElse(null);
  }

  private static List<String> logins(Map<String, Object> claims, String username) {
    var email = string(claims, "email");
    List<String> logins = new ArrayList<>();
    Stream.of(username, string(claims, "username"), string(claims, "preferred_username"), email)
        .filter(Objects::nonNull)
        .forEach(logins::add);
    if (email != null && email.indexOf('@') > 0) {
      logins.add(email.substring(0, email.indexOf('@')));
    }
    return logins.stream()
        .map(login -> login.strip().toLowerCase(Locale.ROOT))
        .filter(login -> !login.isEmpty())
        .distinct()
        .toList();
  }

  private static String acceptable(String candidate, List<String> logins) {
    if (candidate == null) {
      return null;
    }
    var lower = candidate.toLowerCase(Locale.ROOT);
    if (lower.contains("@") || lower.contains("_at_") || lower.startsWith("enc.")) {
      return null;
    }
    for (var login : logins) {
      if (lower.equals(login) || (HANDLE.matcher(login).find() && lower.contains(login))) {
        return null;
      }
    }
    return candidate;
  }

  static String normalize(String value) {
    if (value == null) {
      return null;
    }
    var bmpOnly = new StringBuilder(value.length());
    value.codePoints()
        .filter(Character::isBmpCodePoint)
        .filter(codePoint -> !Character.isSurrogate((char) codePoint))
        .forEach(bmpOnly::appendCodePoint);
    // Whitespace controls (tab, newline) separate words; other invisible characters vanish.
    var spaced = SPACES.matcher(bmpOnly).replaceAll(" ");
    var visible = INVISIBLE.matcher(spaced).replaceAll("");
    var cleaned = SPACES.matcher(visible).replaceAll(" ").strip();
    return cleaned.isEmpty() ? null : cleaned;
  }

  private static String string(Map<String, Object> claims, String claim) {
    var value = claims.get(claim);
    return value == null ? null : value.toString();
  }
}
