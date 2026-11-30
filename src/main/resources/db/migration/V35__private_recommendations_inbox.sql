create table recommendation_message (
 id uuid primary key,
 sender_id uuid not null references "user"(id) on delete cascade,
 recipient_id uuid not null references "user"(id) on delete cascade,
 media_type varchar(5) not null check(media_type in ('MOVIE','TV')),
 tmdb_id integer not null check(tmdb_id>0),
 title varchar(150) not null check(char_length(title)>0),
 poster_path varchar(160) check(poster_path is null or poster_path ~ '^/[A-Za-z0-9_-]{1,150}[.](jpg|jpeg|png|webp)$'),
 message varchar(500),
 created_at timestamptz not null default clock_timestamp(),
 recipient_read_at timestamptz,
 response varchar(500),
 responded_at timestamptz,
 sender_read_at timestamptz,
 check(sender_id<>recipient_id),
 check(message is null or char_length(message)>0),
 check(response is null or char_length(response)>0),
 check((response is null)=(responded_at is null)),
 check(sender_read_at is null or response is not null)
);
create index recommendation_inbox_idx on recommendation_message(recipient_id,created_at desc,id desc);
create index recommendation_outbox_idx on recommendation_message(sender_id,created_at desc,id desc);
create index recommendation_rate_idx on recommendation_message(sender_id,recipient_id,created_at);
do $$
begin
 if exists(select 1 from pg_catalog.pg_roles where rolname='moviemux_runtime') then
   grant select,insert,update on table recommendation_message to moviemux_runtime;
 else
   raise notice 'Role moviemux_runtime is absent; V35 grants not applied (no role created).';
 end if;
end;
$$;
