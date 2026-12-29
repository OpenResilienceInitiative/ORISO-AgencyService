package de.caritas.cob.agencyservice.api.repository.casesharingchange;

import static org.assertj.core.api.Assertions.assertThat;

import de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode;
import de.caritas.cob.agencyservice.api.repository.agency.Agency;
import de.caritas.cob.agencyservice.api.repository.agency.AgencyRepository;
import de.caritas.cob.agencyservice.api.repository.agency.DataProtectionResponsibleEntity;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.boot.liquibase.autoconfigure.LiquibaseAutoConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringExtension;

/** ORISO-UserService#2056: what the parent rule job reads and remembers. */
@TestPropertySource(properties = {"spring.profiles.active=testing"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY)
@ExtendWith(SpringExtension.class)
@DataJpaTest(excludeAutoConfiguration = LiquibaseAutoConfiguration.class)
class AgencyCaseSharingStateRepositoryTest {

  @Autowired private TestEntityManager em;
  @Autowired private AgencyCaseSharingStateRepository states;
  @Autowired private AgencyRepository agencyRepository;

  @Test
  void remember_Should_InsertOnceAndThenOverwriteTheCentresRow() {
    states.remember(7L, AgencyCaseSharingMode.CASE_HANDOVER);
    em.flush();
    em.clear();

    states.remember(7L, AgencyCaseSharingMode.TEAM_COUNSELLING);
    em.flush();
    em.clear();

    assertThat(states.findAll()).filteredOn(state -> state.getAgencyId().equals(7L)).hasSize(1);
    assertThat(states.findLockedById(7L).orElseThrow().getMode())
        .isEqualTo(AgencyCaseSharingMode.TEAM_COUNSELLING);
  }

  @Test
  void getMode_Should_BeNull_When_TheStoredValueIsNoKnownModel() {
    em.getEntityManager()
        .createNativeQuery(
            "insert into agency_case_sharing_state (agency_id, model, update_date)"
                + " values (8, 'RETIRED_MODEL', CURRENT_TIMESTAMP)")
        .executeUpdate();

    assertThat(states.findLockedById(8L).orElseThrow().getMode()).isNull();
  }

  @Test
  void findCaseSharingInputs_Should_ReturnWhatTheModelIsResolvedFrom_WithoutDeletedCentres() {
    final var deleted = persistAgency("deleted", null, false, LocalDateTime.now());
    final var kept = persistAgency("kept", "{\"caseSharingMode\":\"NONE\"}", true, null);
    em.clear();

    // Other tests of the shared test database may have left centres behind.
    var inputs = agencyRepository.findCaseSharingInputs();
    var mine = inputs.stream().filter(input -> kept.getId().equals(input.getId())).toList();

    assertThat(inputs).noneMatch(input -> deleted.getId().equals(input.getId()));
    assertThat(mine).hasSize(1);
    assertThat(mine.get(0).getTenantId()).isEqualTo(3L);
    assertThat(mine.get(0).getSettings()).isEqualTo("{\"caseSharingMode\":\"NONE\"}");
    assertThat(mine.get(0).isTeamAgency()).isTrue();
  }

  private Agency persistAgency(
      String name, String settings, boolean teamAgency, LocalDateTime deleteDate) {
    var now = LocalDateTime.now();
    return em.persistFlushFind(
        Agency.builder()
            .name(name)
            .tenantId(3L)
            .consultingTypeId(1)
            .settings(settings)
            .teamAgency(teamAgency)
            .deleteDate(deleteDate)
            .dataProtectionResponsibleEntity(DataProtectionResponsibleEntity.AGENCY_RESPONSIBLE)
            .dataProtectionOfficerContactData("officer")
            .dataProtectionAlternativeContactData("alternative")
            .dataProtectionAgencyResponsibleContactData("agency")
            .createDate(now)
            .updateDate(now)
            .build());
  }
}
