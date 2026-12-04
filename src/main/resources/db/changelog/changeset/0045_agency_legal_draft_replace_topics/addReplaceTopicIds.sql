-- ORISO-Admin#1724: the Fachbereiche whose own published text an adopted template replaces when
-- the agency-wide draft is published. Comma-separated topic ids; NULL = no Fachbereich text is
-- replaced. Lives and dies with the draft row, so a discard also discards the choice.
ALTER TABLE agency_legal_draft
ADD COLUMN IF NOT EXISTS replace_topic_ids varchar(2048) NULL;
