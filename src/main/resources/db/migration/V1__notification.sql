create table notifications (
    id uuid primary key,
    notification_id varchar(64) not null unique,
    merchant_id varchar(128) not null,
    event_id varchar(64) not null,
    event_type varchar(64) not null,
    channel varchar(16) not null,
    recipient varchar(255) not null,
    subject varchar(255) not null,
    status varchar(16) not null,
    created_at timestamptz not null,
    sent_at timestamptz
);

create index idx_notifications_merchant_created on notifications (merchant_id, created_at);

create table processed_events (
    event_id varchar(64) primary key,
    processed_at timestamptz not null
);
