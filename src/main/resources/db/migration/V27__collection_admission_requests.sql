create table ranking_admission_request (
    ranking_id uuid not null references ranking(id) on delete cascade,
    request_id uuid not null,
    applicant_user_id uuid not null references "user"(id) on delete cascade,
    requested_at timestamp with time zone not null,
    primary key (ranking_id,request_id),
    unique (ranking_id,applicant_user_id)
);
create index ranking_admission_request_applicant_idx on ranking_admission_request(applicant_user_id);
do $$
begin
    if exists (select 1 from pg_catalog.pg_roles where rolname='moviemux_runtime') then
        grant select,insert,update,delete on table ranking_admission_request to moviemux_runtime;
    else
        raise notice 'Role moviemux_runtime is absent; V27 grants not applied (no role created).';
    end if;
end;
$$;
