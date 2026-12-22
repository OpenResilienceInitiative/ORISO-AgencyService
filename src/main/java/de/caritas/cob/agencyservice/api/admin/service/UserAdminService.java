package de.caritas.cob.agencyservice.api.admin.service;

import de.caritas.cob.agencyservice.api.service.TenantHeaderSupplier;
import de.caritas.cob.agencyservice.api.service.securityheader.SecurityHeaderSupplier;
import de.caritas.cob.agencyservice.config.apiclient.UserAdminServiceApiControllerFactory;
import de.caritas.cob.agencyservice.useradminservice.generated.ApiClient;
import de.caritas.cob.agencyservice.useradminservice.generated.web.AdminUserControllerApi;
import de.caritas.cob.agencyservice.useradminservice.generated.web.model.AgencyDeletionPreviewDTO;
import de.caritas.cob.agencyservice.useradminservice.generated.web.model.AgencyDeletionResultDTO;
import de.caritas.cob.agencyservice.useradminservice.generated.web.model.AdminAgencyResponseDTO;
import de.caritas.cob.agencyservice.useradminservice.generated.web.model.AgencyTypeDTO;
import de.caritas.cob.agencyservice.useradminservice.generated.web.model.AgencyTypeDTO.AgencyTypeEnum;
import de.caritas.cob.agencyservice.useradminservice.generated.web.model.ConsultantAdminResponseDTO;
import de.caritas.cob.agencyservice.useradminservice.generated.web.model.ConsultantFilter;
import de.caritas.cob.agencyservice.useradminservice.generated.web.model.Sort.FieldEnum;
import de.caritas.cob.agencyservice.useradminservice.generated.web.model.Sort.OrderEnum;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import de.caritas.cob.agencyservice.useradminservice.generated.web.model.Sort;
import de.caritas.cob.agencyservice.useradminservice.generated.web.model.AdminResponseDTO;

@Service
@RequiredArgsConstructor
public class UserAdminService {

  private final @NonNull UserAdminServiceApiControllerFactory userAdminServiceApiControllerFactory;
  private final @NonNull SecurityHeaderSupplier securityHeaderSupplier;
  private final @NonNull TenantHeaderSupplier tenantHeaderSupplier;

  /**
   * Change the assigned consultants of an agency when type of agency is changed from team-agency to
   * default and vice-versa.
   *
   * @param agencyId   the id of the agency
   * @param agencyType Type to decide if assigned consultants will be removed from team sessions or
   *                   tagged as team consultants
   */
  public void adaptRelatedConsultantsForChange(Long agencyId, String agencyType) {
    AdminUserControllerApi controllerApi = userAdminServiceApiControllerFactory.createControllerApi();
    addDefaultHeaders(controllerApi.getApiClient());
    controllerApi
        .changeAgencyType(agencyId,
            new AgencyTypeDTO()
                .agencyType(AgencyTypeEnum.fromValue(agencyType)));
  }

  /**
   * Has UserService stamp the agency's cases that have no case sharing model yet with the setting
   * that applies until this transaction commits (ORISO-UserService#1797). Throws, and so refuses
   * the change, when UserService cannot establish that setting.
   */
  public void stampCaseSharingBeforeSettingChange(Long agencyId) {
    var controllerApi = userAdminServiceApiControllerFactory.createControllerApi();
    addDefaultHeaders(controllerApi.getApiClient());
    controllerApi.stampCaseSharingBeforeSettingChange(agencyId);
  }

  /** What deleting the agency would delete in UserService, as the caller sees it (#1524). */
  public AgencyDeletionPreviewDTO getAgencyDeletionPreview(Long agencyId) {
    var controllerApi = userAdminServiceApiControllerFactory.createControllerApi();
    addDefaultHeaders(controllerApi.getApiClient());
    return controllerApi.getAgencyDeletionPreview(agencyId);
  }

  /**
   * Has UserService delete what belongs to an agency being deleted, as the deleting admin
   * (ORISO-Admin#1524). UserService skips what is already done, so this can be repeated.
   */
  public AgencyDeletionResultDTO markAgencyContentsForDeletion(Long agencyId) {
    var controllerApi = userAdminServiceApiControllerFactory.createControllerApi();
    addDefaultHeaders(controllerApi.getApiClient());
    return controllerApi.markAgencyContentsForDeletion(agencyId);
  }

  protected void addDefaultHeaders(ApiClient apiClient) {
    HttpHeaders headers = this.securityHeaderSupplier.getKeycloakAndCsrfHttpHeaders();
    tenantHeaderSupplier.addTenantHeader(headers);
    headers.forEach((key, value) -> apiClient.addDefaultHeader(key, value.iterator().next()));
  }

  public AdminResponseDTO getAdminUser(String userId) {
    var controllerApi = userAdminServiceApiControllerFactory.createControllerApi();
    addDefaultHeaders(controllerApi.getApiClient());
    return controllerApi.getAgencyAdmin(userId);
  }

  public List<Long> getAdminUserAgencyIds(String userId) {
    var controllerApi = userAdminServiceApiControllerFactory.createControllerApi();
    addDefaultHeaders(controllerApi.getApiClient());
    return controllerApi.getAdminAgencies(userId);
  }



  /**
   * Returns a list of {@link ConsultantAdminResponseDTO} for the provided agency ID.
   *
   * @param agencyId    agency ID
   * @param currentPage Number of page where to start in the query
   * @param perPage     Number of items which are being returned per page
   * @return list of {@link ConsultantAdminResponseDTO}
   */
  public List<ConsultantAdminResponseDTO> getConsultantsOfAgency(Long agencyId, int currentPage,
      int perPage) {
    var controllerApi = userAdminServiceApiControllerFactory.createControllerApi();
    addDefaultHeaders(controllerApi.getApiClient());
    
    // Use the correct endpoint: /useradmin/agencies/{agencyId}/consultants
    // instead of /useradmin/consultants which requires sort parameter
    return controllerApi
        .getAgencyConsultants(String.valueOf(agencyId))
        .getEmbedded();
  }
}
