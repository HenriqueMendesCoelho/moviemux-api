-- V15 predates explicit runtime grants. Row locks require UPDATE on at least
-- one column, but receipt contents and destination identity are immutable.
do $$
begin
    if exists (select 1 from pg_catalog.pg_roles where rolname = 'moviemux_runtime') then
        grant select, insert, delete on table ranking_rating_copy_receipt to moviemux_runtime;
        grant update (expires_at) on table ranking_rating_copy_receipt to moviemux_runtime;
    else
        raise notice 'Role moviemux_runtime is absent; V33 grants not applied (no role created).';
    end if;
end;
$$;
