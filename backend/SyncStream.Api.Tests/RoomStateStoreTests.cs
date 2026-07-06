using SyncStream.Api.Models;
using SyncStream.Api.Services;

namespace SyncStream.Api.Tests;

/// <summary>Test edilebilirlik için elle ilerletilen saat.</summary>
file sealed class FakeTime : TimeProvider
{
    private DateTimeOffset _now = new(2026, 1, 1, 12, 0, 0, TimeSpan.Zero);
    public override DateTimeOffset GetUtcNow() => _now;
    public void Advance(TimeSpan by) => _now += by;
}

public class RoomStateStoreTests
{
    private const string Room = "ABC123";

    [Fact]
    public void Join_ReturnsSnapshotWithMember()
    {
        var store = new InMemoryRoomStateStore(new FakeTime());

        var snapshot = store.Join(Room, "conn1", "ayse");

        Assert.Equal(Room, snapshot.RoomCode);
        Assert.Contains("ayse", snapshot.Members);
        Assert.Equal(PlaybackStatus.Idle, snapshot.Status);
    }

    [Fact]
    public void Play_EffectivePositionAdvancesWithWallClock()
    {
        var time = new FakeTime();
        var store = new InMemoryRoomStateStore(time);
        store.Join(Room, "conn1", "ayse");

        store.Play(Room, positionSeconds: 30);
        time.Advance(TimeSpan.FromSeconds(10));

        var snapshot = store.GetSnapshot(Room)!;
        Assert.Equal(PlaybackStatus.Playing, snapshot.Status);
        Assert.Equal(40, snapshot.PositionSeconds, precision: 3);
    }

    [Fact]
    public void Pause_FreezesPosition()
    {
        var time = new FakeTime();
        var store = new InMemoryRoomStateStore(time);
        store.Join(Room, "conn1", "ayse");
        store.Play(Room, 0);
        time.Advance(TimeSpan.FromSeconds(5));

        store.Pause(Room, positionSeconds: 5);
        time.Advance(TimeSpan.FromSeconds(60));

        Assert.Equal(5, store.GetSnapshot(Room)!.PositionSeconds, precision: 3);
    }

    [Fact]
    public void AdStarted_FirstWaiter_FreezesRoomAndRequestsBroadcast()
    {
        var time = new FakeTime();
        var store = new InMemoryRoomStateStore(time);
        store.Join(Room, "conn1", "ayse");
        store.Join(Room, "conn2", "mehmet");
        store.Play(Room, 100);
        time.Advance(TimeSpan.FromSeconds(20));

        var result = store.ReportAdStarted(Room, "conn1", positionSeconds: 118);

        Assert.True(result.ShouldBroadcast);                       // diğerlerine PAUSE gitmeli
        Assert.Equal(PlaybackStatus.AdWait, result.Snapshot.Status);
        Assert.Equal(1, result.PendingAdCount);
        // Oda, etkin pozisyon (120) ile bildirilen (118) değerin büyüğünde donar.
        Assert.Equal(120, result.Snapshot.PositionSeconds, precision: 3);
    }

    [Fact]
    public void AdStarted_SecondWaiter_DoesNotRebroadcast()
    {
        var store = new InMemoryRoomStateStore(new FakeTime());
        store.Join(Room, "conn1", "ayse");
        store.Join(Room, "conn2", "mehmet");
        store.Play(Room, 100);
        store.ReportAdStarted(Room, "conn1", 100);

        var result = store.ReportAdStarted(Room, "conn2", 101);

        Assert.False(result.ShouldBroadcast);
        Assert.Equal(2, result.PendingAdCount);
    }

    [Fact]
    public void AdEnded_LastWaiter_ResumesAtLatestTimestamp()
    {
        var store = new InMemoryRoomStateStore(new FakeTime());
        store.Join(Room, "conn1", "ayse");
        store.Join(Room, "conn2", "mehmet");
        store.Play(Room, 100);
        store.ReportAdStarted(Room, "conn1", 100);
        store.ReportAdStarted(Room, "conn2", 103);

        var first = store.ReportAdEnded(Room, "conn1", 102);
        Assert.False(first.ShouldBroadcast);                       // hâlâ bekleyen var
        Assert.Equal(1, first.PendingAdCount);

        var last = store.ReportAdEnded(Room, "conn2", 105);
        Assert.True(last.ShouldBroadcast);                         // SEEK+PLAY yayını
        Assert.Equal(PlaybackStatus.Playing, last.Snapshot.Status);
        Assert.Equal(105, last.Snapshot.PositionSeconds, precision: 3); // en güncel timestamp
    }

    [Fact]
    public void Leave_LastAdWaiter_AutoResumesRoom()
    {
        var store = new InMemoryRoomStateStore(new FakeTime());
        store.Join(Room, "conn1", "ayse");
        store.Join(Room, "conn2", "mehmet");
        store.Play(Room, 50);
        store.ReportAdStarted(Room, "conn1", 50);

        var result = store.Leave(Room, "conn1");

        Assert.True(result.ResumedAfterAd);
        Assert.Equal(PlaybackStatus.Playing, result.Snapshot!.Status);
    }

    [Fact]
    public void ManualPlay_DuringAdWait_CancelsCompensation()
    {
        var store = new InMemoryRoomStateStore(new FakeTime());
        store.Join(Room, "conn1", "ayse");
        store.Join(Room, "conn2", "mehmet");
        store.Play(Room, 10);
        store.ReportAdStarted(Room, "conn1", 10);

        var snapshot = store.Play(Room, 12);                        // kullanıcı kararı öncelikli
        Assert.Equal(PlaybackStatus.Playing, snapshot.Status);

        // Eski bekleyenin geç gelen AdEnded'i yeni durumu bozmamalı.
        var stale = store.ReportAdEnded(Room, "conn1", 999);
        Assert.False(stale.ShouldBroadcast);
        Assert.Equal(PlaybackStatus.Playing, stale.Snapshot.Status);
    }

    [Fact]
    public void LastMemberLeaving_RemovesRoom()
    {
        var store = new InMemoryRoomStateStore(new FakeTime());
        store.Join(Room, "conn1", "ayse");

        var result = store.Leave(Room, "conn1");

        Assert.True(result.RoomRemoved);
        Assert.Null(store.GetSnapshot(Room));
    }

    [Fact]
    public void SetVideo_ResetsStateToPausedAtZero()
    {
        var store = new InMemoryRoomStateStore(new FakeTime());
        store.Join(Room, "conn1", "ayse");
        store.Play(Room, 200);

        var snapshot = store.SetVideo(Room, "dQw4w9WgXcQ");

        Assert.Equal("dQw4w9WgXcQ", snapshot.VideoId);
        Assert.Equal(PlaybackStatus.Paused, snapshot.Status);
        Assert.Equal(0, snapshot.PositionSeconds, precision: 3);
    }
}
