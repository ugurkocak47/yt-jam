using System.Collections.Concurrent;
using SyncStream.Api.Models;

namespace SyncStream.Api.Services;

/// <summary>
/// Oda durumlarını bellekte tutan depo. Tek instance backend için yeterli;
/// yatay ölçekleme gerektiğinde Redis backplane'li bir implementasyonla değiştirilir.
/// </summary>
public sealed class InMemoryRoomStateStore(TimeProvider time) : IRoomStateStore
{
    private readonly ConcurrentDictionary<string, RoomState> _rooms = new(StringComparer.OrdinalIgnoreCase);

    private sealed class RoomState
    {
        public readonly object Gate = new();
        public string? VideoId;
        public PlaybackStatus Status = PlaybackStatus.Idle;
        /// <summary>Son durum değişikliği anındaki pozisyon. Playing durumunda geçen süre eklenerek okunur.</summary>
        public double PositionSeconds;
        public DateTimeOffset UpdatedAtUtc;
        public readonly Dictionary<string, string> Members = new();          // connectionId -> username
        public readonly HashSet<string> AdWaiters = new();                   // reklam bekleyen bağlantılar
        /// <summary>Reklam beklemesi sırasında bildirilen en güncel timestamp; devam ederken herkes buna eşitlenir.</summary>
        public double MaxReportedPosition;
        public readonly List<QueueItem> Queue = new();
    }

    private RoomState GetOrCreate(string roomCode) =>
        _rooms.GetOrAdd(roomCode, _ => new RoomState { UpdatedAtUtc = time.GetUtcNow() });

    /// <summary>Playing durumunda duvar saatine göre ilerlemiş anlık pozisyon.</summary>
    private double EffectivePosition(RoomState room)
    {
        if (room.Status != PlaybackStatus.Playing)
            return room.PositionSeconds;
        return room.PositionSeconds + (time.GetUtcNow() - room.UpdatedAtUtc).TotalSeconds;
    }

    private RoomStateSnapshot Snapshot(string roomCode, RoomState room) => new(
        roomCode,
        room.VideoId,
        room.Status,
        EffectivePosition(room),
        time.GetUtcNow(),
        room.Members.Values.ToArray(),
        room.Queue.ToArray());

    public RoomStateSnapshot Join(string roomCode, string connectionId, string username)
    {
        var room = GetOrCreate(roomCode);
        lock (room.Gate)
        {
            room.Members[connectionId] = username;
            return Snapshot(roomCode, room);
        }
    }

    public LeaveResult Leave(string roomCode, string connectionId)
    {
        if (!_rooms.TryGetValue(roomCode, out var room))
            return new LeaveResult(null, null, RoomRemoved: false, ResumedAfterAd: false);

        lock (room.Gate)
        {
            room.Members.Remove(connectionId, out var username);

            var resumed = false;
            if (room.AdWaiters.Remove(connectionId) && room.AdWaiters.Count == 0
                && room.Status == PlaybackStatus.AdWait)
            {
                ResumeFromAdWait(room);
                resumed = true;
            }

            if (room.Members.Count == 0)
            {
                _rooms.TryRemove(roomCode, out _);
                return new LeaveResult(null, username, RoomRemoved: true, ResumedAfterAd: false);
            }

            return new LeaveResult(Snapshot(roomCode, room), username, RoomRemoved: false, resumed);
        }
    }

    public IReadOnlyList<(string RoomCode, LeaveResult Result)> LeaveAll(string connectionId)
    {
        var results = new List<(string, LeaveResult)>();
        foreach (var (code, room) in _rooms)
        {
            bool isMember;
            lock (room.Gate) isMember = room.Members.ContainsKey(connectionId);
            if (isMember)
                results.Add((code, Leave(code, connectionId)));
        }
        return results;
    }

    public RoomStateSnapshot? GetSnapshot(string roomCode)
    {
        if (!_rooms.TryGetValue(roomCode, out var room)) return null;
        lock (room.Gate) return Snapshot(roomCode, room);
    }

    public RoomStateSnapshot SetVideo(string roomCode, string videoId)
    {
        var room = GetOrCreate(roomCode);
        lock (room.Gate)
        {
            room.VideoId = videoId;
            room.Status = PlaybackStatus.Paused;
            room.PositionSeconds = 0;
            room.MaxReportedPosition = 0;
            room.AdWaiters.Clear();
            room.UpdatedAtUtc = time.GetUtcNow();
            return Snapshot(roomCode, room);
        }
    }

    public RoomStateSnapshot Play(string roomCode, double positionSeconds)
        => Transition(roomCode, PlaybackStatus.Playing, positionSeconds);

    public RoomStateSnapshot Pause(string roomCode, double positionSeconds)
        => Transition(roomCode, PlaybackStatus.Paused, positionSeconds);

    public RoomStateSnapshot Seek(string roomCode, double positionSeconds)
    {
        var room = GetOrCreate(roomCode);
        lock (room.Gate)
        {
            room.PositionSeconds = Math.Max(0, positionSeconds);
            room.UpdatedAtUtc = time.GetUtcNow();
            return Snapshot(roomCode, room);
        }
    }

    public RoomStateSnapshot Enqueue(string roomCode, string videoId, string requestedBy, bool priority)
    {
        var room = GetOrCreate(roomCode);
        lock (room.Gate)
        {
            var item = new QueueItem(videoId, requestedBy, priority, time.GetUtcNow());
            if (priority)
            {
                // Önceki priority isteklerin arkasına, normal isteklerin önüne.
                var index = room.Queue.FindLastIndex(q => q.Priority) + 1;
                room.Queue.Insert(index, item);
            }
            else
            {
                room.Queue.Add(item);
            }
            return Snapshot(roomCode, room);
        }
    }

    public (RoomStateSnapshot Snapshot, QueueItem? Item) PlayNext(string roomCode)
    {
        var room = GetOrCreate(roomCode);
        lock (room.Gate)
        {
            if (room.Queue.Count == 0)
                return (Snapshot(roomCode, room), null);

            var item = room.Queue[0];
            room.Queue.RemoveAt(0);

            // SetVideo ile aynı geçiş: yeni video Paused/0'da başlar, istemciler Play gönderir.
            room.VideoId = item.VideoId;
            room.Status = PlaybackStatus.Paused;
            room.PositionSeconds = 0;
            room.MaxReportedPosition = 0;
            room.AdWaiters.Clear();
            room.UpdatedAtUtc = time.GetUtcNow();
            return (Snapshot(roomCode, room), item);
        }
    }

    private RoomStateSnapshot Transition(string roomCode, PlaybackStatus status, double positionSeconds)
    {
        var room = GetOrCreate(roomCode);
        lock (room.Gate)
        {
            // Reklam beklemesi sürerken manuel play/pause bekleyenleri sıfırlamaz;
            // kullanıcı kararı reklam telafisini iptal eder.
            room.AdWaiters.Clear();
            room.Status = status;
            room.PositionSeconds = Math.Max(0, positionSeconds);
            room.UpdatedAtUtc = time.GetUtcNow();
            return Snapshot(roomCode, room);
        }
    }

    public AdCompensationResult ReportAdStarted(string roomCode, string connectionId, double positionSeconds)
    {
        var room = GetOrCreate(roomCode);
        lock (room.Gate)
        {
            var firstWaiter = room.AdWaiters.Count == 0;
            room.AdWaiters.Add(connectionId);

            if (firstWaiter && room.Status is PlaybackStatus.Playing or PlaybackStatus.Paused)
            {
                // Odayı bildirilen/etkin pozisyonların en güncelinde dondur.
                room.MaxReportedPosition = Math.Max(EffectivePosition(room), positionSeconds);
                room.PositionSeconds = room.MaxReportedPosition;
                room.Status = PlaybackStatus.AdWait;
                room.UpdatedAtUtc = time.GetUtcNow();
            }
            else
            {
                room.MaxReportedPosition = Math.Max(room.MaxReportedPosition, positionSeconds);
            }

            // Yalnızca AdWait'e ilk geçişte odaya PAUSE yayını gerekir.
            return new AdCompensationResult(Snapshot(roomCode, room), ShouldBroadcast: firstWaiter, room.AdWaiters.Count);
        }
    }

    public AdCompensationResult ReportAdEnded(string roomCode, string connectionId, double positionSeconds)
    {
        var room = GetOrCreate(roomCode);
        lock (room.Gate)
        {
            room.AdWaiters.Remove(connectionId);
            room.MaxReportedPosition = Math.Max(room.MaxReportedPosition, positionSeconds);

            if (room.AdWaiters.Count == 0 && room.Status == PlaybackStatus.AdWait)
            {
                ResumeFromAdWait(room);
                // Herkese SEEK(maxPosition) + PLAY yayını gerekir.
                return new AdCompensationResult(Snapshot(roomCode, room), ShouldBroadcast: true, PendingAdCount: 0);
            }

            return new AdCompensationResult(Snapshot(roomCode, room), ShouldBroadcast: false, room.AdWaiters.Count);
        }
    }

    private void ResumeFromAdWait(RoomState room)
    {
        room.Status = PlaybackStatus.Playing;
        room.PositionSeconds = room.MaxReportedPosition;
        room.UpdatedAtUtc = time.GetUtcNow();
    }
}
