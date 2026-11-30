-- Durable private acknowledgment; not an award, an XP change, or a new privilege.
alter table progression_account
    add column acknowledged_level_badge integer,
    add column acknowledged_legacy_badge boolean not null default false,
    add constraint progression_account_acknowledged_level_badge_ck check (
      acknowledged_level_badge is null
      or (acknowledged_level_badge between 10 and 100 and acknowledged_level_badge % 10 = 0)
      or (acknowledged_level_badge between 200 and 1000 and acknowledged_level_badge % 100 = 0)
    );
