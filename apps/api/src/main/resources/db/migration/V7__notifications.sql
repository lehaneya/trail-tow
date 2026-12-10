create table notifications (
    id uuid primary key,
    channel text not null,
    recipient text not null,
    body text,
    template text not null,
    status text not null,
    provider_message_id text,
    job_id uuid references jobs(id) on delete cascade,
    error text,
    created_at timestamptz not null,
    updated_at timestamptz not null
);

create index ix_notifications_status_created_at
    on notifications (status, created_at);

create unique index ux_notifications_job_template
    on notifications (job_id, template)
    where job_id is not null;
