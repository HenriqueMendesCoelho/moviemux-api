-- New independent collection reveal grants. Existing history and grants remain intact.
alter table ranking_membership_grant drop constraint ranking_membership_grant_capability_check;
alter table ranking_membership_grant add constraint ranking_membership_grant_capability_check
    check (capability in ('READ','RATE_OWN','ADD_ENTRY','REMOVE_OWN_ENTRY','REMOVE_ENTRY',
        'INVITE_MEMBER','MANAGE_MEMBERS','REVEAL_OWN_ENTRY','REVEAL_ENTRY'));

-- One-time own reveal default for existing active contributors only.
insert into ranking_membership_grant(ranking_id,user_id,capability)
select m.ranking_id,m.user_id,'REVEAL_OWN_ENTRY'
from ranking_membership m join ranking r on r.id=m.ranking_id
where m.active and r.owner_user_id<>m.user_id
  and exists (select 1 from ranking_membership_grant g where g.ranking_id=m.ranking_id and g.user_id=m.user_id and g.capability='READ')
  and exists (select 1 from ranking_membership_grant g where g.ranking_id=m.ranking_id and g.user_id=m.user_id and g.capability='ADD_ENTRY')
on conflict do nothing;

-- Existing full-capability member (admin preset equivalent) receives both, once.
insert into ranking_membership_grant(ranking_id,user_id,capability)
select m.ranking_id,m.user_id,'REVEAL_ENTRY'
from ranking_membership m join ranking r on r.id=m.ranking_id
where m.active and r.owner_user_id<>m.user_id
  and 7=(select count(*) from ranking_membership_grant g where g.ranking_id=m.ranking_id and g.user_id=m.user_id
      and g.capability in ('READ','RATE_OWN','ADD_ENTRY','REMOVE_OWN_ENTRY','REMOVE_ENTRY','INVITE_MEMBER','MANAGE_MEMBERS'))
on conflict do nothing;
