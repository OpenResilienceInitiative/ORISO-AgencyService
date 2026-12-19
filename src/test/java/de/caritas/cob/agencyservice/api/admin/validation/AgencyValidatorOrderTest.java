package de.caritas.cob.agencyservice.api.admin.validation;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import de.caritas.cob.agencyservice.api.admin.service.UserAdminService;
import de.caritas.cob.agencyservice.api.admin.validation.validators.AgencyOfflineStatusValidator;
import de.caritas.cob.agencyservice.api.admin.validation.validators.AgencyTenantValidator;
import de.caritas.cob.agencyservice.api.admin.validation.validators.ConcreteAgencyValidator;
import de.caritas.cob.agencyservice.api.manager.consultingtype.ConsultingTypeManager;
import de.caritas.cob.agencyservice.api.model.UpdateAgencyDTO;
import de.caritas.cob.agencyservice.api.repository.agency.Agency;
import de.caritas.cob.agencyservice.api.repository.agency.AgencyRepository;
import de.caritas.cob.agencyservice.api.repository.agencypostcoderange.AgencyPostcodeRangeRepository;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopicRepository;
import de.caritas.cob.agencyservice.api.util.AuthenticatedUser;
import de.caritas.cob.agencyservice.consultingtypeservice.generated.web.model.ExtendedConsultingTypeResponseDTO;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;
import org.springframework.security.access.AccessDeniedException;

/** A foreign admin learns that access is denied, not what the agency is missing. */
class AgencyValidatorOrderTest {

  @Test
  void accessChecksRunBeforeTheOfflineStatusCheck() throws Exception {
    var agencyRepository = mock(AgencyRepository.class);
    var agency = Agency.builder().id(5L).name("Foreign").tenantId(1L).consultingTypeId(1)
        .offline(true).build();
    when(agencyRepository.findById(5L)).thenReturn(Optional.of(agency));

    var topics = mock(AgencyTopicRepository.class);
    when(topics.findAllByAgencyId(5L)).thenReturn(List.of());
    var postcodes = mock(AgencyPostcodeRangeRepository.class);
    when(postcodes.countAllByAgencyId(5L)).thenReturn(1L);
    var consultingTypes = mock(ConsultingTypeManager.class);
    when(consultingTypes.getConsultingTypeSettings(anyInt()))
        .thenReturn(new ExtendedConsultingTypeResponseDTO().id(1));
    var users = mock(UserAdminService.class);
    when(users.getConsultantsOfAgency(anyLong(), anyInt(), anyInt())).thenReturn(List.of());
    var offline = new AgencyOfflineStatusValidator(agencyRepository, postcodes, users,
        consultingTypes, topics);

    var foreignAdmin = mock(AuthenticatedUser.class);
    when(foreignAdmin.getTenantId()).thenReturn(2L);
    var tenant = new AgencyTenantValidator(foreignAdmin);

    // registration order puts the offline check first
    Map<String, ConcreteAgencyValidator> beans = new LinkedHashMap<>();
    beans.put("agencyOfflineStatusValidator", offline);
    beans.put("agencyTenantValidator", tenant);
    var context = mock(ApplicationContext.class);
    when(context.getBeansOfType(ConcreteAgencyValidator.class)).thenReturn(beans);

    var validator = new AgencyValidator(context, agencyRepository);

    assertThrows(AccessDeniedException.class,
        () -> validator.validate(5L, new UpdateAgencyDTO().offline(false)));
  }
}
