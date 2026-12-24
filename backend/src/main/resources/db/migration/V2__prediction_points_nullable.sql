-- Predictions start with NULL points until the over is scored.
-- Portable between H2 (PostgreSQL mode) and PostgreSQL.

ALTER TABLE predictions ALTER COLUMN points DROP NOT NULL;
ALTER TABLE predictions ALTER COLUMN points DROP DEFAULT;

CREATE INDEX idx_predictions_match_innings_over
    ON predictions (match_id, innings, over_number);
