package de.caritas.cob.agencyservice.api.repository.casesharingchange;

import de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * The effective case sharing model a centre was last seen with (ORISO-UserService#2056). The log
 * compares against it to notice a change that came from the Träger or platform, which never
 * touches the centre itself. Stored as the {@link AgencyCaseSharingMode} wire value.
 */
@Entity
@Table(name = "agency_case_sharing_state")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AgencyCaseSharingState {

  @Id
  @Column(name = "agency_id", updatable = false, nullable = false)
  private Long agencyId;

  @Column(name = "model", nullable = false, length = 32)
  private String model;

  /** UTC. */
  @Column(name = "update_date", nullable = false)
  private LocalDateTime updateDate;

  public AgencyCaseSharingState(Long agencyId, AgencyCaseSharingMode model) {
    this.agencyId = agencyId;
    this.model = model.getValue();
    this.updateDate = LocalDateTime.now(ZoneOffset.UTC);
  }

  /** Null if the stored value is not a model this version knows; the centre then counts as new. */
  public AgencyCaseSharingMode getMode() {
    try {
      return AgencyCaseSharingMode.fromValue(model);
    } catch (IllegalArgumentException unknown) {
      return null;
    }
  }

  void seenWith(AgencyCaseSharingMode model) {
    this.model = model.getValue();
    this.updateDate = LocalDateTime.now(ZoneOffset.UTC);
  }
}
