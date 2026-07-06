using SyncStream.Api.Models;

namespace SyncStream.Api.Services;

/// <summary>
/// Oda son-durumunun kalıcı depoya (Supabase `rooms` tablosu) yazılması.
///
/// Canlı senkronizasyon her zaman in-memory store üzerinden yürür; buradaki
/// yazma yalnızca yeniden bağlanma / sunucu yeniden başlatma sonrası "son
/// bilinen durum" içindir ve BEST-EFFORT'tur: hata, hub akışını asla bozmaz.
/// </summary>
public interface IRoomStatePersistence
{
    Task SaveAsync(RoomStateSnapshot snapshot, CancellationToken ct = default);
}

/// <summary>Supabase yapılandırılmadığında kullanılan boş implementasyon.</summary>
public sealed class NoOpRoomStatePersistence : IRoomStatePersistence
{
    public Task SaveAsync(RoomStateSnapshot snapshot, CancellationToken ct = default) => Task.CompletedTask;
}
