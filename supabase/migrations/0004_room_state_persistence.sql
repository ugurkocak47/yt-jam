-- =============================================================
-- SyncStream — oda son-durumunun kalıcılığı
-- Backend (service-role), state değişimlerinde son bilinen durumu yazar.
-- Yalnızca `rooms` tablosunda kayıtlı odalar güncellenir; hub'ın geçici
-- odaları veritabanında yoksa çağrı sessizce 'skipped' döner.
-- =============================================================

create or replace function public.service_save_room_state(
    p_code text,
    p_video_id text,
    p_state text,
    p_position double precision)
returns text
language plpgsql
security definer
set search_path = public
as $$
begin
    if p_state not in ('IDLE','PLAYING','PAUSED','AD_WAIT') then
        return 'invalid_state';
    end if;

    update public.rooms
    set current_video_id = p_video_id,
        playback_state   = p_state,
        position_seconds = greatest(0, coalesce(p_position, 0)),
        state_updated_at = now()
    where code = p_code;

    if not found then
        return 'skipped';   -- kayıtlı oda değil (geçici hub odası)
    end if;

    return 'saved';
end $$;

revoke execute on function public.service_save_room_state(text, text, text, double precision)
    from public, anon, authenticated;
grant execute on function public.service_save_room_state(text, text, text, double precision)
    to service_role;
