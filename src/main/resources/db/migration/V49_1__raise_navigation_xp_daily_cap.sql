-- V30 accounted for navigation in XP tenths because each award was one unit.
-- Preserve those same-day units and all existing lifetime XP and claims.
alter table progression_account
    drop constraint progression_account_navigation_units_check,
    add constraint progression_account_navigation_units_check
        check (navigation_units between 0 and 1000);
