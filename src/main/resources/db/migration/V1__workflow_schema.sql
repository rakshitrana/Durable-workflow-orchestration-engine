create table workflow_instances (
    id uuid primary key,
    idempotency_key varchar(200) not null unique,
    name varchar(100) not null,
    definition jsonb not null,
    context jsonb not null,
    completed_steps jsonb not null,
    state varchar(32) not null,
    current_step integer not null default 0,
    attempts integer not null default 0,
    compensation_index integer not null default -1,
    compensation_failed boolean not null default false,
    last_error varchar(2000),
    next_attempt_at timestamptz,
    lease_until timestamptz,
    lease_token uuid,
    created_at timestamptz not null,
    updated_at timestamptz not null,
    version bigint not null default 0
);

create index workflow_claim_idx on workflow_instances (state, next_attempt_at, created_at);
create index workflow_lease_idx on workflow_instances (state, lease_until);

create table outbox_events (
    id uuid primary key,
    workflow_id uuid not null references workflow_instances(id),
    event_type varchar(100) not null,
    payload jsonb not null,
    created_at timestamptz not null,
    published_at timestamptz
);

create index outbox_pending_idx on outbox_events (created_at) where published_at is null;