-- Optional scope-specific comments. Existing scores and role grants are unchanged.
alter table tv_series_rating add column comment text check (char_length(comment)<=500);
alter table tv_season_rating add column comment text check (char_length(comment)<=500);
alter table tv_episode_rating add column comment text check (char_length(comment)<=500);
