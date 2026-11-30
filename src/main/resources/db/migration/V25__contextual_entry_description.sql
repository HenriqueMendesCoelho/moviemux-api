-- This is collection-entry context, not global movie or round metadata.
alter table ranking_movie_entry add column entry_description text;
alter table ranking_movie_entry add constraint ranking_movie_entry_description_length_ck
    check (entry_description is null or char_length(entry_description) between 1 and 500);

-- Table-level DML already covers the new column; explicitly support existing column-level roles.
do $$
begin
    if exists (select 1 from pg_catalog.pg_roles where rolname = 'moviemux_runtime') then
        grant select (entry_description), insert (entry_description), update (entry_description)
            on table ranking_movie_entry to moviemux_runtime;
    else
        raise notice 'Role moviemux_runtime is absent; V25 entry description grants not applied (no role created).';
    end if;
end;
$$;
