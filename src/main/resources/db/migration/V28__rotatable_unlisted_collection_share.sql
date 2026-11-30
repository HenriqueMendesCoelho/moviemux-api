alter table ranking drop constraint ranking_visibility_check;
alter table ranking alter column visibility type varchar(8);
alter table ranking add constraint ranking_visibility_check check (visibility in ('PUBLIC','PRIVATE','UNLISTED'));

create table ranking_share_token (
    ranking_id uuid primary key references ranking(id) on delete cascade,
    token_digest bytea not null unique check(octet_length(token_digest)=32),
    token_envelope bytea not null check(octet_length(token_envelope)=71)
);
do $$
begin
    if exists (select 1 from pg_catalog.pg_roles where rolname='moviemux_runtime') then
        grant select,insert,update,delete on ranking_share_token to moviemux_runtime;
    else
        raise notice 'Role moviemux_runtime is absent; V28 grants not applied (no role created).';
    end if;
end;
$$;
