-- Additive, no historical fan-out. Store only scoped event references, not message content.
create table account_notification (
    id uuid primary key default gen_random_uuid(),
    account_id uuid not null references "user"(id) on delete cascade,
    kind varchar(32) not null,
    scope_id uuid,
    event_id uuid not null,
    target_id uuid not null,
    created_at timestamptz not null,
    read_at timestamptz,
    constraint account_notification_kind_ck check (kind in
      ('COLLECTION_MOVIE_ADDED','RECOMMENDATION_RECEIVED','FRIENDSHIP_REQUESTED')),
    constraint account_notification_scope_ck check ((kind='COLLECTION_MOVIE_ADDED')=(scope_id is not null))
);
create unique index account_notification_scoped_event_idx on account_notification(account_id,kind,scope_id,event_id) where scope_id is not null;
create unique index account_notification_unscoped_event_idx on account_notification(account_id,kind,event_id) where scope_id is null;
create index account_notification_recent_idx on account_notification(account_id,created_at desc,id desc);
create index account_notification_unread_idx on account_notification(account_id,created_at desc,id desc) where read_at is null;
create index account_notification_expiry_idx on account_notification(created_at,id);

create function notify_new_collection_movie() returns trigger language plpgsql as $$
begin
    if new.removed_at is not null then return null; end if;
    -- The offline legacy importer copies the canonical historical creation timestamp;
    -- an ordinary contextual addition has its own fresh clock_timestamp().
    if exists(select 1 from movie historic where historic.id=new.movie_id
        and historic.created_at=new.created_at) then return null; end if;
    insert into account_notification(account_id,kind,scope_id,event_id,target_id,created_at)
    select m.user_id,'COLLECTION_MOVIE_ADDED',new.ranking_id,new.entry_id,new.entry_id,new.created_at
    from ranking r
    join ranking_author_identity a on a.ranking_id=r.id and a.author_id=new.added_by_author_id
    join ranking_membership m on m.ranking_id=r.id and m.active and m.user_id<>a.account_id
    join user_statistics s on s.user_id=m.user_id and s.consecutive_failed_login_attempts<10
    where r.id=new.ranking_id and r.archived_at is null
      and (r.owner_user_id=m.user_id or exists(
        select 1 from ranking_membership_grant g
        where g.ranking_id=r.id and g.user_id=m.user_id and g.capability='READ'))
    on conflict do nothing;
    return null;
end;
$$;
create trigger account_notification_new_collection_movie after insert on ranking_movie_entry
for each row execute function notify_new_collection_movie();

create function notify_inbound_recommendation() returns trigger language plpgsql as $$
begin
    insert into account_notification(account_id,kind,event_id,target_id,created_at)
    select new.recipient_id,'RECOMMENDATION_RECEIVED',new.id,new.id,new.created_at
    from user_statistics s where s.user_id=new.recipient_id and s.consecutive_failed_login_attempts<10
    on conflict do nothing;
    return null;
end;
$$;
create trigger account_notification_inbound_recommendation after insert on recommendation_message
for each row execute function notify_inbound_recommendation();

create function notify_new_friendship_request() returns trigger language plpgsql as $$
begin
    insert into account_notification(account_id,kind,event_id,target_id,created_at)
    select s.user_id,'FRIENDSHIP_REQUESTED',new.id,p.id,new.requested_at
    from friendship_pair p join user_statistics s on
      s.user_id=case when p.low_id=new.requester_id then p.high_id else p.low_id end
    where p.id=new.pair_id and new.requester_id in(p.low_id,p.high_id)
      and p.state='PENDING' and p.requested_by=new.requester_id and p.requested_at=new.requested_at
      and not p.low_blocked and not p.high_blocked and s.consecutive_failed_login_attempts<10
    on conflict do nothing;
    return null;
end;
$$;
create trigger account_notification_new_friendship_request after insert on friendship_request_event
for each row execute function notify_new_friendship_request();

do $$
begin
 if exists(select 1 from pg_catalog.pg_roles where rolname='moviemux_runtime') then
    grant select,insert,update,delete on account_notification to moviemux_runtime;
 else
    raise notice 'Role moviemux_runtime absent; V41 grants not applied (no role created).';
 end if;
end;
$$;
