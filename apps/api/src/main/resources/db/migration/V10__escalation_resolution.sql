-- Milestone 4A round 3: admin escalation resolution and satellite recovery.
-- Additive, nullable columns; existing rows stay valid.

alter table dispatch_escalations
    add column resolved_by uuid,
    add column resolution_note varchar(200),
    add column satellite_message_id uuid references satellite_messages(id);

-- Snapshot the satellite message link at escalation time so it survives the message being relinked
-- to a recreated job. Backfill existing escalations from the current link.
update dispatch_escalations e
set satellite_message_id = (
    select sm.id from satellite_messages sm where sm.job_id = e.job_id order by sm.created_at limit 1
)
where e.satellite_message_id is null;
