-- Keep deleted contextual ratings outside all live aggregates, retaining recovery only by the author.
create table ranking_movie_rating_recovery (
    ranking_id uuid not null,
    round_id uuid not null,
    author_id uuid not null,
    score integer,
    created_at timestamptz not null,
    updated_at timestamptz,
    removed_at timestamptz not null,
    primary key (ranking_id, round_id, author_id),
    foreign key (ranking_id, round_id)
        references ranking_movie_round (ranking_id, round_id) on delete cascade,
    foreign key (ranking_id, author_id)
        references ranking_author_identity (ranking_id, author_id) on delete cascade
);
create index ranking_movie_rating_recovery_expiry_idx on ranking_movie_rating_recovery(removed_at);

-- Any new live rating, including a permitted copy, supersedes an earlier recovery.
create function supersede_own_rating_recovery() returns trigger language plpgsql as $$
begin
    delete from ranking_movie_rating_recovery
       where ranking_id=new.ranking_id and round_id=new.round_id and author_id=new.author_id;
    return null;
end;
$$;
create trigger live_rating_supersedes_recovery after insert on ranking_movie_rating
for each row execute function supersede_own_rating_recovery();

-- The invoker trigger also needs this DML on ordinary live-rating writes.
do $$
begin
    if exists (select 1 from pg_catalog.pg_roles where rolname = 'moviemux_runtime') then
        grant select, insert, update, delete on table ranking_movie_rating_recovery to moviemux_runtime;
    else
        raise notice 'Role moviemux_runtime is absent; V24 runtime grants not applied (no role created).';
    end if;
end;
$$;
