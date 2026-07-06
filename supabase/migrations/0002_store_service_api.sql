-- =============================================================
-- SyncStream — Adım 5 kalıcılığı: mağaza service API'si
-- Backend (service-role) için username tabanlı RPC'ler + katalog seed.
-- İstemciler bu fonksiyonları ÇAĞIRAMAZ; yalnızca backend'in kullandığı
-- service_role'e execute izni verilir.
-- =============================================================

-- -------------------------------------------------------------
-- Katalog seed'i (InMemoryCustomizationStore ile birebir aynı)
-- -------------------------------------------------------------
insert into public.customizations (slug, kind, title, payload, price_coins) values
    ('theme-neon',       'theme',         'Neon Tema',             '{"primary": "#39FF14"}', 200),
    ('theme-sunset',     'theme',         'Gün Batımı Teması',     '{"primary": "#FF5E5B"}', 200),
    ('color-ocean',      'color',         'Okyanus Vurgusu',       '{"primary": "#1CA9C9"}', 100),
    ('emoji-fire',       'emoji',         'Ateş Emojisi',          '{"emoji": "🔥"}',        50),
    ('emoji-headphones', 'emoji',         'Kulaklık Emojisi',      '{"emoji": "🎧"}',        50),
    ('priority-song',    'priority_song', 'Öncelikli Şarkı Hakkı', '{"uses": "1"}',          150)
on conflict (slug) do update
    set kind = excluded.kind,
        title = excluded.title,
        payload = excluded.payload,
        price_coins = excluded.price_coins,
        is_active = true;

-- -------------------------------------------------------------
-- service_get_store_profile: bakiye + envanter tek çağrıda
-- Bilinmeyen kullanıcı için 0 coin / boş envanter döner
-- (kullanıcılar Supabase Auth üzerinden açılır, burada oluşturulmaz).
-- -------------------------------------------------------------
create or replace function public.service_get_store_profile(p_username text)
returns jsonb
language sql
security definer
set search_path = public
as $$
    select jsonb_build_object(
        'coins', coalesce((select u.coins from public.users u where u.username = p_username), 0),
        'owned', coalesce((
            select jsonb_agg(c.slug order by c.slug)
            from public.user_customizations uc
            join public.customizations c on c.id = uc.customization_id
            join public.users u on u.id = uc.user_id
            where u.username = p_username), '[]'::jsonb),
        'equipped', coalesce((
            select jsonb_agg(c.slug order by c.slug)
            from public.user_customizations uc
            join public.customizations c on c.id = uc.customization_id
            join public.users u on u.id = uc.user_id
            where u.username = p_username and uc.is_equipped), '[]'::jsonb)
    );
$$;

-- -------------------------------------------------------------
-- service_purchase_customization: coin düş + envantere ekle (atomik)
-- Dönüş: 'success' | 'already_owned' | 'insufficient_coins' | 'not_found'
-- -------------------------------------------------------------
create or replace function public.service_purchase_customization(p_username text, p_slug text)
returns text
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user  uuid;
    v_item  uuid;
    v_price integer;
begin
    select id into v_user from public.users where username = p_username;
    select id, price_coins into v_item, v_price
        from public.customizations where slug = p_slug and is_active;

    if v_user is null or v_item is null then
        return 'not_found';
    end if;

    if exists (select 1 from public.user_customizations
               where user_id = v_user and customization_id = v_item) then
        return 'already_owned';
    end if;

    update public.users
    set coins = coins - v_price
    where id = v_user and coins >= v_price;

    if not found then
        return 'insufficient_coins';
    end if;

    insert into public.user_customizations (user_id, customization_id)
    values (v_user, v_item);

    return 'success';
end $$;

-- -------------------------------------------------------------
-- service_equip_customization: aynı türden öncekini çıkar, yenisini kuşan
-- Dönüş: 'success' | 'not_owned' | 'not_found'
-- -------------------------------------------------------------
create or replace function public.service_equip_customization(p_username text, p_slug text)
returns text
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid;
    v_item uuid;
    v_kind text;
begin
    select id into v_user from public.users where username = p_username;
    select id, kind into v_item, v_kind
        from public.customizations where slug = p_slug and is_active;

    if v_user is null or v_item is null then
        return 'not_found';
    end if;

    if not exists (select 1 from public.user_customizations
                   where user_id = v_user and customization_id = v_item) then
        return 'not_owned';
    end if;

    -- Aynı türden yalnızca bir öğe aktif olabilir (tek tema, tek renk...).
    update public.user_customizations uc
    set is_equipped = false
    from public.customizations c
    where uc.customization_id = c.id
      and uc.user_id = v_user
      and c.kind = v_kind
      and uc.is_equipped;

    update public.user_customizations
    set is_equipped = true
    where user_id = v_user and customization_id = v_item;

    return 'success';
end $$;

-- -------------------------------------------------------------
-- Yetkilendirme: yalnızca backend (service_role) çağırabilir
-- -------------------------------------------------------------
revoke execute on function public.service_get_store_profile(text) from public, anon, authenticated;
revoke execute on function public.service_purchase_customization(text, text) from public, anon, authenticated;
revoke execute on function public.service_equip_customization(text, text) from public, anon, authenticated;

grant execute on function public.service_get_store_profile(text) to service_role;
grant execute on function public.service_purchase_customization(text, text) to service_role;
grant execute on function public.service_equip_customization(text, text) to service_role;
