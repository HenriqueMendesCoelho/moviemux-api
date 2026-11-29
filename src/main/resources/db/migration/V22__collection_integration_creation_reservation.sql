-- A create request is not safely idempotent at Discord. Persist a reservation before dispatch.
alter table collection_integration_refresh add column creation_claim uuid;

create or replace function queue_collection_integration_round(scope_id uuid, changed_round uuid) returns void
language plpgsql as $$
begin
    insert into collection_integration_refresh(ranking_id,provider,revision,round_id)
    select i.ranking_id,i.provider,i.revision,r.round_id
    from collection_integration i join ranking_movie_round r on r.ranking_id=i.ranking_id
    where i.ranking_id=scope_id and r.round_id=changed_round and i.provider='DISCORD'
    on conflict(ranking_id,provider,revision,round_id) do update
       set generation=collection_integration_refresh.generation+1,
           attempts=case when collection_integration_refresh.creation_claim is null then 0 else collection_integration_refresh.attempts end,
           due_at=case when collection_integration_refresh.creation_claim is null then clock_timestamp() else collection_integration_refresh.due_at end;
end;
$$;

-- Ownership changes must not silently retain a third party's destination.
create function disconnect_collection_integrations_on_transfer() returns trigger
language plpgsql as $$
begin
    if new.owner_user_id is distinct from old.owner_user_id then
        delete from collection_integration where ranking_id=new.id;
    end if;
    return null;
end;
$$;
create trigger collection_integrations_owner_transfer
after update of owner_user_id on ranking
for each row execute function disconnect_collection_integrations_on_transfer();
