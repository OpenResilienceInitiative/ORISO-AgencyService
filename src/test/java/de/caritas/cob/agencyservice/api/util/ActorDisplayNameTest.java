package de.caritas.cob.agencyservice.api.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** ORISO-Admin#1368: an audit log shows a person's name, never a login or e-mail address. */
class ActorDisplayNameTest {

  private static final String USERNAME = "erika.admin";

  @Test
  void fullName_Should_BeUsed() {
    assertThat(name(Map.of("name", "Erika Musterfrau"))).isEqualTo("Erika Musterfrau");
  }

  @Test
  void givenAndFamilyName_Should_BeJoined() {
    assertThat(name(Map.of("given_name", "Erika", "family_name", "Musterfrau")))
        .isEqualTo("Erika Musterfrau");
    assertThat(name(Map.of("family_name", "Musterfrau"))).isEqualTo("Musterfrau");
  }

  @Test
  void eachNamePart_Should_BeCheckedAgainstLoginsBeforeJoining() {
    // given_name holds the login, family_name a real name: the login must not slip through.
    assertThat(name(Map.of("given_name", "erika.admin", "family_name", "Musterfrau")))
        .isEqualTo("Musterfrau");
    assertThat(name(Map.of("given_name", "Erika", "family_name", "e.mf",
        "email", "e.mf@example.org"))).isEqualTo("Erika");
  }

  @Test
  void candidateContainingALoginOrTheEmailLocalPart_Should_BeRejected() {
    assertThat(name(Map.of("name", "Erika (erika.admin)"))).isNull();
    assertThat(name(Map.of("name", "Erika e.mf", "email", "e.mf@example.org"))).isNull();
    assertThat(name(Map.of("name", "e.mf", "email", "e.mf@example.org"))).isNull();
  }

  @Test
  void plainFirstNameLogin_Should_NotHideARealName() {
    // A login without separators or digits ("erika") is a name, not an account handle.
    var claims = Map.<String, Object>of("name", "Erika Musterfrau", "username", "erika");
    assertThat(ActorDisplayName.fromClaims(claims, "erika")).isEqualTo("Erika Musterfrau");
    assertThat(ActorDisplayName.fromClaims(Map.of("name", "Erika"), "erika")).isNull();
  }

  @Test
  void loginsAndAddresses_Should_BeRejected() {
    assertThat(name(Map.of("name", "erika@example.org"))).isNull();
    assertThat(name(Map.of("name", "Erika.Admin"))).isNull();
    assertThat(name(Map.of("name", "erika_at_example.org"))).isNull();
    assertThat(name(Map.of("name", "enc.JBSWY3DP"))).isNull();
  }

  @Test
  void invisibleAndControlCharacters_Should_BeStripped() {
    assertThat(name(Map.of("name", "Eri​ka‮ Muster\u0007frau"))).isEqualTo(
        "Erika Musterfrau");
    assertThat(name(Map.of("name", "Erika   Musterfrau\t"))).isEqualTo(
        "Erika Musterfrau");
  }

  @Test
  void charactersOutsideTheBasicPlane_Should_BeDropped() {
    // utf8mb3 columns cannot hold 4-byte characters; the audit row must never fail the save.
    assertThat(name(Map.of("name", "Erika 😀 Musterfrau 𝔄"))).isEqualTo(
        "Erika Musterfrau");
  }

  @Test
  void blankOrInvisibleOnly_Should_BeNull() {
    assertThat(name(Map.of("name", "    "))).isNull();
    assertThat(name(Map.of("name", "​​"))).isNull();
    assertThat(name(Map.of("name", "😀"))).isNull();
    assertThat(name(new HashMap<>())).isNull();
    assertThat(ActorDisplayName.fromClaims(null, USERNAME)).isNull();
  }

  private static String name(Map<String, Object> claims) {
    var all = new HashMap<String, Object>(claims);
    all.putIfAbsent("username", USERNAME);
    return ActorDisplayName.fromClaims(all, USERNAME);
  }
}
