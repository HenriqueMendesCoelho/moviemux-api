-- New relationships only, with no historical fan-out.
alter table account_notification drop constraint account_notification_kind_ck;
alter table account_notification drop constraint account_notification_scope_ck;
alter table account_notification add constraint account_notification_kind_ck
  check (kind in ('COLLECTION_MOVIE_ADDED','RECOMMENDATION_RECEIVED','FRIENDSHIP_REQUESTED','WATCHLIST_MOVIE_ADDED','WATCHLIST_FOLLOWED'));
alter table account_notification add constraint account_notification_scope_ck
  check ((kind in ('COLLECTION_MOVIE_ADDED','WATCHLIST_MOVIE_ADDED','WATCHLIST_FOLLOWED'))=(scope_id is not null));
alter table account_notification add constraint account_notification_watchlist_follow_target_ck
  check (kind<>'WATCHLIST_FOLLOWED' or scope_id=target_id);
create index account_notification_watchlist_follow_idx on account_notification(scope_id,event_id)
  where kind='WATCHLIST_FOLLOWED';

create function notify_wishlist_followed() returns trigger language plpgsql as $$
begin
  insert into account_notification(account_id,kind,scope_id,event_id,target_id,created_at)
  select w.user_id,'WATCHLIST_FOLLOWED',w.id,new.follower_id,w.id,new.created_at
  from user_wishlist w
  join user_statistics owner on owner.user_id=w.user_id and owner.consecutive_failed_login_attempts<10
  join user_statistics follower on follower.user_id=new.follower_id and follower.consecutive_failed_login_attempts<10
  where w.id=new.wishlist_id and w.shareable and w.user_id<>new.follower_id
  on conflict do nothing;
  return null;
end;
$$;
create trigger account_notification_wishlist_followed after insert on user_wishlist_follow
for each row execute function notify_wishlist_followed();

create or replace function delete_wishlist_follow_notices() returns trigger language plpgsql as $$
begin
  delete from account_notification
  where scope_id=old.wishlist_id and
    ((kind='WATCHLIST_MOVIE_ADDED' and account_id=old.follower_id)
      or (kind='WATCHLIST_FOLLOWED' and event_id=old.follower_id));
  return null;
end;
$$;
