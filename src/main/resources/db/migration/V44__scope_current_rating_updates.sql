-- V40 granted all contextual rating DML. Existing runtime writes need to
-- create/restore/delete ratings, but edit only score, comment and updated_at.
-- Keep V40 immutable and narrow only the named role's UPDATE grants.
do $$
begin
    if exists (select 1 from pg_catalog.pg_roles where rolname = 'moviemux_runtime') then
        revoke update on table ranking_movie_rating from moviemux_runtime;
        revoke update (ranking_id, round_id, author_id, created_at) on table ranking_movie_rating from moviemux_runtime;
        grant update (score, comment, updated_at) on table ranking_movie_rating to moviemux_runtime;
    else
        raise notice 'Role moviemux_runtime absent; V44 runtime grants not applied (no role created).';
    end if;
end;
$$;
