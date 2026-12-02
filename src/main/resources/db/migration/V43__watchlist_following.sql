-- Additive follow relationship; no historical notification fan-out.
create table user_wishlist_follow (
    wishlist_id uuid not null references user_wishlist(id) on delete cascade,
    follower_id uuid not null references "user"(id) on delete cascade,
    muted boolean not null default false,
    created_at timestamptz not null default statement_timestamp(),
    primary key(wishlist_id,follower_id)
);
create index user_wishlist_follow_account_idx
    on user_wishlist_follow(follower_id,created_at desc,wishlist_id desc);
create index user_wishlist_follow_notify_idx
    on user_wishlist_follow(wishlist_id,follower_id) where not muted;

alter table account_notification add column media_id bigint;
alter table account_notification drop constraint account_notification_kind_ck;
alter table account_notification drop constraint account_notification_scope_ck;
alter table account_notification add constraint account_notification_kind_ck
    check (kind in ('COLLECTION_MOVIE_ADDED','RECOMMENDATION_RECEIVED','FRIENDSHIP_REQUESTED','WATCHLIST_MOVIE_ADDED'));
alter table account_notification add constraint account_notification_scope_ck
    check ((kind in ('COLLECTION_MOVIE_ADDED','WATCHLIST_MOVIE_ADDED'))=(scope_id is not null));
alter table account_notification add constraint account_notification_watchlist_media_ck
    check ((kind='WATCHLIST_MOVIE_ADDED')=(media_id is not null));
alter table account_notification add constraint account_notification_watchlist_target_ck
    check (kind<>'WATCHLIST_MOVIE_ADDED' or scope_id=target_id);
create index account_notification_watchlist_media_idx on account_notification(scope_id,media_id)
    where kind='WATCHLIST_MOVIE_ADDED';

-- Called once for each actual new membership, not for ordering updates.
create function notify_wishlist_movie_added() returns trigger language plpgsql as $$
declare movie_event uuid := gen_random_uuid();
begin
    insert into account_notification(account_id,kind,scope_id,event_id,target_id,created_at,media_id)
    select f.follower_id,'WATCHLIST_MOVIE_ADDED',w.id,movie_event,w.id,statement_timestamp(),new.movie_id
    from user_wishlist w
    join user_wishlist_follow f on f.wishlist_id=w.id and f.follower_id<>w.user_id and not f.muted
    join user_statistics s on s.user_id=f.follower_id and s.consecutive_failed_login_attempts<10
    where w.id=new.wishlist_id and w.shareable
    on conflict do nothing;
    return null;
end;
$$;
create trigger account_notification_wishlist_movie_added after insert on movie_wishlist_user_wishlist
for each row execute function notify_wishlist_movie_added();

-- Removal invalidates old notices even if the same movie is later added again.
create function delete_wishlist_movie_notices() returns trigger language plpgsql as $$
begin
    delete from account_notification
    where kind='WATCHLIST_MOVIE_ADDED' and scope_id=old.wishlist_id and media_id=old.movie_id;
    return null;
end;
$$;
create trigger account_notification_wishlist_movie_removed after delete on movie_wishlist_user_wishlist
for each row execute function delete_wishlist_movie_notices();

-- Unfollowing, deleting the list, or revoking sharing invalidates old notices.
create function delete_wishlist_follow_notices() returns trigger language plpgsql as $$
begin
    delete from account_notification
    where kind='WATCHLIST_MOVIE_ADDED' and scope_id=old.wishlist_id and account_id=old.follower_id;
    return null;
end;
$$;
create trigger account_notification_wishlist_follow_removed after delete on user_wishlist_follow
for each row execute function delete_wishlist_follow_notices();

create function revoke_wishlist_follows() returns trigger language plpgsql as $$
begin
    delete from user_wishlist_follow where wishlist_id=new.id;
    return null;
end;
$$;
create trigger wishlist_sharing_revoked after update of shareable on user_wishlist
for each row when(old.shareable and not new.shareable) execute function revoke_wishlist_follows();

do $$
begin
 if exists(select 1 from pg_catalog.pg_roles where rolname='moviemux_runtime') then
    grant select,insert,update,delete on user_wishlist_follow to moviemux_runtime;
 else
    raise notice 'Role moviemux_runtime absent; V43 grants not applied (no role created).';
 end if;
end;
$$;
