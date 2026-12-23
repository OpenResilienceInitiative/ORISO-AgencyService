package de.caritas.cob.agencyservice.api.admin.service;

import de.caritas.cob.agencyservice.api.model.AgencyAdminResponseDTO;
import de.caritas.cob.agencyservice.api.model.AgencyStatusResponseDTO;
import de.caritas.cob.agencyservice.api.model.AgencyStatusResponseDTO.MissingLegalTextsEnum;
import de.caritas.cob.agencyservice.api.repository.agency.Agency;
import de.caritas.cob.agencyservice.api.service.TenantService;
import de.caritas.cob.agencyservice.api.service.legal.AgencyLegalPublicationGate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/** One availability composition for status commands and management lists/details. */
@Service
@Slf4j
@RequiredArgsConstructor
public class AgencyAvailabilityService {

  private final @NonNull TenantService tenantService;

  public AgencyStatusResponseDTO getAvailability(Agency agency) {
    return snapshot(agency, tenantActive(agency.getTenantId()));
  }

  /** Unknown results are also deduplicated, without an operational cache across requests. */
  public Map<Long, AgencyStatusResponseDTO> getAvailabilities(List<Agency> agencies) {
    Map<Long, Optional<Boolean>> tenantAvailability = new HashMap<>();
    Map<Long, AgencyStatusResponseDTO> result = new HashMap<>();
    for (Agency agency : agencies) {
      var parent = tenantAvailability.computeIfAbsent(agency.getTenantId(),
          id -> Optional.ofNullable(tenantActive(id)));
      result.put(agency.getId(), snapshot(agency, parent.orElse(null)));
    }
    return result;
  }

  private Boolean tenantActive(Long tenantId) {
    try {
      return !tenantService.isTenantInactive(tenantId);
    } catch (RestClientException | ResponseStatusException unavailableAuthority) {
      String status = unavailableAuthority instanceof ResponseStatusException remote
          ? Integer.toString(remote.getStatusCode().value()) : "unknown";
      log.warn("Tenant operational authority unavailable: class={}, status={}",
          unavailableAuthority.getClass().getSimpleName(), status);
      return null;
    }
  }

  public static AgencyStatusResponseDTO snapshot(Agency agency, Boolean tenantActive) {
    var restrictions = new ArrayList<String>();
    boolean ownActive = !agency.isOffline();
    if (agency.getDeleteDate() != null) {
      restrictions.add("deleted");
    }
    if (!ownActive) {
      restrictions.add("centre_paused");
    }
    if (Boolean.FALSE.equals(tenantActive)) {
      restrictions.add("tenant_inactive");
    }
    if (tenantActive == null) {
      restrictions.add("tenant_status_unknown");
    }
    // ORISO-Frontend#3068: hidden from help-seekers until the centre published its own legal texts.
    boolean legallyReleased = AgencyLegalPublicationGate.isReleased(agency);
    if (!legallyReleased) {
      restrictions.add(AgencyLegalPublicationGate.RESTRICTION);
    }
    Boolean active = agency.getDeleteDate() != null || !ownActive || !legallyReleased
        ? Boolean.FALSE : tenantActive;
    return new AgencyStatusResponseDTO().agencyId(agency.getId()).active(active)
        .ownActive(ownActive).tenantActive(tenantActive).restrictions(restrictions)
        .missingLegalTexts(AgencyLegalPublicationGate.missingTexts(agency).stream()
            .map(text -> MissingLegalTextsEnum.valueOf(text.name())).toList())
        .legallyBlockedTopicIds(AgencyLegalPublicationGate.blockedTopicIds(agency));
  }

  public static void enrich(AgencyAdminResponseDTO dto, AgencyStatusResponseDTO status) {
    dto.setActive(status.getActive());
    dto.setOwnActive(status.getOwnActive());
    dto.setTenantActive(status.getTenantActive());
    dto.setRestrictions(status.getRestrictions());
    dto.setMissingLegalTexts(status.getMissingLegalTexts().stream()
        .map(text -> AgencyAdminResponseDTO.MissingLegalTextsEnum.valueOf(text.name())).toList());
    dto.setLegallyBlockedTopicIds(status.getLegallyBlockedTopicIds());
  }
}
