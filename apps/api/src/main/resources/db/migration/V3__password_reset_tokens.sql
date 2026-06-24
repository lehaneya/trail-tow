create table password_reset_tokens (
    id uuid primary key,
    user_id uuid not null references users(id) on delete cascade,
    token_hash char(64) not null unique,
    expires_at timestamptz not null,
    used_at timestamptz,
    created_at timestamptz not null
);

create index ix_password_reset_tokens_user_id on password_reset_tokens (user_id);
create index ix_password_reset_tokens_expires_at on password_reset_tokens (expires_at);
