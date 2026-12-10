alter table jobs
    add column vehicle_id uuid references rider_vehicles(id),
    add column idempotency_key uuid,
    add column request_hash char(64);

create unique index ux_jobs_rider_idempotency
    on jobs (rider_id, idempotency_key)
    where rider_id is not null and idempotency_key is not null;

do $$
begin
    if exists (
        select 1
        from jobs
        where rider_id is not null
          and status in ('REQUESTED', 'DISPATCHING', 'OFFERED', 'ACCEPTED')
        group by rider_id
        having count(*) > 1
    ) then
        raise exception 'V5 cannot enforce one active job per rider: duplicate active jobs require manual resolution';
    end if;
end
$$;

create unique index ux_jobs_one_active_per_rider
    on jobs (rider_id)
    where rider_id is not null
      and status in ('REQUESTED', 'DISPATCHING', 'OFFERED', 'ACCEPTED');

create table operator_locations (
    operator_id uuid primary key references operators(id) on delete cascade,
    location geography(Point, 4326) not null,
    accuracy_m numeric not null,
    captured_at timestamptz not null,
    updated_at timestamptz not null
);

create index ix_operator_locations_location_gist
    on operator_locations using gist (location);

create table dispatch_attempts (
    id uuid primary key,
    job_id uuid not null unique references jobs(id) on delete cascade,
    status text not null,
    deadline_at timestamptz not null,
    next_action_at timestamptz not null,
    created_at timestamptz not null,
    updated_at timestamptz not null
);

create index ix_dispatch_attempts_due
    on dispatch_attempts (status, next_action_at);

do $$
begin
    if exists (
        select 1 from dispatch_offers where status = 'SENT'
        group by job_id having count(*) > 1
    ) or exists (
        select 1 from dispatch_offers where status = 'SENT'
        group by operator_id having count(*) > 1
    ) or exists (
        select 1 from dispatch_offers
        group by job_id, operator_id having count(*) > 1
    ) then
        raise exception 'V5 cannot enforce dispatch offer uniqueness: duplicate offers require manual resolution';
    end if;
end
$$;

create unique index ux_dispatch_offers_one_current_per_job
    on dispatch_offers (job_id)
    where status = 'SENT';

create unique index ux_dispatch_offers_one_current_per_operator
    on dispatch_offers (operator_id)
    where status = 'SENT';

create unique index ux_dispatch_offers_job_operator
    on dispatch_offers (job_id, operator_id);

create table dispatch_escalations (
    id uuid primary key,
    job_id uuid not null references jobs(id) on delete cascade,
    escalation_type text not null,
    status text not null,
    created_at timestamptz not null,
    resolved_at timestamptz,
    unique (job_id, escalation_type)
);

create index ix_dispatch_escalations_status_created
    on dispatch_escalations (status, created_at);
