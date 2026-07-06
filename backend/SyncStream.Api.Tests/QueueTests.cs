using SyncStream.Api.Models;
using SyncStream.Api.Services;

namespace SyncStream.Api.Tests;

/// <summary>Şarkı kuyruğu: sıralama, priority araya girme ve sıradakine geçiş.</summary>
public class QueueTests
{
    private const string Room = "ROOM01";
    private static InMemoryRoomStateStore NewStore() => new(TimeProvider.System);

    private static string[] VideoIds(RoomStateSnapshot snapshot) =>
        (snapshot.Queue ?? []).Select(q => q.VideoId).ToArray();

    [Fact]
    public void NormalEnqueue_PreservesFifoOrder()
    {
        var store = NewStore();
        store.Enqueue(Room, "vid1", "ayse", priority: false);
        var snapshot = store.Enqueue(Room, "vid2", "mehmet", priority: false);

        Assert.Equal(["vid1", "vid2"], VideoIds(snapshot));
    }

    [Fact]
    public void PriorityEnqueue_JumpsAheadOfNormals_ButBehindEarlierPriorities()
    {
        var store = NewStore();
        store.Enqueue(Room, "normal1", "ayse", priority: false);
        store.Enqueue(Room, "prio1", "mehmet", priority: true);
        store.Enqueue(Room, "normal2", "ayse", priority: false);
        var snapshot = store.Enqueue(Room, "prio2", "fatma", priority: true);

        Assert.Equal(["prio1", "prio2", "normal1", "normal2"], VideoIds(snapshot));
    }

    [Fact]
    public void PlayNext_PopsHead_AndStartsItPausedAtZero()
    {
        var store = NewStore();
        store.SetVideo(Room, "current");
        store.Play(Room, 42);
        store.Enqueue(Room, "next-vid", "ayse", priority: false);

        var (snapshot, item) = store.PlayNext(Room);

        Assert.NotNull(item);
        Assert.Equal("next-vid", item.VideoId);
        Assert.Equal("next-vid", snapshot.VideoId);
        Assert.Equal(PlaybackStatus.Paused, snapshot.Status);   // SetVideo ile aynı geçiş
        Assert.Equal(0, snapshot.PositionSeconds);
        Assert.Empty(snapshot.Queue ?? []);
    }

    [Fact]
    public void PlayNext_OnEmptyQueue_ReturnsNullItem_AndDoesNotTouchState()
    {
        var store = NewStore();
        store.SetVideo(Room, "current");
        store.Play(Room, 42);

        var (snapshot, item) = store.PlayNext(Room);

        Assert.Null(item);
        Assert.Equal("current", snapshot.VideoId);
        Assert.Equal(PlaybackStatus.Playing, snapshot.Status);
    }

    [Fact]
    public async Task Consume_RemovesSingleUseItem_OnlyWhenOwned()
    {
        var store = new InMemoryCustomizationStore();
        await store.PurchaseAsync("ayse", "priority-song");

        Assert.True(await store.ConsumeAsync("ayse", "priority-song"));
        Assert.False(await store.ConsumeAsync("ayse", "priority-song"));   // hak bitti
        Assert.False(await store.ConsumeAsync("mehmet", "priority-song")); // hiç almadı
        Assert.DoesNotContain("priority-song", (await store.GetProfileAsync("ayse")).OwnedSlugs);
    }
}
