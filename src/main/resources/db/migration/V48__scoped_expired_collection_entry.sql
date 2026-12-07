-- Narrow runtime primitive. No data is removed by migration itself.
-- Bind the function to this migration's schema, rather than caller search_path.
do $migration$
declare target_schema text := current_schema();
begin
    execute format($ddl$
        create function %I.expire_collection_entry_if_due(scope_id uuid, target_entry uuid)
        returns boolean language plpgsql security definer
        set search_path = pg_catalog, %I, pg_temp
        as $body$
        begin
            if lock_legacy_board_phase() <> 'ACTIVE' then return false; end if;
            perform 1 from ranking where id=scope_id for update;
            if not found then return false; end if;
            perform 1 from ranking_movie_entry where ranking_id=scope_id and entry_id=target_entry
              and removed_at is not null and removed_at <= clock_timestamp()-interval '24 hours' for update;
            if not found then return false; end if;
            update legacy_ranking_migration set replay_closed_at=coalesce(replay_closed_at,clock_timestamp())
              where ranking_id=scope_id and replay_closed_at is null and exists(
                select 1 from legacy_ranking_movie_map m
                where m.ranking_id=scope_id and m.live_entry_id=target_entry);
            update legacy_ranking_movie_map set live_entry_id=null,live_round_id=null,purged_at=clock_timestamp()
              where ranking_id=scope_id and live_entry_id=target_entry;
            -- Deferred provenance validation must run within this narrow definer scope,
            -- not at commit as the restricted application role.
            set constraints legacy_ranking_map_requires_closed_replay immediate;
            set constraints legacy_ranking_map_requires_closed_replay deferred;
            delete from ranking_movie_rating n using ranking_movie_round r
              where n.ranking_id=r.ranking_id and n.round_id=r.round_id
                and r.ranking_id=scope_id and r.entry_id=target_entry;
            delete from ranking_movie_round where ranking_id=scope_id and entry_id=target_entry;
            delete from ranking_movie_entry where ranking_id=scope_id and entry_id=target_entry;
            if not found then raise exception 'Expired entry state changed'; end if;
            return true;
        end;
        $body$
    $ddl$,target_schema,target_schema);
    execute format('revoke all on function %I.expire_collection_entry_if_due(uuid,uuid) from public',target_schema);
    if exists(select 1 from pg_catalog.pg_roles where rolname='moviemux_runtime') then
        execute format('grant execute on function %I.expire_collection_entry_if_due(uuid,uuid) to moviemux_runtime',target_schema);
    end if;
end;
$migration$;
