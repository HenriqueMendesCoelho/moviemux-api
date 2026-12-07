-- Backward-compatible presentation settings; no provider requests, rotation or queue replay.
alter table collection_integration
    add column role_id varchar(20) check (role_id is null or role_id ~ '^[0-9]{17,20}$'),
    add column bot_name varchar(80) check (bot_name is null or
        (length(bot_name) between 1 and 80 and length(btrim(bot_name)) > 0));
-- A nullable captured role proves a NEW round's automatic queue provenance. Existing rows
-- and manual history/backfill remain null. If role configuration changes, the old role
-- will not be pinged, nor will the new role receive an outdated notification.
alter table collection_integration_refresh
    add column mention_role_id varchar(20) check (mention_role_id is null or mention_role_id ~ '^[0-9]{17,20}$');

create or replace function queue_collection_integration_round_change() returns trigger
language plpgsql as $$
begin
    perform queue_collection_integration_round(new.ranking_id,new.round_id);
    if TG_OP='INSERT' and current_legacy_board_phase()='ACTIVE' then
        update collection_integration_refresh q
        set mention_role_id=i.role_id
        from collection_integration i
        where q.ranking_id=new.ranking_id and q.round_id=new.round_id
          and q.provider='DISCORD' and i.ranking_id=q.ranking_id
          and i.provider=q.provider and i.revision=q.revision;
    end if;
    return null;
end;
$$;

-- A remove/restore is an edit, never a new notification, even before the first dispatch.
create or replace function queue_collection_integration_entry_change() returns trigger
language plpgsql as $$
declare item record;
begin
    if new.removed_at is not distinct from old.removed_at then return null; end if;
    for item in select round_id from ranking_movie_round where ranking_id=new.ranking_id and entry_id=new.entry_id
    loop
        perform queue_collection_integration_round(new.ranking_id,item.round_id);
        update collection_integration_refresh set mention_role_id=null
        where ranking_id=new.ranking_id and provider='DISCORD' and round_id=item.round_id;
    end loop;
    return null;
end;
$$;

do $$
begin
    if exists(select 1 from pg_catalog.pg_roles where rolname='moviemux_runtime') then
        grant select(role_id,bot_name), update(role_id,bot_name) on collection_integration to moviemux_runtime;
        grant select(mention_role_id), update(mention_role_id) on collection_integration_refresh to moviemux_runtime;
    else
        raise notice 'Role moviemux_runtime absent; V49 grants not applied (no role created).';
    end if;
end;
$$;
