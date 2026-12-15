create table progression_xp_event (
    id uuid primary key,
    title varchar(80) not null check (length(trim(title)) between 1 and 80),
    starts_at timestamptz not null,
    ends_at timestamptz not null,
    created_at timestamptz not null,
    created_by uuid references "user"(id) on delete set null,
    canceled_at timestamptz,
    canceled_by uuid references "user"(id) on delete set null,
    check (starts_at >= created_at and ends_at > starts_at and ends_at <= starts_at + interval '720 hours'),
    exclude using gist (tstzrange(starts_at, ends_at, '[)') with &&) where (canceled_at is null)
);
do $$
begin
  if exists (select 1 from pg_catalog.pg_roles where rolname='moviemux_runtime') then
    grant select,insert,update on progression_xp_event to moviemux_runtime;
  end if;
end;
$$;
