-- Milestone 4A round 2: per-sender satellite intake limits (messages per hour, open jobs per sender).
-- Additive index only; no data changes.
create index ix_satellite_messages_sender_created
    on satellite_messages (sender, created_at);
