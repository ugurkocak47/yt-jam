using SyncStream.Api.Models;

namespace SyncStream.Api.Services;

/// <summary>
/// Oda başına oynatıcı durumunu tutan depo. SignalR Hub'ı bu arayüz üzerinden çalışır,
/// böylece Ad-Compensation mantığı Hub'dan bağımsız test edilebilir.
/// </summary>
public interface IRoomStateStore
{
    /// <summary>Üyeyi odaya ekler; oda yoksa oluşturur. Geç katılan için güncel anlık görüntü döner.</summary>
    RoomStateSnapshot Join(string roomCode, string connectionId, string username);

    /// <summary>Üyeyi odadan çıkarır. Üye reklam beklemesindeyse bekleme listesinden de düşer;
    /// bu çıkışla bekleme listesi boşalırsa oda otomatik devam eder (dönen değer true).</summary>
    LeaveResult Leave(string roomCode, string connectionId);

    /// <summary>Bağlantı koptuğunda tüm odalardan düşürür.</summary>
    IReadOnlyList<(string RoomCode, LeaveResult Result)> LeaveAll(string connectionId);

    RoomStateSnapshot? GetSnapshot(string roomCode);

    RoomStateSnapshot SetVideo(string roomCode, string videoId);
    RoomStateSnapshot Play(string roomCode, double positionSeconds);
    RoomStateSnapshot Pause(string roomCode, double positionSeconds);
    RoomStateSnapshot Seek(string roomCode, double positionSeconds);

    /// <summary>Kuyruğa video ekler. Priority=true olanlar normal isteklerin önüne
    /// (ama önceki priority isteklerin arkasına) yerleşir.</summary>
    RoomStateSnapshot Enqueue(string roomCode, string videoId, string requestedBy, bool priority);

    /// <summary>Kuyruğun başındaki videoyu çalınan video yapar. Kuyruk boşsa Item null döner.</summary>
    (RoomStateSnapshot Snapshot, QueueItem? Item) PlayNext(string roomCode);

    /// <summary>PAUSE_SYNC_AD: bir üyenin oynatıcısı reklama girdi. Oda AdWait'e geçer.</summary>
    AdCompensationResult ReportAdStarted(string roomCode, string connectionId, double positionSeconds);

    /// <summary>Reklam bitti. Bekleyen başka üye kalmadıysa oda, bildirilen en güncel
    /// timestamp üzerinden PLAY'e döner ve herkes aynı saniyeye eşitlenir.</summary>
    AdCompensationResult ReportAdEnded(string roomCode, string connectionId, double positionSeconds);
}

/// <summary>Ad-Compensation adımının sonucu.</summary>
public sealed record AdCompensationResult(
    RoomStateSnapshot Snapshot,
    /// <summary>true ise odadaki herkese yayın yapılmalı (PAUSE veya SEEK+PLAY).</summary>
    bool ShouldBroadcast,
    /// <summary>Reklam bekleyen üye sayısı (0 ise devam edildi).</summary>
    int PendingAdCount);

public sealed record LeaveResult(
    RoomStateSnapshot? Snapshot,
    string? Username,
    bool RoomRemoved,
    /// <summary>Ayrılan üye son reklam bekleyendi ve oda otomatik devam etti.</summary>
    bool ResumedAfterAd);
