package de.caritas.cob.agencyservice.api.admin.validation.validators;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import de.caritas.cob.agencyservice.api.admin.service.UserAdminService;
import de.caritas.cob.agencyservice.api.admin.validation.validators.annotation.UpdateAgencyValidator;
import de.caritas.cob.agencyservice.api.admin.validation.validators.model.ValidateAgencyDTO;
import de.caritas.cob.agencyservice.api.exception.httpresponses.AgencyAccessDeniedException;
import de.caritas.cob.agencyservice.api.util.AuthenticatedUser;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
@UpdateAgencyValidator
@Slf4j
public class AgencyUpdatePermissionValidator implements ConcreteAgencyValidator {

  @Autowired
  AuthenticatedUser authenticatedUser;

  @Autowired
  UserAdminService userAdminService;

  public void validate(ValidateAgencyDTO validateAgencyDto) {
    if (authenticatedUser.hasRestrictedAgencyPriviliges()) {
      var userId = authenticatedUser.requireUserId();
      var adminAgencyIds = userAdminService.getAdminUserAgencyIds(userId);
      if (!adminAgencyIds.contains(validateAgencyDto.getId())) {
        log.warn("Admin user with id does not have permission to this agency: {}", userId,
            validateAgencyDto.getId());
        throw new AgencyAccessDeniedException();
      }
    }
  }
}
