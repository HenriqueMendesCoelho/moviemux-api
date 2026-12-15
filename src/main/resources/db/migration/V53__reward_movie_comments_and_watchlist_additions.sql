alter table progression_claim
    drop constraint progression_claim_event_kind_check,
    drop constraint progression_claim_units_check,
    add constraint progression_claim_reward_check check (
        (event_kind='MOVIE_RATING' and units in (0,100,200))
        or (event_kind='MOVIE_INCLUSION' and units in (0,30,60))
        or (event_kind='EPISODE_RATING' and units in (0,30,60))
        or (event_kind='MOVIE_COMMENT' and units in (0,50,100))
        or (event_kind='WATCHLIST_ADDITION' and units in (0,30,60))
    );

-- Reserve historical actions without awarding XP retroactively.
insert into progression_claim(account_id,event_kind,item_id,units,policy_version)
select a.account_id,'MOVIE_COMMENT',e.movie_id,0,'xp-v2'
from (
    select ranking_id,round_id,author_id,comment from ranking_movie_rating
    union all
    select ranking_id,round_id,author_id,comment from ranking_movie_rating_recovery
) r
join ranking_author_identity a on a.ranking_id=r.ranking_id and a.author_id=r.author_id
join ranking_movie_round m on m.ranking_id=r.ranking_id and m.round_id=r.round_id
join ranking_movie_entry e on e.ranking_id=m.ranking_id and e.entry_id=m.entry_id
where a.account_id is not null and r.comment ~ '[^[:space:]]'
on conflict do nothing;

insert into progression_claim(account_id,event_kind,item_id,units,policy_version)
select w.user_id,'WATCHLIST_ADDITION',(repeat('0',16)||lpad(to_hex(i.movie_id),16,'0'))::uuid,0,'xp-v2'
from movie_wishlist_user_wishlist i join user_wishlist w on w.id=i.wishlist_id
where i.movie_id>0
on conflict do nothing;
