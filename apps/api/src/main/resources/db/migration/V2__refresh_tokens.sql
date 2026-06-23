create table refresh_tokens (
    id uuid primary key,
    user_id uuid not null references users(id) on delete cascade,
    token_hash char(64) not null unique,
    expires_at timestamptz not null,
    revoked_at timestamptz,
    replaced_by_token_hash char(64),
    created_at timestamptz not null
);

create index ix_refresh_tokens_user_id on refresh_tokens (user_id);
create index ix_refresh_tokens_expires_at on refresh_tokens (expires_at);
