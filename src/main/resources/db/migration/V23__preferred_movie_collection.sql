-- One user-selected default collection per account. Existing accounts remain unset.
create table user_preferred_movie_collection (
    user_id uuid primary key references "user"(id) on delete cascade,
    ranking_id uuid not null references ranking(id) on delete cascade
);
create index user_preferred_movie_collection_ranking_idx on user_preferred_movie_collection(ranking_id);
