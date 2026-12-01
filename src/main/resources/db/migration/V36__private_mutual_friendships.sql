create table friendship_pair (
 id uuid primary key,
 low_id uuid not null references "user"(id) on delete cascade,
 high_id uuid not null references "user"(id) on delete cascade,
 state varchar(10) not null check(state in ('NONE','PENDING','ACCEPTED')),
 requested_by uuid references "user"(id) on delete cascade,
 requested_at timestamptz,
 state_at timestamptz not null,
 retry_after timestamptz,
 low_blocked boolean not null default false,
 high_blocked boolean not null default false,
 last_action varchar(12),
 last_actor uuid references "user"(id) on delete cascade,
 unique(low_id,high_id),
 check(low_id<high_id),
 check(requested_by is null or requested_by in(low_id,high_id)),
 check(last_actor is null or last_actor in(low_id,high_id)),
 check((state='NONE' and requested_by is null and requested_at is null)
    or (state in ('PENDING','ACCEPTED') and requested_by is not null and requested_at is not null)),
 check(not(low_blocked or high_blocked) or state='NONE'),
 check((last_action is null)=(last_actor is null))
);
create index friendship_pair_low_idx on friendship_pair(low_id,state,id);
create index friendship_pair_high_idx on friendship_pair(high_id,state,id);
create index friendship_pair_pending_idx on friendship_pair(requested_by,requested_at) where state='PENDING';
create table friendship_request_event (
 id uuid primary key,
 pair_id uuid not null references friendship_pair(id) on delete cascade,
 requester_id uuid not null references "user"(id) on delete cascade,
 requested_at timestamptz not null
);
create index friendship_request_rate_idx on friendship_request_event(requester_id,requested_at);
do $$
begin
 if exists(select 1 from pg_catalog.pg_roles where rolname='moviemux_runtime') then
  grant select,insert,update on friendship_pair to moviemux_runtime;
  grant select,insert on friendship_request_event to moviemux_runtime;
 else
  raise notice 'Role moviemux_runtime is absent; V36 grants not applied (no role created).';
 end if;
end;
$$;
