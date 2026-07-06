using Microsoft.AspNetCore.SignalR;
using SyncStream.Api.Models;
using SyncStream.Api.Services;

namespace SyncStream.Api.Hubs;

/// <summary>Sunucudan istemcilere giden olaylar (typed hub).</summary>
public interface IRoomClient
{
    /// <summary>Geç katılım / yeniden bağlanma sonrası tam durum.</summary>
    Task StateSnapshot(RoomStateSnapshot snapshot);
    Task Play(double positionSeconds);
    Task Pause(double positionSeconds);
    Task SeekTo(double positionSeconds);
    Task VideoChanged(string videoId);
    /// <summary>Bir üyenin reklamı yüzünden oda beklemede; UI "reklam bekleniyor" gösterebilir.</summary>
    Task AdWaitStarted(int pendingAdCount);
    /// <summary>Reklam telafisi bitti: herkes positionSeconds'a seek edip PLAY yapmalı.</summary>
    Task AdWaitEnded(double positionSeconds);
    Task MemberJoined(string username);
    Task MemberLeft(string username);
    Task ChatReceived(ChatMessage message);
    /// <summary>Şarkı kuyruğu değişti (ekleme veya sıradakine geçiş).</summary>
    Task QueueUpdated(IReadOnlyList<QueueItem> queue);
}

/// <summary>
/// SyncStream oda hub'ı. Müzik dosyası değil, yalnızca oynatıcı DURUMU
/// (play/pause/seek/timestamp) senkronize edilir — State Sync mimarisi.
/// </summary>
public sealed class RoomHub(
    IRoomStateStore store,
    ICustomizationStore customizations,
    IRoomStatePersistence persistence,
    ILogger<RoomHub> logger) : Hub<IRoomClient>
{
    private static string GroupName(string roomCode) => $"room:{roomCode.ToUpperInvariant()}";

    /// <summary>Son bilinen durumu kalıcı depoya yazar. BEST-EFFORT: hata hub akışını bozmaz.</summary>
    private async Task PersistAsync(RoomStateSnapshot snapshot)
    {
        try
        {
            await persistence.SaveAsync(snapshot);
        }
        catch (Exception e)
        {
            logger.LogWarning(e, "Oda durumu kalıcı depoya yazılamadı: {Room}", snapshot.RoomCode);
        }
    }

    // ---- Oda yaşam döngüsü -------------------------------------------------

    public async Task<RoomStateSnapshot> JoinRoom(string roomCode, string username)
    {
        var snapshot = store.Join(roomCode, Context.ConnectionId, username);
        await Groups.AddToGroupAsync(Context.ConnectionId, GroupName(roomCode));
        await Clients.OthersInGroup(GroupName(roomCode)).MemberJoined(username);
        logger.LogInformation("{User} joined room {Room}", username, roomCode);
        // Geç katılan istemci dönen snapshot ile videoyu yükleyip doğru saniyeye seek eder.
        return snapshot;
    }

    public async Task LeaveRoom(string roomCode)
    {
        var result = store.Leave(roomCode, Context.ConnectionId);
        await Groups.RemoveFromGroupAsync(Context.ConnectionId, GroupName(roomCode));
        await NotifyLeave(roomCode, result);
    }

    public override async Task OnDisconnectedAsync(Exception? exception)
    {
        foreach (var (roomCode, result) in store.LeaveAll(Context.ConnectionId))
            await NotifyLeave(roomCode, result);
        await base.OnDisconnectedAsync(exception);
    }

    private async Task NotifyLeave(string roomCode, LeaveResult result)
    {
        if (result.Username is not null)
            await Clients.Group(GroupName(roomCode)).MemberLeft(result.Username);

        // Ayrılan üye son reklam bekleyendi ise oda otomatik devam eder.
        if (result is { ResumedAfterAd: true, Snapshot: not null })
            await Clients.Group(GroupName(roomCode)).AdWaitEnded(result.Snapshot.PositionSeconds);
    }

    // ---- State Sync: play / pause / seek / video ---------------------------

    public async Task SetVideo(string roomCode, string videoId)
    {
        var snapshot = store.SetVideo(roomCode, videoId);
        await Clients.Group(GroupName(roomCode)).VideoChanged(videoId);
        await PersistAsync(snapshot);
    }

    public async Task Play(string roomCode, double positionSeconds)
    {
        var snapshot = store.Play(roomCode, positionSeconds);
        await Clients.OthersInGroup(GroupName(roomCode)).Play(snapshot.PositionSeconds);
        await PersistAsync(snapshot);
    }

    public async Task Pause(string roomCode, double positionSeconds)
    {
        var snapshot = store.Pause(roomCode, positionSeconds);
        await Clients.OthersInGroup(GroupName(roomCode)).Pause(snapshot.PositionSeconds);
        await PersistAsync(snapshot);
    }

    public async Task Seek(string roomCode, double positionSeconds)
    {
        var snapshot = store.Seek(roomCode, positionSeconds);
        await Clients.OthersInGroup(GroupName(roomCode)).SeekTo(snapshot.PositionSeconds);
        await PersistAsync(snapshot);
    }

    // ---- Şarkı kuyruğu -------------------------------------------------------

    /// <summary>
    /// Kuyruğa video ekler. priority=true için kullanıcının satın aldığı bir
    /// "priority-song" hakkı harcanır; hakkı yoksa false döner ve kuyruk değişmez
    /// (istemci normal eklemeye düşebilir).
    /// </summary>
    public async Task<bool> EnqueueVideo(string roomCode, string videoId, string username, bool priority)
    {
        if (string.IsNullOrWhiteSpace(videoId)) return false;

        if (priority && !await customizations.ConsumeAsync(username, "priority-song"))
        {
            logger.LogInformation("{User} priority hakkı olmadan öncelikli ekleme denedi", username);
            return false;
        }

        var snapshot = store.Enqueue(roomCode, videoId.Trim(), username, priority);
        await Clients.Group(GroupName(roomCode)).QueueUpdated(snapshot.Queue ?? []);
        return true;
    }

    /// <summary>Kuyruğun başındaki videoya geçer (örn. mevcut şarkı bittiğinde).</summary>
    public async Task PlayNextVideo(string roomCode)
    {
        var (snapshot, item) = store.PlayNext(roomCode);
        if (item is null) return;   // kuyruk boş

        await Clients.Group(GroupName(roomCode)).VideoChanged(item.VideoId);
        await Clients.Group(GroupName(roomCode)).QueueUpdated(snapshot.Queue ?? []);
        await PersistAsync(snapshot);
    }

    // ---- Ad-Compensation ---------------------------------------------------

    /// <summary>
    /// PAUSE_SYNC_AD: istemcinin YouTube IFrame oynatıcısı reklam nedeniyle
    /// durakladı/buffering'e girdi. İlk bildirimde odadaki diğer herkese PAUSE gider.
    /// </summary>
    public async Task ReportAdStarted(string roomCode, double positionSeconds)
    {
        var result = store.ReportAdStarted(roomCode, Context.ConnectionId, positionSeconds);
        if (result.ShouldBroadcast)
        {
            await Clients.OthersInGroup(GroupName(roomCode)).Pause(result.Snapshot.PositionSeconds);
            await Clients.Group(GroupName(roomCode)).AdWaitStarted(result.PendingAdCount);
        }
    }

    /// <summary>
    /// Reklam bitti. Bekleyen kalmadıysa backend en güncel timestamp ile odadaki
    /// HERKESİ (raporlayan dahil) aynı saniyeye eşitler ve PLAY gönderir.
    /// </summary>
    public async Task ReportAdEnded(string roomCode, double positionSeconds)
    {
        var result = store.ReportAdEnded(roomCode, Context.ConnectionId, positionSeconds);
        if (result.ShouldBroadcast)
        {
            await Clients.Group(GroupName(roomCode)).AdWaitEnded(result.Snapshot.PositionSeconds);
            await PersistAsync(result.Snapshot);
        }
    }

    // ---- Sohbet ------------------------------------------------------------

    public async Task SendChat(string roomCode, string username, string text)
    {
        if (string.IsNullOrWhiteSpace(text) || text.Length > 500) return;
        var message = new ChatMessage(roomCode, username, text.Trim(), DateTimeOffset.UtcNow);
        await Clients.Group(GroupName(roomCode)).ChatReceived(message);
    }
}
