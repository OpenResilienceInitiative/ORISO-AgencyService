package de.caritas.cob.agencyservice.api.service.matching;

import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.caritas.cob.agencyservice.api.exception.httpresponses.InternalServerErrorException;
import de.caritas.cob.agencyservice.api.model.AgencyMatchingCriteriaDTO;
import de.caritas.cob.agencyservice.api.service.LogService;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public final class AgencyMatchingCriteriaCodec {

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
      .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
      .setSerializationInclusion(Include.NON_EMPTY);

  private AgencyMatchingCriteriaCodec() {
  }

  public static String toJson(AgencyMatchingCriteriaDTO criteria) {
    try {
      return OBJECT_MAPPER.writeValueAsString(criteria);
    } catch (JsonProcessingException e) {
      throw new InternalServerErrorException(LogService::logInternalServerError,
          "Matching criteria could not be serialised");
    }
  }

  /** An unreadable stored value reads as empty instead of failing the whole search. */
  public static Optional<AgencyMatchingCriteriaDTO> fromJson(Long agencyId, String json) {
    if (json == null || json.isBlank()) {
      return Optional.empty();
    }
    try {
      return Optional.ofNullable(OBJECT_MAPPER.readValue(json, AgencyMatchingCriteriaDTO.class));
    } catch (JsonProcessingException | IllegalArgumentException e) {
      log.warn("Stored matching criteria of agency {} are unreadable", agencyId);
      return Optional.empty();
    }
  }
}
