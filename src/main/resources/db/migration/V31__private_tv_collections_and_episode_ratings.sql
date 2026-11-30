-- TV collections never share film ranking rows or route identities.
alter table tv_season_catalog add column episodes_synced_at timestamp with time zone;
create table tv_collection (
    id uuid primary key,
    owner_user_id uuid not null references "user"(id),
    name varchar(120) not null check(char_length(name)>0),
    admission varchar(10) not null check(admission in ('OPEN','INVITATION')),
    owner_membership_active boolean not null default true check(owner_membership_active),
    created_at timestamp with time zone not null
);
create table tv_collection_membership (
    collection_id uuid not null references tv_collection(id),
    user_id uuid not null references "user"(id),
    membership_id uuid not null unique,
    active boolean not null,
    created_at timestamp with time zone not null,
    primary key(collection_id,user_id),
    unique(collection_id,user_id,active)
);
alter table tv_collection add constraint tv_collection_owner_membership_fk
    foreign key(id,owner_user_id,owner_membership_active)
    references tv_collection_membership(collection_id,user_id,active) deferrable initially deferred;
create index tv_membership_user_idx on tv_collection_membership(user_id,active,collection_id);
create index tv_collection_owner_idx on tv_collection(owner_user_id);
create table tv_collection_grant (
    collection_id uuid not null,
    user_id uuid not null,
    capability varchar(32) not null check(capability in ('READ','RATE_OWN','ADD_ENTRY','INVITE_MEMBER','REVEAL_OWN_ENTRY','REVEAL_ENTRY')),
    primary key(collection_id,user_id,capability),
    foreign key(collection_id,user_id) references tv_collection_membership(collection_id,user_id)
);
create table tv_collection_invitation (
    invitation_id uuid primary key,
    collection_id uuid not null references tv_collection(id),
    issuer_user_id uuid not null references "user"(id) on delete cascade,
    invitee_user_id uuid not null references "user"(id) on delete cascade,
    issued_at timestamp with time zone not null,
    expires_at timestamp with time zone not null check(expires_at>issued_at),
    consumed_at timestamp with time zone,
    revoked_at timestamp with time zone,
    check(issuer_user_id<>invitee_user_id),
    check(consumed_at is null or revoked_at is null)
);
create unique index tv_invitation_open_uk on tv_collection_invitation(collection_id,invitee_user_id)
    where consumed_at is null and revoked_at is null;
create index tv_invitation_incoming_idx on tv_collection_invitation(invitee_user_id,expires_at,invitation_id);
create table tv_collection_entry (
    collection_id uuid not null references tv_collection(id),
    entry_id uuid not null,
    series_id uuid not null references tv_series_catalog(id),
    creator_user_id uuid not null,
    created_at timestamp with time zone not null,
    primary key(collection_id,entry_id),
    unique(collection_id,series_id),
    unique(collection_id,entry_id,series_id),
    foreign key(collection_id,creator_user_id) references tv_collection_membership(collection_id,user_id)
);
create table tv_episode_disclosure (
    collection_id uuid not null,
    entry_id uuid not null,
    series_id uuid not null,
    episode_id uuid not null,
    revealed boolean not null,
    primary key(collection_id,entry_id,episode_id),
    foreign key(collection_id,entry_id,series_id) references tv_collection_entry(collection_id,entry_id,series_id),
    foreign key(series_id,episode_id) references tv_episode_catalog(series_id,id)
);
create table tv_episode_rating (
    collection_id uuid not null,
    entry_id uuid not null,
    series_id uuid not null,
    episode_id uuid not null,
    user_id uuid not null,
    score smallint not null check(score between 0 and 10),
    created_at timestamp with time zone not null,
    updated_at timestamp with time zone not null,
    primary key(collection_id,entry_id,episode_id,user_id),
    foreign key(collection_id,entry_id,series_id) references tv_collection_entry(collection_id,entry_id,series_id),
    foreign key(series_id,episode_id) references tv_episode_catalog(series_id,id),
    foreign key(collection_id,user_id) references tv_collection_membership(collection_id,user_id)
);
do $$
begin
    if exists(select 1 from pg_catalog.pg_roles where rolname='moviemux_runtime') then
        grant select,insert,update on tv_collection,tv_collection_invitation,tv_episode_disclosure,tv_episode_rating to moviemux_runtime;
        grant select,insert on tv_collection_membership,tv_collection_entry to moviemux_runtime;
        grant select,insert,delete on tv_collection_grant to moviemux_runtime;
    else
        raise notice 'Role moviemux_runtime is absent; V31 TV collection grants not applied (no role created).';
    end if;
end;
$$;
