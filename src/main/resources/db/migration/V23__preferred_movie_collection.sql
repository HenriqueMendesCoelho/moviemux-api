-- One user-selected default collection per account. Existing accounts remain unset.
create table user_preferred_movie_collection (
    user_id uuid primary key references "user"(id) on delete cascade,
    ranking_id uuid not null references ranking(id) on delete cascade
);
create index user_preferred_movie_collection_ranking_idx on user_preferred_movie_collection(ranking_id);

-- The deployment's existing runtime role is optional for standalone/test installations.
do $$
begin
    if exists (select 1 from pg_catalog.pg_roles where rolname = 'moviemux_runtime') then
        grant select, insert, update, delete on table user_preferred_movie_collection to moviemux_runtime;
    else
        raise notice 'Role moviemux_runtime is absent; V23 runtime grants not applied (no role created).';
    end if;
end;
$$;
