-- Milestone 4A: accepted job progress (en route, arrived, completed) and tracking.
-- completed_at already exists on jobs (V1).

alter table jobs
    add column en_route_at timestamptz,
    add column arrived_at timestamptz,
    add column completion_notes varchar(500);

-- EN_ROUTE and ARRIVED are now active rider states. Refuse to widen the
-- one-active-job-per-rider index if existing data would violate it.
do $$
begin
    if exists (
        select 1
        from jobs
        where rider_id is not null
          and status in ('REQUESTED', 'DISPATCHING', 'OFFERED', 'ACCEPTED', 'EN_ROUTE', 'ARRIVED')
        group by rider_id
        having count(*) > 1
    ) then
        raise exception 'V8 cannot enforce one active job per rider: duplicate active jobs require manual resolution';
    end if;
end
$$;

drop index if exists ux_jobs_one_active_per_rider;

create unique index ux_jobs_one_active_per_rider
    on jobs (rider_id)
    where rider_id is not null
      and status in ('REQUESTED', 'DISPATCHING', 'OFFERED', 'ACCEPTED', 'EN_ROUTE', 'ARRIVED');

-- Supports operator active-job lookups and the dispatch busy-operator exclusion.
create index ix_jobs_operator_status
    on jobs (operator_id, status)
    where operator_id is not null;
