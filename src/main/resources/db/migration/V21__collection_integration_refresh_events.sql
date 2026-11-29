-- Coalesce transactional contextual changes; no provider calls or legacy board writes.
create function queue_collection_integration_round(scope_id uuid, changed_round uuid) returns void
language sql
begin atomic
    insert into collection_integration_refresh(ranking_id,provider,revision,round_id)
    select i.ranking_id,i.provider,i.revision,r.round_id
    from collection_integration i join ranking_movie_round r on r.ranking_id=i.ranking_id
    where i.ranking_id=scope_id and r.round_id=changed_round and i.provider='DISCORD'
    on conflict(ranking_id,provider,revision,round_id) do update
       set generation=collection_integration_refresh.generation+1,attempts=0,due_at=clock_timestamp();
end;
create function queue_collection_integration_rating_change() returns trigger
language plpgsql as $$
begin
    if TG_OP='DELETE' then
        perform queue_collection_integration_round(old.ranking_id,old.round_id);
    else
        perform queue_collection_integration_round(new.ranking_id,new.round_id);
    end if;
    return null;
end;
$$;
create trigger collection_integration_rating_change
after insert or update or delete on ranking_movie_rating
for each row execute function queue_collection_integration_rating_change();

create function queue_collection_integration_round_change() returns trigger
language plpgsql as $$
begin
    perform queue_collection_integration_round(new.ranking_id,new.round_id);
    return null;
end;
$$;
create trigger collection_integration_round_change
after insert or update of revealed,description on ranking_movie_round
for each row execute function queue_collection_integration_round_change();

-- Removal and restoration refresh existing round messages. Purge removes pending work and mappings via FK.
create function queue_collection_integration_entry_change() returns trigger
language plpgsql as $$
declare item record;
begin
    if new.removed_at is not distinct from old.removed_at then return null; end if;
    for item in select round_id from ranking_movie_round where ranking_id=new.ranking_id and entry_id=new.entry_id
    loop
        perform queue_collection_integration_round(new.ranking_id,item.round_id);
    end loop;
    return null;
end;
$$;
create trigger collection_integration_entry_change
after update of removed_at on ranking_movie_entry
for each row execute function queue_collection_integration_entry_change();
