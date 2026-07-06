using System.Net.Http.Json;
using System.Text.Json;
using SyncStream.Api.Models;

namespace SyncStream.Api.Services;

/// <summary>
/// Oda durumunu Supabase'e `service_save_room_state` RPC'siyle yazar (0004 migration).
/// RPC yalnızca `rooms` tablosunda kayıtlı odaları günceller; hub'ın geçici
/// (kodla kurulan) odaları veritabanında yoksa sessizce atlanır.
/// HttpClient, SupabaseCustomizationStore ile aynı şekilde DI'da yapılandırılır.
/// </summary>
public sealed class SupabaseRoomStatePersistence(HttpClient http) : IRoomStatePersistence
{
    private static readonly JsonSerializerOptions Json = new(JsonSerializerDefaults.Web);

    public async Task SaveAsync(RoomStateSnapshot snapshot, CancellationToken ct = default)
    {
        using var response = await http.PostAsJsonAsync("rpc/service_save_room_state", new
        {
            p_code = snapshot.RoomCode,
            p_video_id = snapshot.VideoId,
            p_state = MapStatus(snapshot.Status),
            p_position = snapshot.PositionSeconds,
        }, Json, ct);
        response.EnsureSuccessStatusCode();
    }

    /// <summary>rooms.playback_state check kısıtındaki değerlere eşler.</summary>
    public static string MapStatus(PlaybackStatus status) => status switch
    {
        PlaybackStatus.Playing => "PLAYING",
        PlaybackStatus.Paused => "PAUSED",
        PlaybackStatus.AdWait => "AD_WAIT",
        _ => "IDLE",
    };
}
