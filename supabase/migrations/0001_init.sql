-- =============================================================
-- SyncStream — Adım 1: Temel Şema
-- users, rooms, room_members, customizations
-- Supabase (PostgreSQL 15+). Auth: Supabase Auth (auth.users) üzerine
-- public.users profil tablosu bağlanır.
-- =============================================================

-- Gerekli uzantılar
create extension if not exists "pgcrypto";

-- -------------------------------------------------------------
-- users: auth.users'a 1-1 bağlı uygulama profili
-- -------------------------------------------------------------
create table if not exists public.users (
    id            uuid primary key references auth.users (id) on delete cascade,
    username      text not null unique check (char_length(username) between 3 and 24),
    display_name  text,
    avatar_url    text,
    coins         integer not null default 0 check (coins >= 0), -- özelleştirme satın alımı için sanal para
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now()
);

-- -------------------------------------------------------------
-- rooms: dinleme odaları
-- Oynatıcı durumu (state sync) SignalR/in-memory'de tutulur;
-- burada yalnızca kalıcı meta veri + son bilinen durum saklanır.
-- -------------------------------------------------------------
create table if not exists public.rooms (
    id               uuid primary key default gen_random_uuid(),
    code             text not null unique,                -- katılım kodu (örn. 6 haneli)
    name             text not null check (char_length(name) between 1 and 64),
    owner_id         uuid not null references public.users (id) on delete cascade,
    is_public        boolean not null default true,
    max_members      integer not null default 16 check (max_members between 2 and 100),
    -- Son bilinen oynatıcı durumu (yeniden bağlanma / geç katılım için)
    current_video_id text,                                -- YouTube video ID (içerik değil, sadece referans)
    playback_state   text not null default 'IDLE'
                     check (playback_state in ('IDLE','PLAYING','PAUSED','AD_WAIT')),
    position_seconds double precision not null default 0,
    state_updated_at timestamptz not null default now(),
    created_at       timestamptz not null default now()
);

create index if not exists rooms_owner_idx on public.rooms (owner_id);
create index if not exists rooms_public_idx on public.rooms (is_public) where is_public;

-- -------------------------------------------------------------
-- room_members: oda üyelikleri
-- -------------------------------------------------------------
create table if not exists public.room_members (
    room_id    uuid not null references public.rooms (id) on delete cascade,
    user_id    uuid not null references public.users (id) on delete cascade,
    role       text not null default 'member' check (role in ('owner','moderator','member')),
    joined_at  timestamptz not null default now(),
    primary key (room_id, user_id)
);

create index if not exists room_members_user_idx on public.room_members (user_id);

-- -------------------------------------------------------------
-- customizations: satın alınabilir emoji / tema / renk / öncelikli şarkı hakkı
-- + user_customizations: kullanıcının sahip oldukları
-- -------------------------------------------------------------
create table if not exists public.customizations (
    id          uuid primary key default gen_random_uuid(),
    kind        text not null check (kind in ('emoji','theme','color','priority_song')),
    slug        text not null unique,          -- örn. 'theme-neon', 'emoji-fire'
    title       text not null,
    payload     jsonb not null default '{}',   -- tema renkleri, emoji unicode vb.
    price_coins integer not null check (price_coins >= 0),
    is_active   boolean not null default true,
    created_at  timestamptz not null default now()
);

create table if not exists public.user_customizations (
    user_id          uuid not null references public.users (id) on delete cascade,
    customization_id uuid not null references public.customizations (id) on delete cascade,
    purchased_at     timestamptz not null default now(),
    is_equipped      boolean not null default false,
    primary key (user_id, customization_id)
);

-- -------------------------------------------------------------
-- updated_at tetikleyicisi
-- -------------------------------------------------------------
create or replace function public.set_updated_at()
returns trigger language plpgsql as $$
begin
    new.updated_at := now();
    return new;
end $$;

drop trigger if exists users_set_updated_at on public.users;
create trigger users_set_updated_at
    before update on public.users
    for each row execute function public.set_updated_at();

-- -------------------------------------------------------------
-- Row Level Security
-- -------------------------------------------------------------
alter table public.users               enable row level security;
alter table public.rooms               enable row level security;
alter table public.room_members        enable row level security;
alter table public.customizations      enable row level security;
alter table public.user_customizations enable row level security;

-- users: herkes profil okuyabilir, yalnızca sahibi güncelleyebilir
create policy users_select on public.users
    for select using (true);
create policy users_update on public.users
    for update using (auth.uid() = id);
create policy users_insert on public.users
    for insert with check (auth.uid() = id);

-- rooms: public odalar herkese, private odalar üyelere görünür
create policy rooms_select on public.rooms
    for select using (
        is_public
        or owner_id = auth.uid()
        or exists (select 1 from public.room_members m
                   where m.room_id = rooms.id and m.user_id = auth.uid())
    );
create policy rooms_insert on public.rooms
    for insert with check (owner_id = auth.uid());
create policy rooms_update_owner on public.rooms
    for update using (owner_id = auth.uid());
create policy rooms_delete_owner on public.rooms
    for delete using (owner_id = auth.uid());

-- room_members: üye listesi oda üyelerine görünür; kullanıcı kendini ekler/çıkarır
create policy room_members_select on public.room_members
    for select using (
        user_id = auth.uid()
        or exists (select 1 from public.room_members m
                   where m.room_id = room_members.room_id and m.user_id = auth.uid())
    );
create policy room_members_insert_self on public.room_members
    for insert with check (user_id = auth.uid());
create policy room_members_delete_self on public.room_members
    for delete using (user_id = auth.uid());

-- customizations: katalog herkese açık (okuma)
create policy customizations_select on public.customizations
    for select using (is_active);

-- user_customizations: kullanıcı yalnızca kendi envanterini görür
-- Satın alma işlemi coin düşümüyle atomik olması için service-role
-- (backend) üzerinden yapılır; istemciden doğrudan insert yok.
create policy user_customizations_select on public.user_customizations
    for select using (user_id = auth.uid());
create policy user_customizations_update_equip on public.user_customizations
    for update using (user_id = auth.uid());

-- -------------------------------------------------------------
-- Satın alma RPC'si: coin düş + envantere ekle (atomik)
-- Backend service-role ile veya authenticated kullanıcı tarafından çağrılır.
-- -------------------------------------------------------------
create or replace function public.purchase_customization(p_customization_id uuid)
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
    v_price integer;
    v_user  uuid := auth.uid();
begin
    if v_user is null then
        raise exception 'not authenticated';
    end if;

    select price_coins into v_price
    from public.customizations
    where id = p_customization_id and is_active;

    if v_price is null then
        raise exception 'customization not found or inactive';
    end if;

    if exists (select 1 from public.user_customizations
               where user_id = v_user and customization_id = p_customization_id) then
        raise exception 'already owned';
    end if;

    update public.users
    set coins = coins - v_price
    where id = v_user and coins >= v_price;

    if not found then
        raise exception 'insufficient coins';
    end if;

    insert into public.user_customizations (user_id, customization_id)
    values (v_user, p_customization_id);
end $$;
