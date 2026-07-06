-- =============================================================
-- SyncStream — tek kullanımlık hak tüketimi (örn. priority-song)
-- Backend (service-role) RPC'si: envanterden bir öğe düşer.
-- =============================================================

create or replace function public.service_consume_customization(p_username text, p_slug text)
returns text
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid;
    v_item uuid;
begin
    select id into v_user from public.users where username = p_username;
    select id into v_item from public.customizations where slug = p_slug and is_active;

    if v_user is null or v_item is null then
        return 'not_found';
    end if;

    delete from public.user_customizations
    where user_id = v_user and customization_id = v_item;

    if not found then
        return 'not_owned';
    end if;

    return 'success';
end $$;

revoke execute on function public.service_consume_customization(text, text) from public, anon, authenticated;
grant execute on function public.service_consume_customization(text, text) to service_role;
