alter table workflow_instances
    add column if not exists request_hash varchar(64),
    add column if not exists lease_version bigint not null default 0,
    add column if not exists compensation_attempts integer not null default 0;

update workflow_instances
set request_hash = encode(sha256(convert_to(coalesce(definition::text, '[]') || coalesce(context::text, '{}'), 'UTF8')), 'hex')
where request_hash is null;

alter table workflow_instances alter column request_hash set not null;

create table if not exists external_operations (
    idempotency_key varchar(255) primary key,
    operation_type varchar(100) not null,
    payload_hash varchar(64) not null,
    status varchar(32) not null,
    result jsonb,
    created_at timestamptz not null,
    updated_at timestamptz not null
);

create index if not exists external_operations_status_idx
    on external_operations(operation_type, status);
