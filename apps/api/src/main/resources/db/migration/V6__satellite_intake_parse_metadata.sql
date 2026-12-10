alter table satellite_messages
    add column parse_confidence numeric;

create index ix_satellite_messages_parse_status_created
    on satellite_messages (parse_status, created_at);
