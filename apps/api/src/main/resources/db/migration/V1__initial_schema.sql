create extension if not exists postgis;

create table users (
    id uuid primary key,
    email text not null,
    password_hash text,
    phone text,
    full_name text not null,
    status text not null,
    created_at timestamptz not null,
    updated_at timestamptz not null
);

create unique index ux_users_email on users (lower(email));

create table user_roles (
    user_id uuid not null references users(id) on delete cascade,
    role text not null,
    primary key (user_id, role)
);

create table riders (
    id uuid primary key,
    user_id uuid not null unique references users(id) on delete cascade,
    emergency_contact_name text,
    emergency_contact_phone text,
    created_at timestamptz not null,
    updated_at timestamptz not null
);

create table rider_vehicles (
    id uuid primary key,
    rider_id uuid not null references riders(id) on delete cascade,
    type text not null,
    make text,
    model text,
    year integer,
    color text,
    notes text,
    created_at timestamptz not null,
    updated_at timestamptz not null
);

create table rider_satellite_contacts (
    id uuid primary key,
    rider_id uuid not null references riders(id) on delete cascade,
    provider text not null,
    sender_identifier text not null,
    label text,
    verified_at timestamptz,
    created_at timestamptz not null
);

create table operators (
    id uuid primary key,
    user_id uuid not null unique references users(id) on delete cascade,
    business_name text not null,
    contact_name text not null,
    phone text not null,
    region_code text not null,
    verification_status text not null,
    availability_status text not null,
    stripe_account_id text,
    stripe_charges_enabled boolean not null default false,
    stripe_payouts_enabled boolean not null default false,
    created_at timestamptz not null,
    updated_at timestamptz not null
);

create table operator_capabilities (
    operator_id uuid not null references operators(id) on delete cascade,
    capability text not null,
    primary key (operator_id, capability)
);

create table operator_service_zones (
    id uuid primary key,
    operator_id uuid not null references operators(id) on delete cascade,
    name text not null,
    zone geometry(MultiPolygon, 4326) not null,
    active boolean not null default true,
    created_at timestamptz not null,
    updated_at timestamptz not null
);

create index ix_operator_service_zones_zone_gist on operator_service_zones using gist (zone);

create table jobs (
    id uuid primary key,
    public_reference text not null unique,
    rider_id uuid references riders(id),
    operator_id uuid references operators(id),
    origin text not null,
    status text not null,
    location geography(Point, 4326) not null,
    location_accuracy_m numeric,
    vehicle_type text not null,
    situation_type text not null,
    notes varchar(255),
    estimated_price_cents integer,
    final_price_cents integer,
    currency char(3) not null,
    requested_at timestamptz not null,
    accepted_at timestamptz,
    completed_at timestamptz,
    cancellation_reason text,
    created_at timestamptz not null,
    updated_at timestamptz not null
);

create index ix_jobs_status_requested_at on jobs (status, requested_at);
create index ix_jobs_location_gist on jobs using gist (location);

create table job_status_history (
    id uuid primary key,
    job_id uuid not null references jobs(id) on delete cascade,
    from_status text,
    to_status text not null,
    actor_type text not null,
    actor_id uuid,
    reason text,
    created_at timestamptz not null
);

create table dispatch_offers (
    id uuid primary key,
    job_id uuid not null references jobs(id) on delete cascade,
    operator_id uuid not null references operators(id) on delete cascade,
    status text not null,
    rank integer not null,
    distance_m integer,
    eta_seconds integer,
    sent_at timestamptz,
    expires_at timestamptz,
    responded_at timestamptz
);

create index ix_dispatch_offers_job_status on dispatch_offers (job_id, status);

create table satellite_messages (
    id uuid primary key,
    provider text not null,
    provider_message_id text,
    sender text not null,
    recipient text not null,
    raw_body text not null,
    raw_payload jsonb,
    parse_status text not null,
    parse_error text,
    parsed_location geography(Point, 4326),
    parsed_at timestamptz,
    job_id uuid references jobs(id),
    created_at timestamptz not null
);

create unique index ux_satellite_provider_message on satellite_messages (provider, provider_message_id)
where provider_message_id is not null;

create index ix_satellite_messages_created_at on satellite_messages (created_at);

create table audit_events (
    id uuid primary key,
    event_type text not null,
    actor_type text not null,
    actor_id uuid,
    entity_type text not null,
    entity_id uuid not null,
    metadata jsonb,
    created_at timestamptz not null
);

create index ix_audit_events_entity on audit_events (entity_type, entity_id, created_at);

