-- Empty provider-scoped storage. No credential or outbound operation in Flyway.
create table collection_integration (
    ranking_id uuid not null references ranking (id) on delete cascade,
    provider varchar(32) not null check (provider ~ '^[A-Z][A-Z0-9_]{0,31}$'),
    revision uuid not null,
    encrypted_secret bytea not null check (octet_length(encrypted_secret) between 28 and 512),
    configured_at timestamptz not null default clock_timestamp(),
    primary key (ranking_id, provider),
    unique (ranking_id, provider, revision)
);

-- Each mapping belongs to one integration revision and contextual round.
create table collection_integration_message (
    ranking_id uuid not null,
    provider varchar(32) not null,
    revision uuid not null,
    round_id uuid not null,
    remote_message_id varchar(64) not null check (length(remote_message_id) > 0),
    primary key (ranking_id, provider, revision, round_id),
    foreign key (ranking_id, provider, revision)
        references collection_integration (ranking_id, provider, revision) on delete cascade,
    foreign key (ranking_id, round_id) references ranking_movie_round (ranking_id, round_id) on delete cascade,
    unique (ranking_id, provider, revision, remote_message_id)
);

-- Coalesced dirty work. The generation protects against an older delivery completing after a newer action.
create table collection_integration_refresh (
    ranking_id uuid not null,
    provider varchar(32) not null,
    revision uuid not null,
    round_id uuid not null,
    generation bigint not null default 1 check (generation > 0),
    attempts integer not null default 0 check (attempts between 0 and 8),
    due_at timestamptz not null default clock_timestamp(),
    primary key (ranking_id, provider, revision, round_id),
    foreign key (ranking_id, provider, revision)
        references collection_integration (ranking_id, provider, revision) on delete cascade,
    foreign key (ranking_id, round_id) references ranking_movie_round (ranking_id, round_id) on delete cascade
);
create index collection_integration_refresh_due_idx on collection_integration_refresh (due_at)
    where attempts < 8;
