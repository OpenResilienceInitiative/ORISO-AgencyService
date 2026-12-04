-- ORISO-Admin#1724: saving a draft on a Fachbereich whose privacy policy or imprint was already
-- published overwrote the published column, set the status back to DRAFT and closed the version,
-- so the public fell through to the agency/Träger text. The draft now lives next to the published
-- text instead of in it. Publishing promotes the draft and clears these columns.
--
-- Same shapes as the published columns: JSON language -> HTML maps, consent as a JSON
-- language -> sentence map. The saved-at timestamp is set exactly when a draft exists.
--
-- No data is moved. Rows that are DRAFT today keep their inline content; the read path keeps
-- treating that as a pending draft, exactly as before.
ALTER TABLE `agencyservice`.`agency_topic`
  ADD COLUMN IF NOT EXISTS `content_dpp_draft` longtext NULL;

ALTER TABLE `agencyservice`.`agency_topic`
  ADD COLUMN IF NOT EXISTS `consent_text_draft` longtext NULL;

ALTER TABLE `agencyservice`.`agency_topic`
  ADD COLUMN IF NOT EXISTS `dpp_draft_saved_at` datetime(6) NULL;

ALTER TABLE `agencyservice`.`agency_topic`
  ADD COLUMN IF NOT EXISTS `content_imprint_draft` longtext NULL;

ALTER TABLE `agencyservice`.`agency_topic`
  ADD COLUMN IF NOT EXISTS `imprint_draft_saved_at` datetime(6) NULL;
