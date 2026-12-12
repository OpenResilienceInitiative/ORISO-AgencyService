package de.caritas.cob.agencyservice.api.repository.agencymatchingcriteria;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "agency_matching_criteria")
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class AgencyMatchingCriteria {

  @Id
  @Column(name = "agency_id", updatable = false, nullable = false)
  private Long agencyId;

  @Column(name = "criteria", nullable = false, columnDefinition = "text")
  private String criteria;

  @Column(name = "update_date", nullable = false)
  private LocalDateTime updateDate;
}
