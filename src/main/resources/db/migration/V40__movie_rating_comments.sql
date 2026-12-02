-- Contextual author opinion is nullable for all existing historical ratings.
alter table ranking_movie_rating add column comment text check (char_length(comment)<=500);
alter table ranking_movie_rating_recovery add column comment text check (char_length(comment)<=500);
do $$
begin
    if exists (select 1 from pg_catalog.pg_roles where rolname='moviemux_runtime') then
        grant select,insert,update,delete on table ranking_movie_rating,ranking_movie_rating_recovery to moviemux_runtime;
    else
        raise notice 'Role moviemux_runtime absent; V40 runtime grants not applied (no role created).';
    end if;
end;
$$;
