using Microsoft.AspNetCore.Http.Connections;
using Microsoft.AspNetCore.Mvc.Testing;
using Microsoft.AspNetCore.SignalR.Client;
using Microsoft.Extensions.DependencyInjection;
using SyncStream.Api.Models;
using SyncStream.Api.Services;

namespace SyncStream.Api.Tests;

/// <summary>Kuyruk hub uçları: öncelikli ekleme hak tüketir, haksız istek reddedilir.</summary>
public sealed class QueueHubIntegrationTests : IAsyncLifetime
{
    private WebApplicationFactory<Program> _factory = null!;

    public Task InitializeAsync()
    {
        _factory = new WebApplicationFactory<Program>();
        return Task.CompletedTask;
    }

    public async Task DisposeAsync() => await _factory.DisposeAsync();

    private HubConnection CreateConnection() => new HubConnectionBuilder()
        .WithUrl("http://localhost/hubs/room", options =>
        {
            options.HttpMessageHandlerFactory = _ => _factory.Server.CreateHandler();
            options.Transports = HttpTransportType.LongPolling;
        })
        .Build();

    private static async Task<T> WaitAsync<T>(TaskCompletionSource<T> tcs) =>
        await tcs.Task.WaitAsync(TimeSpan.FromSeconds(10));

    [Fact]
    public async Task Enqueue_BroadcastsQueue_AndPlayNextSwitchesVideo()
    {
        await using var alice = CreateConnection();
        await alice.StartAsync();
        await alice.InvokeAsync<RoomStateSnapshot>("JoinRoom", "QUEUE1", "alice");

        var queueUpdated = new TaskCompletionSource<List<QueueItem>>(TaskCreationOptions.RunContinuationsAsynchronously);
        alice.On<List<QueueItem>>("QueueUpdated", q => queueUpdated.TrySetResult(q));

        var accepted = await alice.InvokeAsync<bool>("EnqueueVideo", "QUEUE1", "vidA", "alice", false);
        Assert.True(accepted);
        var queue = await WaitAsync(queueUpdated);
        Assert.Single(queue);
        Assert.Equal("vidA", queue[0].VideoId);
        Assert.False(queue[0].Priority);

        var videoChanged = new TaskCompletionSource<string>(TaskCreationOptions.RunContinuationsAsynchronously);
        alice.On<string>("VideoChanged", v => videoChanged.TrySetResult(v));

        await alice.InvokeAsync("PlayNextVideo", "QUEUE1");
        Assert.Equal("vidA", await WaitAsync(videoChanged));
    }

    [Fact]
    public async Task PriorityEnqueue_WithoutEntitlement_IsRejected()
    {
        await using var alice = CreateConnection();
        await alice.StartAsync();
        await alice.InvokeAsync<RoomStateSnapshot>("JoinRoom", "QUEUE2", "alice");

        var accepted = await alice.InvokeAsync<bool>("EnqueueVideo", "QUEUE2", "vidP", "alice", true);

        Assert.False(accepted);
        var snapshot = await alice.InvokeAsync<RoomStateSnapshot>("JoinRoom", "QUEUE2", "alice");
        Assert.Empty(snapshot.Queue ?? []);                     // kuyruk değişmedi
    }

    [Fact]
    public async Task PriorityEnqueue_ConsumesPurchasedRight_ExactlyOnce()
    {
        var store = _factory.Services.GetRequiredService<ICustomizationStore>();
        await store.PurchaseAsync("bob", "priority-song");      // 1 adet hak

        await using var bob = CreateConnection();
        await bob.StartAsync();
        await bob.InvokeAsync<RoomStateSnapshot>("JoinRoom", "QUEUE3", "bob");

        Assert.True(await bob.InvokeAsync<bool>("EnqueueVideo", "QUEUE3", "vid1", "bob", true));
        // Hak tükendi → ikinci öncelikli istek reddedilir.
        Assert.False(await bob.InvokeAsync<bool>("EnqueueVideo", "QUEUE3", "vid2", "bob", true));

        Assert.DoesNotContain("priority-song", (await store.GetProfileAsync("bob")).OwnedSlugs);
    }

    [Fact]
    public async Task Snapshot_IncludesQueue_ForLateJoiners()
    {
        await using var alice = CreateConnection();
        await alice.StartAsync();
        await alice.InvokeAsync<RoomStateSnapshot>("JoinRoom", "QUEUE4", "alice");
        await alice.InvokeAsync<bool>("EnqueueVideo", "QUEUE4", "vidX", "alice", false);

        await using var bob = CreateConnection();
        await bob.StartAsync();
        var snapshot = await bob.InvokeAsync<RoomStateSnapshot>("JoinRoom", "QUEUE4", "bob");

        Assert.Equal(["vidX"], (snapshot.Queue ?? []).Select(q => q.VideoId).ToArray());
    }
}
