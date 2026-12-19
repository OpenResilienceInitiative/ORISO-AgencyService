package de.caritas.cob.agencyservice.api.admin.validation.validators.model;

import de.caritas.cob.agencyservice.api.model.DataProtectionDTO;
import de.caritas.cob.agencyservice.api.model.DemographicsDTO;
import java.util.List;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;
import de.caritas.cob.agencyservice.api.admin.validation.AgencyValidator;

/**
 * Validation dto for {@link AgencyValidator}.
 */
@Builder
@Getter
@Setter
public class ValidateAgencyDTO {

  private Long id;
  private String postcode;
  private Integer consultingType;
  private Boolean offline;
  private Long tenantId;
  private DemographicsDTO demographicsDTO;

  private DataProtectionDTO dataProtectionDTO;

  /** Topic ids the request assigns; {@code null} keeps the stored topics. */
  private List<Long> topicIds;

}
