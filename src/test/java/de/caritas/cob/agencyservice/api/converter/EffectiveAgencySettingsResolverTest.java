package de.caritas.cob.agencyservice.api.converter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.caritas.cob.agencyservice.api.exception.httpresponses.HttpStatusExceptionReason;
import de.caritas.cob.agencyservice.api.exception.httpresponses.ServiceUnavailableException;
import de.caritas.cob.agencyservice.api.model.Settings;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.BooleanPermissionPolicy;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.PermissionPolicyMode;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatus;

/**
 * Truth tables for the effective feature flags served on the public agency response
 * (ORISO-AgencyService#293, ADR-013): a Beratungsstelle may only restrict what its Träger allows,
 * uniformly for every flag both levels share.
 */
class EffectiveAgencySettingsResolverTest {

  @ParameterizedTest
  @CsvSource(value = {
      "ENFORCED,true,null,true,true", "ENFORCED,true,true,true,true", "ENFORCED,true,false,true,true",
      "ENFORCED,false,null,false,true", "ENFORCED,false,true,false,true", "ENFORCED,false,false,false,true",
      "SUGGESTED,true,null,true,true", "SUGGESTED,true,true,true,false", "SUGGESTED,true,false,false,false",
      "SUGGESTED,false,null,false,true", "SUGGESTED,false,true,true,false", "SUGGESTED,false,false,false,false"
  }, nullValues = "null")
  void canonicalPolicies_shouldRespectRequirementsAndOverrideableRecommendations(
      PermissionPolicyMode mode, boolean parent, Boolean own, boolean expected, boolean inherited) throws Exception {
    var settings = new Settings();
    var fields = new java.util.TreeSet<>(EXPECTED_COMMON_FLAGS);
    // Dev #349 preserves a restrict-only direct-link cap; its separate full matrix is below.
    fields.removeAll(Set.of("featureDirectInviteChatEnabled", "featureDirectInviteAudioEnabled",
        "featureDirectInviteVideoEnabled"));
    var parents = new java.util.LinkedHashMap<String, BooleanPermissionPolicy>();
    for (String field : fields) {
      String suffix = Character.toUpperCase(field.charAt(0)) + field.substring(1);
      Settings.class.getMethod("set" + suffix, Boolean.class).invoke(settings, own);
      parents.put(field, new BooleanPermissionPolicy().value(parent).mode(mode));
    }
    var served = newTraeger().featureMultipleSupervisorsEnabled(parent);
    var resolved = EffectiveAgencySettingsResolver.resolvePolicies(settings, served, parents);
    assertThat(resolved.keySet()).containsAll(fields);
    for (String field : fields) {
      var value = resolved.get(field);
      if ("featureMultipleSupervisorsEnabled".equals(field)) {
        assertThat(value.getValue()).isEqualTo(parent && Boolean.TRUE.equals(own));
        assertThat(value.getMode().getValue()).isEqualTo(parent ? "SUGGESTED" : "ENFORCED");
        assertThat(value.getInherited()).isEqualTo(!parent || own == null);
        continue;
      }
      assertThat(value.getValue()).as(field).isEqualTo(expected);
      assertThat(value.getMode().getValue()).as(field).isEqualTo(mode.getValue());
      assertThat(value.getInherited()).as(field).isEqualTo(inherited);
    }
    EffectiveAgencySettingsResolver.applyTo(settings, served, parents);
    for (String field : fields) {
      String suffix = Character.toUpperCase(field.charAt(0)) + field.substring(1);
      assertThat(Settings.class.getMethod("get" + suffix).invoke(settings)).as(field)
          .isEqualTo("featureMultipleSupervisorsEnabled".equals(field)
              ? parent && Boolean.TRUE.equals(own) : expected);
    }
  }

  @Test
  void recommendationCannotReplaceExplicitTenantConsent() {
    var field = "featureMultipleSupervisorsEnabled";
    var policies = Map.of(field, policy(true, "SUGGESTED"));
    for (Boolean consent : new Boolean[]{null, false, true}) {
      var agency = new Settings().featureMultipleSupervisorsEnabled(true);
      var tenant = newTraeger().featureMultipleSupervisorsEnabled(consent);
      EffectiveAgencySettingsResolver.applyTo(agency, tenant, policies);
      assertThat(agency.getFeatureMultipleSupervisorsEnabled()).isEqualTo(Boolean.TRUE.equals(consent));
      assertThat(agency.getPermissionPolicies().get(field).getValue()).isEqualTo(Boolean.TRUE.equals(consent));
    }
  }

  @Test
  void canonicalSplitFormatPolicy_shouldNotBeReplacedByTheLegacyFamilyMaster() {
    var settings = new Settings().featureGroupChatV2Enabled(false).featureInternalGroupChatEnabled(true);
    var parents = Map.of(
        "featureGroupChatV2Enabled", new BooleanPermissionPolicy().value(false).mode(PermissionPolicyMode.ENFORCED),
        "featureInternalGroupChatEnabled", new BooleanPermissionPolicy().value(true).mode(PermissionPolicyMode.SUGGESTED));
    EffectiveAgencySettingsResolver.applyTo(settings, null, parents);
    assertThat(settings.getFeatureGroupChatV2Enabled()).isFalse();
    assertThat(settings.getFeatureInternalGroupChatEnabled()).isTrue();
  }

  @Test
  void canonicalMissingSplitFormats_shouldInheritTheParentGroupPolicyOnlyAsTransitionFallback() {
    var settings = new Settings().featureInternalGroupChatEnabled(true);
    var policies = Map.of("featureGroupChatV2Enabled",
        new BooleanPermissionPolicy().value(false).mode(PermissionPolicyMode.ENFORCED));
    var resolved = EffectiveAgencySettingsResolver.resolvePolicies(settings, policies);
    assertThat(resolved.get("featureInternalGroupChatEnabled").getValue()).isFalse();
    assertThat(resolved.get("featureSelfHelpGroupsEnabled").getMode().getValue()).isEqualTo("ENFORCED");
  }

  @ParameterizedTest
  @CsvSource({"SUGGESTED,true", "SUGGESTED,false", "ENFORCED,true", "ENFORCED,false"})
  void tenantOwnedPolicies_shouldIgnoreDormantAgencyOverrides(PermissionPolicyMode mode, boolean value) {
    var settings = new de.caritas.cob.agencyservice.api.admin.service.agency.AgencySettingsService()
        .toSettings("{\"featureDisplayNameEditable\":false,\"featureAskerEmailEnabled\":false,\"caseHandoverEnabled\":false,\"featureAskerEmailCollectionAgencyCounsellingEnabled\":false,\"featureDisplayNameEditableAgencyCounsellingEnabled\":false,\"featureDisplayNameEditableLiveChatEnabled\":false,\"featureDisplayNameEditableSelfHelpEnabled\":false,\"featureAskerEmailCollectionSelfHelpEnabled\":false}");
    var parent = new BooleanPermissionPolicy().value(value).mode(mode);
    var resolved = EffectiveAgencySettingsResolver.resolvePolicies(settings,
        Map.of("featureDisplayNameEditable", parent, "featureAskerEmailEnabled", parent,
            "caseHandoverEnabled", parent,
            "featureAskerEmailCollectionAgencyCounsellingEnabled", parent,
            "featureDisplayNameEditableAgencyCounsellingEnabled", parent,
            "featureDisplayNameEditableLiveChatEnabled", parent,
            "featureDisplayNameEditableSelfHelpEnabled", parent,
            "featureAskerEmailCollectionSelfHelpEnabled", parent));
    assertThat(resolved).containsKeys("featureAskerEmailCollectionAgencyCounsellingEnabled",
        "featureAskerEmailCollectionSelfHelpEnabled",
        "featureDisplayNameEditableAgencyCounsellingEnabled",
        "featureDisplayNameEditableLiveChatEnabled",
        "featureDisplayNameEditableSelfHelpEnabled");
    resolved.values().forEach(policy -> {
      assertThat(policy.getValue()).isEqualTo(value);
      assertThat(policy.getMode().getValue()).isEqualTo(mode.getValue());
      assertThat(policy.getInherited()).isTrue();
    });
  }

  private static final String NULL = "null";

  private static final Class<?> TRAEGER_SETTINGS =
      de.caritas.cob.agencyservice.tenantservice.generated.web.model.Settings.class;

  /**
   * The permission registry: every boolean flag present in both the Träger (TenantService) and
   * the agency Settings schema, minus {@link #NOT_CASCADED}. Mirrors the TenantService {@code
   * PermissionFeature} names. Adding a shared flag to either contract must be a conscious
   * decision here as well.
   */
  private static final Set<String> EXPECTED_COMMON_FLAGS =
      Set.of(
          "featureAnonymousChatEnabled", "featureAudioCallsAnonymousChatsEnabled",
          "featureAudioCallsEnabled", "featureAudioCallsGroupChatsEnabled",
          "featureAudioCallsOneOnOneChatsEnabled", "featureAudioCallsSupervisionChatsEnabled",
          "featureCallsEnabled", "featureDirectInviteAudioEnabled",
          "featureDirectInviteChatEnabled", "featureDirectInviteVideoEnabled",
          "featureGroupChatV2Enabled", "featureInternalGroupChatEnabled",
          "featureMediaAiScanAnonymousChatsEnabled", "featureMediaAiScanEnabled",
          "featureMediaAiScanGroupChatsEnabled", "featureMediaAiScanOneOnOneChatsEnabled",
          "featureMediaAiScanSupervisionChatsEnabled",
          "featureMediaInlineDisplayAnonymousChatsEnabled", "featureMediaInlineDisplayEnabled",
          "featureMediaInlineDisplayGroupChatsEnabled",
          "featureMediaInlineDisplayOneOnOneChatsEnabled",
          "featureMediaInlineDisplaySupervisionChatsEnabled",
          "featureMediaUploadAnonymousChatsEnabled", "featureMediaUploadEnabled",
          "featureMediaUploadGroupChatsEnabled", "featureMediaUploadOneOnOneChatsEnabled",
          "featureMediaUploadSupervisionChatsEnabled", "featureSelfHelpGroupsEnabled",
          "featureSupervisionAnonymousChatsEnabled", "featureSupervisionEnabled",
          "featureSupervisionOneOnOneChatsEnabled", "featureThreadsAnonymousChatsEnabled",
          "featureThreadsEnabled", "featureThreadsGroupChatsEnabled",
          "featureThreadsOneOnOneEnabled", "featureThreadsSupervisionChatsEnabled",
          "featureVideoCallsAnonymousChatsEnabled", "featureVideoCallsEnabled",
          "featureVideoCallsGroupChatsEnabled", "featureVideoCallsOneOnOneChatsEnabled",
          "featureVideoCallsSupervisionChatsEnabled", "featureVoiceMessagesAnonymousChatsEnabled",
          "featureVoiceMessagesEnabled", "featureVoiceMessagesGroupChatsEnabled",
          "featureVoiceMessagesOneOnOneChatsEnabled",
          "featureVoiceMessagesSupervisionChatsEnabled",
          // ORISO-Frontend#2491: team chat on an open enquiry, governed like supervision.
          "featureTeamDiscussionEnabled", "featureVideoCallsTeamDiscussionsEnabled",
          "featureAudioCallsTeamDiscussionsEnabled", "featureVoiceMessagesTeamDiscussionsEnabled",
          "featureThreadsTeamDiscussionsEnabled", "featureMediaUploadTeamDiscussionsEnabled",
          "featureMediaInlineDisplayTeamDiscussionsEnabled",
          "featureMediaAiScanTeamDiscussionsEnabled", "featureTeamDiscussionAfterAcceptEnabled", "featureMultipleSupervisorsEnabled");

  /**
   * Shared flags deliberately not cascaded: the eight operational tenant-level flags (served as
   * stored, {@code null} stays {@code null}) and the two flags with a schema default of
   * {@code false} on both models.
   */
  private static final Set<String> NOT_CASCADED =
      Set.of(
          "featureStatisticsEnabled",
          "featureTopicsEnabled",
          "topicsInRegistrationEnabled",
          "featureDemographicsEnabled",
          "featureAppointmentsEnabled",
          "featureToolsEnabled",
          "featureCentralDataProtectionTemplateEnabled",
          "featureSystemNotificationEmailsEnabled",
          "showAskerProfile",
          "isVideoCallAllowed");

  // Registry coverage: every common flag is resolved, nothing more, nothing less.

  @Test
  void registry_should_coverEveryFlagSharedByTraegerAndAgencySettings() {
    Set<String> discovered = new TreeSet<>();
    for (Method method : Settings.class.getMethods()) {
      if (method.getName().startsWith("get")
          && method.getParameterCount() == 0
          && method.getReturnType() == Boolean.class
          && hasBooleanGetter(TRAEGER_SETTINGS, method.getName())) {
        String suffix = method.getName().substring(3);
        discovered.add(Character.toLowerCase(suffix.charAt(0)) + suffix.substring(1));
      }
    }
    discovered.removeAll(NOT_CASCADED);

    assertThat(EffectiveAgencySettingsResolver.flagNames())
        .containsExactlyInAnyOrderElementsOf(discovered)
        .containsExactlyInAnyOrderElementsOf(EXPECTED_COMMON_FLAGS)
        .doesNotContainAnyElementsOf(NOT_CASCADED);
  }

  @Test
  void registry_should_matchTheResolversOwnExclusionList() {
    assertThat(EffectiveAgencySettingsResolver.NOT_CASCADED)
        .containsExactlyInAnyOrderElementsOf(NOT_CASCADED);
  }

  @Test
  void applyTo_should_leaveExcludedFlagsAsTheAgencyStoresThem() {
    // Träger off must NOT win and unset must NOT inherit for excluded flags.
    for (String flag : NOT_CASCADED) {
      var traegerOff = newTraeger();
      var agencyOn = new Settings();
      set(traegerOff, flag, false);
      set(agencyOn, flag, true);
      EffectiveAgencySettingsResolver.applyTo(agencyOn, traegerOff);
      assertThat(get(agencyOn, flag)).as("%s: served as stored", flag).isTrue();

      var traegerOn = newTraeger();
      var agencyUnset = new Settings();
      set(traegerOn, flag, true);
      set(agencyUnset, flag, null);
      EffectiveAgencySettingsResolver.applyTo(agencyUnset, traegerOn);
      assertThat(get(agencyUnset, flag)).as("%s: null stays null", flag).isNull();
    }
  }

  @Test
  void applyTo_should_applyTheCascadeToEveryRegisteredFlag() {
    for (String flag : EffectiveAgencySettingsResolver.flagNames()) {
      var traegerOff = newTraeger();
      var agencyOn = new Settings();
      set(traegerOff, flag, false);
      set(agencyOn, flag, true);
      EffectiveAgencySettingsResolver.applyTo(agencyOn, traegerOff);
      assertThat(get(agencyOn, flag)).as("%s: Träger off must win", flag).isFalse();

      var traegerOn = newTraeger();
      var agencyUnset = new Settings();
      set(traegerOn, flag, true);
      EffectiveAgencySettingsResolver.applyTo(agencyUnset, traegerOn);
      assertThat(get(agencyUnset, flag)).as("%s: agency unset", flag)
          .isEqualTo(!"featureMultipleSupervisorsEnabled".equals(flag));
    }
  }

  // ---------------------------------------------------------------------------------------------
  // Full truth table: flag x Träger (on/off/unset) x agency (on/off/unset).
  // Each level carries only the tested flag; every other flag on that level is unset.
  // ---------------------------------------------------------------------------------------------

  @ParameterizedTest(name = "{0}: Träger={1}, agency={2} -> {3}")
  @CsvSource({
    "featureGroupChatV2Enabled, true, true, true",
    "featureGroupChatV2Enabled, true, false, false",
    "featureGroupChatV2Enabled, true, null, true",
    "featureGroupChatV2Enabled, false, true, false",
    "featureGroupChatV2Enabled, false, false, false",
    "featureGroupChatV2Enabled, false, null, false",
    "featureGroupChatV2Enabled, null, true, true",
    "featureGroupChatV2Enabled, null, false, false",
    "featureGroupChatV2Enabled, null, null, null",
    "featureInternalGroupChatEnabled, true, true, true",
    "featureInternalGroupChatEnabled, true, false, false",
    "featureInternalGroupChatEnabled, true, null, true",
    "featureInternalGroupChatEnabled, false, true, false",
    "featureInternalGroupChatEnabled, false, false, false",
    "featureInternalGroupChatEnabled, false, null, false",
    "featureInternalGroupChatEnabled, null, true, true",
    "featureInternalGroupChatEnabled, null, false, false",
    "featureInternalGroupChatEnabled, null, null, null",
    "featureSelfHelpGroupsEnabled, true, true, true",
    "featureSelfHelpGroupsEnabled, true, false, false",
    "featureSelfHelpGroupsEnabled, true, null, true",
    "featureSelfHelpGroupsEnabled, false, true, false",
    "featureSelfHelpGroupsEnabled, false, false, false",
    "featureSelfHelpGroupsEnabled, false, null, false",
    "featureSelfHelpGroupsEnabled, null, true, true",
    "featureSelfHelpGroupsEnabled, null, false, false",
    "featureSelfHelpGroupsEnabled, null, null, null",
    "featureCallsEnabled, true, true, true",
    "featureCallsEnabled, true, false, false",
    "featureCallsEnabled, true, null, true",
    "featureCallsEnabled, false, true, false",
    "featureCallsEnabled, false, false, false",
    "featureCallsEnabled, false, null, false",
    "featureCallsEnabled, null, true, true",
    "featureCallsEnabled, null, false, false",
    "featureCallsEnabled, null, null, null",
    "featureVideoCallsGroupChatsEnabled, true, true, true",
    "featureVideoCallsGroupChatsEnabled, true, false, false",
    "featureVideoCallsGroupChatsEnabled, true, null, true",
    "featureVideoCallsGroupChatsEnabled, false, true, false",
    "featureVideoCallsGroupChatsEnabled, false, false, false",
    "featureVideoCallsGroupChatsEnabled, false, null, false",
    "featureVideoCallsGroupChatsEnabled, null, true, true",
    "featureVideoCallsGroupChatsEnabled, null, false, false",
    "featureVideoCallsGroupChatsEnabled, null, null, null",
    "featureSupervisionOneOnOneChatsEnabled, true, true, true",
    "featureSupervisionOneOnOneChatsEnabled, true, false, false",
    "featureSupervisionOneOnOneChatsEnabled, true, null, true",
    "featureSupervisionOneOnOneChatsEnabled, false, true, false",
    "featureSupervisionOneOnOneChatsEnabled, false, false, false",
    "featureSupervisionOneOnOneChatsEnabled, false, null, false",
    "featureSupervisionOneOnOneChatsEnabled, null, true, true",
    "featureSupervisionOneOnOneChatsEnabled, null, false, false",
    "featureSupervisionOneOnOneChatsEnabled, null, null, null",
    "featureMediaAiScanSupervisionChatsEnabled, true, true, true",
    "featureMediaAiScanSupervisionChatsEnabled, true, false, false",
    "featureMediaAiScanSupervisionChatsEnabled, true, null, true",
    "featureMediaAiScanSupervisionChatsEnabled, false, true, false",
    "featureMediaAiScanSupervisionChatsEnabled, false, false, false",
    "featureMediaAiScanSupervisionChatsEnabled, false, null, false",
    "featureMediaAiScanSupervisionChatsEnabled, null, true, true",
    "featureMediaAiScanSupervisionChatsEnabled, null, false, false",
    "featureMediaAiScanSupervisionChatsEnabled, null, null, null",
    "featureTeamDiscussionEnabled, true, true, true",
    "featureTeamDiscussionEnabled, true, false, false",
    "featureTeamDiscussionEnabled, true, null, true",
    "featureTeamDiscussionEnabled, false, true, false",
    "featureTeamDiscussionEnabled, false, false, false",
    "featureTeamDiscussionEnabled, false, null, false",
    "featureTeamDiscussionEnabled, null, true, true",
    "featureTeamDiscussionEnabled, null, false, false",
    "featureTeamDiscussionEnabled, null, null, null",
    "featureMediaAiScanTeamDiscussionsEnabled, true, true, true",
    "featureMediaAiScanTeamDiscussionsEnabled, true, false, false",
    "featureMediaAiScanTeamDiscussionsEnabled, true, null, true",
    "featureMediaAiScanTeamDiscussionsEnabled, false, true, false",
    "featureMediaAiScanTeamDiscussionsEnabled, false, false, false",
    "featureMediaAiScanTeamDiscussionsEnabled, false, null, false",
    "featureMediaAiScanTeamDiscussionsEnabled, null, true, true",
    "featureMediaAiScanTeamDiscussionsEnabled, null, false, false",
    "featureMediaAiScanTeamDiscussionsEnabled, null, null, null",
    "featureMultipleSupervisorsEnabled, true, true, true",
    "featureMultipleSupervisorsEnabled, true, false, false",
    "featureMultipleSupervisorsEnabled, true, null, false",
    "featureMultipleSupervisorsEnabled, false, true, false",
    "featureMultipleSupervisorsEnabled, false, false, false",
    "featureMultipleSupervisorsEnabled, false, null, false",
    "featureMultipleSupervisorsEnabled, null, true, false",
    "featureMultipleSupervisorsEnabled, null, false, false",
    "featureMultipleSupervisorsEnabled, null, null, false",
    "featureTeamDiscussionAfterAcceptEnabled, true, true, true",
    "featureTeamDiscussionAfterAcceptEnabled, true, false, false",
    "featureTeamDiscussionAfterAcceptEnabled, true, null, true",
    "featureTeamDiscussionAfterAcceptEnabled, false, true, false",
    "featureTeamDiscussionAfterAcceptEnabled, false, false, false",
    "featureTeamDiscussionAfterAcceptEnabled, false, null, false",
    "featureTeamDiscussionAfterAcceptEnabled, null, true, true",
    "featureTeamDiscussionAfterAcceptEnabled, null, false, false",
    "featureTeamDiscussionAfterAcceptEnabled, null, null, null",
    "featureAnonymousChatEnabled, true, true, true",
    "featureAnonymousChatEnabled, true, false, false",
    "featureAnonymousChatEnabled, true, null, true",
    "featureAnonymousChatEnabled, false, true, false",
    "featureAnonymousChatEnabled, false, false, false",
    "featureAnonymousChatEnabled, false, null, false",
    "featureAnonymousChatEnabled, null, true, true",
    "featureAnonymousChatEnabled, null, false, false",
    "featureAnonymousChatEnabled, null, null, null",
  })
  void applyTo_should_letAgencyOnlyRestrictTheTraeger(
      String flag, String traeger, String agency, String expected) {
    var traegerSettings = newTraeger();
    var agencySettings = new Settings();
    set(traegerSettings, flag, bool(traeger));
    set(agencySettings, flag, bool(agency));

    EffectiveAgencySettingsResolver.applyTo(agencySettings, traegerSettings);

    assertThat(get(agencySettings, flag)).isEqualTo(bool(expected));
  }

  // "Direkteinladung erlauben" per chat type (TenantService#331, ADR-029 §6).
  @ParameterizedTest(name = "{0}: Träger {1} + agency {2} -> {3}")
  @CsvSource({
    "featureDirectInviteChatEnabled, false, true, false",
    "featureDirectInviteChatEnabled, true, false, false",
    "featureDirectInviteChatEnabled, true, null, true",
    "featureDirectInviteAudioEnabled, false, true, false",
    "featureDirectInviteAudioEnabled, true, false, false",
    "featureDirectInviteAudioEnabled, true, null, true",
    "featureDirectInviteVideoEnabled, false, true, false",
    "featureDirectInviteVideoEnabled, true, false, false",
    "featureDirectInviteVideoEnabled, true, null, true",
  })
  void applyTo_should_cascadeDirectInvitePermissionPerChatType(
      String flag, String traeger, String agency, String expected) {
    var traegerSettings = newTraeger();
    var agencySettings = new Settings();
    set(traegerSettings, flag, bool(traeger));
    set(agencySettings, flag, bool(agency));

    EffectiveAgencySettingsResolver.applyTo(agencySettings, traegerSettings);

    assertThat(get(agencySettings, flag)).isEqualTo(bool(expected));
  }

  // ---------------------------------------------------------------------------------------------
  // Träger requirement (policy mode ENFORCED) wins in both directions (ORISO-Admin#1242).
  // Full table per direct-invite flag: Träger value x Träger mode x agency value.
  // ---------------------------------------------------------------------------------------------

  @ParameterizedTest(name = "{0}: Träger={1} ({2}), agency={3} -> {4}")
  @CsvSource({
    "featureDirectInviteChatEnabled, true, ENFORCED, true, true",
    "featureDirectInviteChatEnabled, true, ENFORCED, false, true",
    "featureDirectInviteChatEnabled, true, ENFORCED, null, true",
    "featureDirectInviteChatEnabled, false, ENFORCED, true, false",
    "featureDirectInviteChatEnabled, false, ENFORCED, false, false",
    "featureDirectInviteChatEnabled, false, ENFORCED, null, false",
    "featureDirectInviteChatEnabled, true, SUGGESTED, true, true",
    "featureDirectInviteChatEnabled, true, SUGGESTED, false, false",
    "featureDirectInviteChatEnabled, true, SUGGESTED, null, true",
    "featureDirectInviteChatEnabled, false, SUGGESTED, true, false",
    "featureDirectInviteChatEnabled, false, SUGGESTED, false, false",
    "featureDirectInviteChatEnabled, false, SUGGESTED, null, false",
    "featureDirectInviteChatEnabled, true, NONE, false, false",
    "featureDirectInviteChatEnabled, false, NONE, true, false",
    "featureDirectInviteAudioEnabled, true, ENFORCED, true, true",
    "featureDirectInviteAudioEnabled, true, ENFORCED, false, true",
    "featureDirectInviteAudioEnabled, true, ENFORCED, null, true",
    "featureDirectInviteAudioEnabled, false, ENFORCED, true, false",
    "featureDirectInviteAudioEnabled, false, ENFORCED, false, false",
    "featureDirectInviteAudioEnabled, false, ENFORCED, null, false",
    "featureDirectInviteAudioEnabled, true, SUGGESTED, true, true",
    "featureDirectInviteAudioEnabled, true, SUGGESTED, false, false",
    "featureDirectInviteAudioEnabled, true, SUGGESTED, null, true",
    "featureDirectInviteAudioEnabled, false, SUGGESTED, true, false",
    "featureDirectInviteAudioEnabled, false, SUGGESTED, false, false",
    "featureDirectInviteAudioEnabled, false, SUGGESTED, null, false",
    "featureDirectInviteAudioEnabled, true, NONE, false, false",
    "featureDirectInviteAudioEnabled, false, NONE, true, false",
    "featureDirectInviteVideoEnabled, true, ENFORCED, true, true",
    "featureDirectInviteVideoEnabled, true, ENFORCED, false, true",
    "featureDirectInviteVideoEnabled, true, ENFORCED, null, true",
    "featureDirectInviteVideoEnabled, false, ENFORCED, true, false",
    "featureDirectInviteVideoEnabled, false, ENFORCED, false, false",
    "featureDirectInviteVideoEnabled, false, ENFORCED, null, false",
    "featureDirectInviteVideoEnabled, true, SUGGESTED, true, true",
    "featureDirectInviteVideoEnabled, true, SUGGESTED, false, false",
    "featureDirectInviteVideoEnabled, true, SUGGESTED, null, true",
    "featureDirectInviteVideoEnabled, false, SUGGESTED, true, false",
    "featureDirectInviteVideoEnabled, false, SUGGESTED, false, false",
    "featureDirectInviteVideoEnabled, false, SUGGESTED, null, false",
    "featureDirectInviteVideoEnabled, true, NONE, false, false",
    "featureDirectInviteVideoEnabled, false, NONE, true, false",
  })
  void applyTo_should_letATraegerRequirementWinInBothDirections(
      String flag, String traeger, String mode, String agency, String expected) {
    var traegerSettings = newTraeger();
    var agencySettings = new Settings();
    set(traegerSettings, flag, bool(traeger));
    set(agencySettings, flag, bool(agency));
    Map<String, BooleanPermissionPolicy> policies =
        "NONE".equals(mode) ? Map.of() : Map.of(flag, policy(bool(traeger), mode));

    EffectiveAgencySettingsResolver.applyTo(agencySettings, traegerSettings, policies);

    assertThat(get(agencySettings, flag)).isEqualTo(bool(expected));
  }

  @Test
  void applyTo_should_letATraegerRequirementWinForEveryRegisteredFlag() {
    for (String flag : EffectiveAgencySettingsResolver.flagNames()) {
      for (boolean value : new boolean[] {true, false}) {
        var traegerSettings = newTraeger();
        var agencySettings = new Settings();
        set(traegerSettings, flag, value);
        set(agencySettings, flag, !value);
        if (flagIsGroupChatFormat(flag)) {
          traegerSettings.setFeatureGroupChatV2Enabled(true);
        }

        EffectiveAgencySettingsResolver.applyTo(
            agencySettings, traegerSettings, Map.of(flag, policy(value, "ENFORCED")));

        assertThat(get(agencySettings, flag))
            .as("%s: Träger policy %s", flag, value)
            .isEqualTo(value && !"featureMultipleSupervisorsEnabled".equals(flag));
      }
    }
  }

  @Test
  void applyTo_should_preferTheServedTraegerSetting_overTheRawPolicyValue() {
    // TenantService applies the platform prohibition to the setting after the policy, so the
    // setting can be off while the Träger policy still says ENFORCED on.
    var traegerSettings = newTraeger().featureDirectInviteVideoEnabled(false);
    var agencySettings = new Settings().featureDirectInviteVideoEnabled(true);

    EffectiveAgencySettingsResolver.applyTo(
        agencySettings,
        traegerSettings,
        Map.of("featureDirectInviteVideoEnabled", policy(true, "ENFORCED")));

    assertThat(agencySettings.getFeatureDirectInviteVideoEnabled()).isFalse();
  }

  @Test
  void applyTo_should_fallBackToThePolicyValue_whenTheTraegerSettingIsUnset() {
    var agencySettings = new Settings().featureDirectInviteChatEnabled(false);

    EffectiveAgencySettingsResolver.applyTo(
        agencySettings,
        newTraeger(),
        Map.of("featureDirectInviteChatEnabled", policy(true, "ENFORCED")));

    assertThat(agencySettings.getFeatureDirectInviteChatEnabled()).isTrue();
  }

  @Test
  void applyTo_should_ignorePoliciesForExcludedFlags() {
    var agencySettings = new Settings().featureTopicsEnabled(false);

    EffectiveAgencySettingsResolver.applyTo(
        agencySettings,
        newTraeger().featureTopicsEnabled(true),
        Map.of("featureTopicsEnabled", policy(true, "ENFORCED")));

    assertThat(agencySettings.getFeatureTopicsEnabled()).isFalse();
  }

  // ---------------------------------------------------------------------------------------------
  // Group-chat special case: featureGroupChatV2Enabled is master and fallback per level.
  // Both formats are set to the same value on a level; both are asserted.
  // ---------------------------------------------------------------------------------------------

  @ParameterizedTest(
      name = "Träger v2={0}, formats={1}; agency v2={2}, formats={3} -> formats {4}")
  @CsvSource({
    // master off on a level => formats off on that level, whatever the formats say
    "false, true, true, true, false",
    "true, true, false, true, false",
    "null, true, false, true, false",
    "false, null, null, null, false",
    // master on or unset => explicit format value counts
    "true, true, true, true, true",
    "true, false, true, true, false",
    "true, true, true, false, false",
    "null, null, null, true, true",
    "true, true, null, false, false",
    // missing format falls back to the master on the same level
    "true, null, true, null, true",
    "true, null, false, null, false",
    "false, null, true, null, false",
    "null, null, true, null, true",
    "true, true, null, null, true",
    "null, true, true, null, true",
    "true, null, null, null, true",
  })
  void applyTo_should_treatGroupChatV2AsMasterAndFallbackForBothFormats(
      String traegerV2,
      String traegerFormats,
      String agencyV2,
      String agencyFormats,
      String expected) {
    var traeger =
        newTraeger()
            .featureGroupChatV2Enabled(bool(traegerV2))
            .featureInternalGroupChatEnabled(bool(traegerFormats))
            .featureSelfHelpGroupsEnabled(bool(traegerFormats));
    var agency =
        new Settings()
            .featureGroupChatV2Enabled(bool(agencyV2))
            .featureInternalGroupChatEnabled(bool(agencyFormats))
            .featureSelfHelpGroupsEnabled(bool(agencyFormats));

    EffectiveAgencySettingsResolver.applyTo(agency, traeger);

    assertThat(agency.getFeatureInternalGroupChatEnabled()).isEqualTo(bool(expected));
    assertThat(agency.getFeatureSelfHelpGroupsEnabled()).isEqualTo(bool(expected));
  }

  @Test
  void applyTo_should_restrictOnlyTheSwitchedOffFormat() {
    var traeger =
        newTraeger()
            .featureGroupChatV2Enabled(true)
            .featureInternalGroupChatEnabled(true)
            .featureSelfHelpGroupsEnabled(true);
    var agency = new Settings().featureSelfHelpGroupsEnabled(false);

    EffectiveAgencySettingsResolver.applyTo(agency, traeger);

    assertThat(agency.getFeatureSelfHelpGroupsEnabled()).isFalse();
    assertThat(agency.getFeatureInternalGroupChatEnabled()).isTrue();
    assertThat(agency.getFeatureGroupChatV2Enabled()).isTrue();
  }

  // Degraded input

  @Test
  void applyTo_should_keepAgencyValues_whenTraegerSettingsAreUnavailable() {
    var agency =
        new Settings()
            .featureGroupChatV2Enabled(true)
            .featureInternalGroupChatEnabled(false)
            .featureCallsEnabled(false);

    EffectiveAgencySettingsResolver.applyTo(agency, null);

    assertThat(agency.getFeatureGroupChatV2Enabled()).isTrue();
    assertThat(agency.getFeatureInternalGroupChatEnabled()).isFalse();
    assertThat(agency.getFeatureSelfHelpGroupsEnabled()).isTrue();
    assertThat(agency.getFeatureCallsEnabled()).isFalse();
    assertThat(agency.getFeatureVideoCallsEnabled()).isNull();
  }

  @Test
  void applyTo_should_doNothing_whenAgencySettingsAreNull() {
    // Must not throw.
    EffectiveAgencySettingsResolver.applyTo(null, newTraeger());
  }

  // Helpers

  private static de.caritas.cob.agencyservice.tenantservice.generated.web.model.Settings
      newTraeger() {
    return new de.caritas.cob.agencyservice.tenantservice.generated.web.model.Settings();
  }

  private static BooleanPermissionPolicy policy(Boolean value, String mode) {
    return new BooleanPermissionPolicy().value(value).mode(PermissionPolicyMode.valueOf(mode));
  }

  private static boolean flagIsGroupChatFormat(String flag) {
    return Set.of("featureInternalGroupChatEnabled", "featureSelfHelpGroupsEnabled").contains(flag);
  }

  private static Boolean bool(String value) {
    return NULL.equals(value) ? null : Boolean.valueOf(value);
  }

  private static boolean hasBooleanGetter(Class<?> type, String name) {
    try {
      return type.getMethod(name).getReturnType() == Boolean.class;
    } catch (NoSuchMethodException exception) {
      return false;
    }
  }

  private static String capitalize(String flag) {
    return Character.toUpperCase(flag.charAt(0)) + flag.substring(1);
  }

  private static void set(Object settings, String flag, Boolean value) {
    try {
      settings.getClass().getMethod("set" + capitalize(flag), Boolean.class).invoke(settings, value);
    } catch (ReflectiveOperationException exception) {
      throw new IllegalStateException(flag, exception);
    }
  }

  private static Boolean get(Object settings, String flag) {
    try {
      return (Boolean) settings.getClass().getMethod("get" + capitalize(flag)).invoke(settings);
    } catch (ReflectiveOperationException exception) {
      throw new IllegalStateException(flag, exception);
    }
  }

  @ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(strings = {
      "featureDirectInviteChatEnabled", "featureDirectInviteAudioEnabled", "featureDirectInviteVideoEnabled"
  })
  void modernOrdinaryRecommendationRemainsOverridableWhileDirectInvitesKeepTheTenantCap(String direct) {
    var parent = newTraeger().featureThreadsEnabled(false);
    var agency = new Settings().featureThreadsEnabled(true);
    set(parent, direct, false);
    set(agency, direct, true);
    EffectiveAgencySettingsResolver.applyTo(agency, parent, Map.of(
        "featureThreadsEnabled", policy(false, "SUGGESTED"), direct, policy(false, "SUGGESTED")));
    assertThat(agency.getFeatureThreadsEnabled()).isTrue();
    assertThat(agency.getPermissionPolicies().get("featureThreadsEnabled").getValue()).isTrue();
    assertThat(get(agency, direct)).isFalse();
    assertThat(agency.getPermissionPolicies().get(direct).getValue()).isFalse();
    assertThat(agency.getPermissionPolicies().get(direct).getMode().getValue()).isEqualTo("SUGGESTED");
  }

  @ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(strings = {
      "featureDirectInviteChatEnabled", "featureDirectInviteAudioEnabled", "featureDirectInviteVideoEnabled"
  })
  void servedDirectInvitePlatformCapAlsoControlsTheReportedEffectivePolicy(String direct) {
    var parent = newTraeger();
    var agency = new Settings();
    set(parent, direct, false);
    set(agency, direct, true);
    EffectiveAgencySettingsResolver.applyTo(agency, parent, Map.of(direct, policy(true, "ENFORCED")));
    assertThat(get(agency, direct)).isFalse();
    assertThat(agency.getPermissionPolicies().get(direct).getValue()).isFalse();
    assertThat(agency.getPermissionPolicies().get(direct).getMode().getValue()).isEqualTo("ENFORCED");
  }

  private static BooleanPermissionPolicy[] malformedPolicies() {
    return new BooleanPermissionPolicy[] {
        null,
        new BooleanPermissionPolicy().mode(PermissionPolicyMode.ENFORCED),
        new BooleanPermissionPolicy().value(false)
    };
  }

  @ParameterizedTest
  @MethodSource("malformedPolicies")
  void malformedTenantPolicyFailsClosedBeforeAnyAgencyFlagsAreChanged(
      BooleanPermissionPolicy malformed) {
    var agency = new Settings().featureThreadsEnabled(true).featureAudioCallsEnabled(true);
    var parent = newTraeger().featureThreadsEnabled(false).featureAudioCallsEnabled(false);
    var policies = new LinkedHashMap<String, BooleanPermissionPolicy>();
    policies.put("featureThreadsEnabled", policy(false, "ENFORCED"));
    policies.put("featureAudioCallsEnabled", malformed);

    assertThatThrownBy(() -> EffectiveAgencySettingsResolver.applyTo(agency, parent, policies))
        .isInstanceOfSatisfying(ServiceUnavailableException.class, error -> {
          assertThat(error.getHttpStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
          assertThat(error.getHttpStatusExceptionReason())
              .isEqualTo(HttpStatusExceptionReason.SETTINGS_UNAVAILABLE);
        });
    assertThat(agency.getFeatureThreadsEnabled()).isTrue();
    assertThat(agency.getFeatureAudioCallsEnabled()).isTrue();
    assertThat(agency.getPermissionPolicies()).isNullOrEmpty();
  }

  @Test
  void partialCanonicalPoliciesRetainTheLegacyCapForUnmentionedFields() {
    var parent = newTraeger().featureThreadsEnabled(false).featureAudioCallsEnabled(false);
    var agency = new Settings().featureThreadsEnabled(true).featureAudioCallsEnabled(true);
    EffectiveAgencySettingsResolver.applyTo(agency, parent,
        Map.of("featureThreadsEnabled", policy(false, "SUGGESTED")));
    assertThat(agency.getFeatureThreadsEnabled()).isTrue();
    assertThat(agency.getPermissionPolicies().get("featureThreadsEnabled").getValue()).isTrue();
    assertThat(agency.getFeatureAudioCallsEnabled()).isFalse();
  }

  // ORISO-Frontend#2251: an agency-owned flag with no Träger counterpart and no tenant policy.
  @Test
  void liveChatFurtherCounselling_should_beServedAsStoredAndNeverNeedATenantPolicy() {
    var agency = new Settings().featureLiveChatFurtherCounsellingEnabled(true);
    EffectiveAgencySettingsResolver.applyTo(agency, newTraeger(),
        Map.of("featureThreadsEnabled", policy(false, "ENFORCED")));
    assertThat(agency.getFeatureLiveChatFurtherCounsellingEnabled()).isTrue();
    assertThat(agency.getPermissionPolicies()).doesNotContainKey("featureLiveChatFurtherCounsellingEnabled");

    var unset = new Settings();
    EffectiveAgencySettingsResolver.applyTo(unset, newTraeger());
    assertThat(unset.getFeatureLiveChatFurtherCounsellingEnabled()).isNull();

    assertThat(EffectiveAgencySettingsResolver.flagNames())
        .doesNotContain("featureLiveChatFurtherCounsellingEnabled");
    assertThat(EffectiveAgencySettingsResolver.changedOverrides(
        new Settings(), new Settings().featureLiveChatFurtherCounsellingEnabled(true)))
        .isEmpty();
  }

}
