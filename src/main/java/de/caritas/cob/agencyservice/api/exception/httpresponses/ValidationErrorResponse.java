package de.caritas.cob.agencyservice.api.exception.httpresponses;

import java.util.Locale;
import org.springframework.context.i18n.LocaleContextHolder;

/** Stable field-level validation contract for Admin clients. */
public record ValidationErrorResponse(
    String field, HttpStatusExceptionReason reason, String message) {

  /** Builds a response without exposing submitted field values. */
  public static ValidationErrorResponse from(HttpStatusExceptionReason reason) {
    return new ValidationErrorResponse(fieldFor(reason), reason, messageFor(reason));
  }

  /** Builds a response for a validation exception, honouring a request-specific field. */
  public static ValidationErrorResponse from(CustomValidationHttpStatusException exception) {
    var reason = exception.getHttpStatusExceptionReason();
    var field = exception.getField() != null ? exception.getField() : fieldFor(reason);
    return new ValidationErrorResponse(field, reason, messageFor(reason));
  }

  private static String fieldFor(HttpStatusExceptionReason reason) {
    return switch (reason) {
      case INVALID_POSTCODE -> "postcode";
      case INVALID_CONSULTING_TYPE -> "consultingType";
      case INVALID_DEMOGRAPHICS_EMPTY_GENDERS,
          INVALID_DEMOGRAPHICS_EMPTY_AGE_FROM,
          INVALID_DEMOGRAPHICS_NULL_OBJECT -> "demographics";
      case TENANT_INACTIVE, AGENCY_DELETED -> "active";
      case INVALID_OFFLINE_STATUS,
          AGENCY_CONTAINS_CONSULTANTS,
          AGENCY_CONTAINS_NO_CONSULTANTS,
          AGENCY_CONTAINS_NO_TOPICS,
          AGENCY_LEGAL_TEXTS_MISSING -> "offline";
      case DATA_PROTECTION_OFFICER_IS_EMPTY,
          DATA_PROTECTION_RESPONSIBLE_IS_EMPTY,
          DATA_PROTECTION_ALTERNATIVE_RESPONSIBLE_IS_EMPTY,
          DATA_PROTECTION_DTO_IS_NULL -> "dataProtection";
      case LEGAL_DRAFT_REVISION_CONFLICT, LEGAL_PROPOSAL_CONFLICT -> "revision";
      case ONE_TOPIC_PER_AGENCY -> "topicIds";
      default -> "agency";
    };
  }

  private static boolean isGerman() {
    return Locale.GERMAN.getLanguage().equals(LocaleContextHolder.getLocale().getLanguage());
  }

  private static String messageFor(HttpStatusExceptionReason reason) {
    return switch (reason) {
      case DATA_PROTECTION_OFFICER_IS_EMPTY ->
          "A data protection officer contact is required.";
      case DATA_PROTECTION_RESPONSIBLE_IS_EMPTY ->
          "An agency data protection contact is required.";
      case DATA_PROTECTION_ALTERNATIVE_RESPONSIBLE_IS_EMPTY ->
          "An alternative data protection representative contact is required.";
      case DATA_PROTECTION_DTO_IS_NULL -> "Data protection details are required.";
      case INVALID_POSTCODE -> "The postcode is invalid.";
      case INVALID_CONSULTING_TYPE -> "The consulting type is invalid.";
      case INVALID_DEMOGRAPHICS_EMPTY_GENDERS -> "At least one gender is required.";
      case INVALID_DEMOGRAPHICS_EMPTY_AGE_FROM -> "The minimum age is required.";
      case INVALID_DEMOGRAPHICS_NULL_OBJECT -> "Demographic details are required.";
      case INVALID_OFFLINE_STATUS -> "The offline status is invalid.";
      case TENANT_INACTIVE -> "The centre cannot be activated while its Träger is inactive.";
      case AGENCY_DELETED -> "A deleted centre cannot be activated.";
      case AGENCY_CONTAINS_CONSULTANTS -> "The agency still contains consultants.";
      case AGENCY_CONTAINS_NO_CONSULTANTS -> "The agency contains no consultants.";
      case AGENCY_CONTAINS_NO_TOPICS -> "An active counselling centre needs at least one topic.";
      case AGENCY_LEGAL_TEXTS_MISSING -> isGerman()
          ? "Diese Beratungsstelle ist wegen einer rechtlichen Umstellung beim Datenschutz gesperrt."
              + " Sie kann erst online gehen, wenn sie ihre eigene Datenschutzerklärung, ihr"
              + " Impressum und ihren Einwilligungstext veröffentlicht hat."
          : "This counselling centre is blocked because of a legal and data protection reset. It can"
              + " only go online once it has published its own privacy policy, imprint and consent"
              + " text.";
      case AGENCY_IS_ALREADY_TEAM_AGENCY -> "The agency is already a team agency.";
      case AGENCY_IS_ALREADY_DEFAULT_AGENCY -> "The agency is already a default agency.";
      case AGENCY_ACCESS_DENIED -> "Access to the agency is denied.";
      case AGENCY_ID_NOT_AVAILABLE -> "The agency ID is not available.";
      case LEGAL_DRAFT_REVISION_CONFLICT ->
          "The legal draft changed or was recreated; reload it before saving again.";
      case ONE_TOPIC_PER_AGENCY ->
          "This platform allows only one topic per agency; the agency cannot gain another topic.";
      case SETTINGS_UNAVAILABLE ->
          "The platform settings cannot be read right now; try again in a moment.";
      case LEGAL_PROPOSAL_CONFLICT ->
          "The legal template offer changed, was already decided, or the request key was reused.";
    };
  }
}
