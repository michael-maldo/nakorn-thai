create table testimonial_settings (
    restaurant_id smallint primary key references restaurant_settings(id),
    enabled boolean not null default false,
    maximum integer not null default 3 check (maximum in (3, 6, 9)),
    ordering text not null default 'NEWEST_SELECTED' check (ordering in ('NEWEST_SELECTED','ROTATE')),
    version bigint not null default 0
);
insert into testimonial_settings (restaurant_id) values (1);

create table customer_testimonial (
    id uuid primary key,
    restaurant_id smallint not null references testimonial_settings(restaurant_id),
    source text not null check (source = 'DIRECT_CUSTOMER'),
    wording text not null check (length(btrim(wording)) between 1 and 1500),
    display_name text not null check (length(btrim(display_name)) between 1 and 80),
    permission_reference text not null check (permission_reference ~ '^[A-Za-z0-9][A-Za-z0-9._-]{0,79}$'),
    permission_granted_on date not null,
    permission_until date not null check (permission_until >= permission_granted_on),
    created_at timestamptz not null,
    selected_at timestamptz,
    withdrawn_at timestamptz,
    check (withdrawn_at is null or selected_at is null)
);
create index customer_testimonial_retention on customer_testimonial (permission_until);

create table testimonial_audit (
    id bigint generated always as identity primary key,
    restaurant_id smallint not null references testimonial_settings(restaurant_id),
    testimonial_id uuid,
    action text not null check (action in ('CREATED','SELECTED','DESELECTED','WITHDRAWN','DELETED','EXPIRED_PURGED','SETTINGS')),
    actor text not null,
    occurred_at timestamptz not null,
    enabled boolean,
    maximum integer,
    ordering text
);
create index testimonial_audit_retention on testimonial_audit (occurred_at);
