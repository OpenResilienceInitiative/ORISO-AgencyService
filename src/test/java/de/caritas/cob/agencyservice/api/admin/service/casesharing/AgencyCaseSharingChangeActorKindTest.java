package de.caritas.cob.agencyservice.api.admin.service.casesharing;

import static de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChangeActorKind.PERSON;
import static de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChangeActorKind.SYSTEM;
import static de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChangeActorKind.UNKNOWN;
import static org.assertj.core.api.Assertions.assertThat;

import de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode;
import de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChange;
import de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChangeActorKind;
import de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChangeSource;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/**
 * ORISO-Admin#1368: who changed a row, so the Admin can say "Unbekannt" instead of blaming the
 * system for rows without a name.
 */
class AgencyCaseSharingChangeActorKindTest {

  private static final String TECHNICAL_SUBJECT = "technical-subject";

  @Test
  void storedKind_Should_Win() {
    assertThat(kind("id-1", "someone", SYSTEM)).isEqualTo(SYSTEM);
    assertThat(kind(null, null, PERSON)).isEqualTo(PERSON);
  }

  @Test
  void legacyRowOfAHuman_Should_BeAPerson() {
    assertThat(kind("id-1", "erika.admin@example.org", null)).isEqualTo(PERSON);
  }

  @Test
  void legacyRowOfATechnicalOrTaskAccount_Should_BeTheSystem() {
    assertThat(kind(TECHNICAL_SUBJECT, "backend-technical", null)).isEqualTo(SYSTEM);
    assertThat(kind("wizard-subject", "service:backend-config-wizard", null)).isEqualTo(SYSTEM);
  }

  @Test
  void legacyRowWithoutActor_Should_BeUnknown() {
    assertThat(kind(null, null, null)).isEqualTo(UNKNOWN);
    assertThat(kind(" ", null, null)).isEqualTo(UNKNOWN);
  }

  private static AgencyCaseSharingChangeActorKind kind(String userId, String legacyName,
      AgencyCaseSharingChangeActorKind stored) {
    var change = AgencyCaseSharingChange.builder()
        .agencyId(1L)
        .changedAt(LocalDateTime.now())
        .changedByUserId(userId)
        .changedByName(legacyName)
        .changedByKind(stored)
        .newModel(AgencyCaseSharingMode.NONE)
        .source(AgencyCaseSharingChangeSource.AGENCY_SETTINGS)
        .build();
    return AgencyCaseSharingChangeQueryService.actorKind(change, TECHNICAL_SUBJECT::equals);
  }
}
