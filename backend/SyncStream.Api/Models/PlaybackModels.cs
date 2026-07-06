namespace SyncStream.Api.Models;

/// <summary>Odadaki oynatıcının senkronize durumu.</summary>
public enum PlaybackStatus
{
    Idle,
    Playing,
    Paused,
    /// <summary>En az bir üyenin oynatıcısı YouTube reklamı gösteriyor; oda beklemede.</summary>
    AdWait
}

/// <summary>Şarkı kuyruğu öğesi. Priority=true olanlar normal isteklerin önüne geçer.</summary>
public sealed record QueueItem(
    string VideoId,
    string RequestedBy,
    bool Priority,
    DateTimeOffset EnqueuedAtUtc);

/// <summary>İstemcilere gönderilen durum anlık görüntüsü (geç katılım + yeniden bağlanma için).</summary>
public sealed record RoomStateSnapshot(
    string RoomCode,
    string? VideoId,
    PlaybackStatus Status,
    double PositionSeconds,
    DateTimeOffset ServerTimeUtc,
    IReadOnlyCollection<string> Members,
    IReadOnlyList<QueueItem>? Queue = null);

/// <summary>Sohbet mesajı yükü.</summary>
public sealed record ChatMessage(
    string RoomCode,
    string Username,
    string Text,
    DateTimeOffset SentAtUtc);
