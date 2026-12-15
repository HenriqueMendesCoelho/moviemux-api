alter table progression_account
    drop constraint progression_account_navigation_units_check,
    add constraint progression_account_navigation_units_check
        check (navigation_units between 0 and 100000);
