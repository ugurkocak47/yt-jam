using Microsoft.AspNetCore.Http.Connections;
using Microsoft.AspNetCore.Mvc.Testing;
using Microsoft.AspNetCore.SignalR.Client;
using SyncStream.Api.Models;

namespace SyncStream.Api.Tests;

/// <summary>
/// RoomHub'ı gerçek SignalR bağlantılarıyla uçtan uca doğrular:
/// oda katılımı, state yayını ve Ad-Compensation (PAUSE_SYNC_AD) akışı.
/// </summary>
public sealed class RoomHubIntegrationTests : IAsyncLifetime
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
            options.Transports = HttpTransportType.LongPolling; // TestServer üzerinde güvenilir taşıma
        })
        .Build();

    private static async Task<T> WaitAsync<T>(TaskCompletionSource<T> tcs) =>
        await tcs.Task.WaitAsync(TimeSpan.FromSeconds(10));

    [Fact]
    public async Task JoinRoom_ReturnsSnapshot_AndNotifiesOthers()
    {
        await using var alice = CreateConnection();
        await using var bob = CreateConnection();
        await alice.StartAsync();
        await bob.StartAsync();

        var memberJoined = new TaskCompletionSource<string>(TaskCreationOptions.RunContinuationsAsynchronously);
        alice.On<string>("MemberJoined", username => memberJoined.TrySetResult(username));

        var aliceSnapshot = await alice.InvokeAsync<RoomStateSnapshot>("JoinRoom", "ROOM01", "alice");
        Assert.Equal("ROOM01", aliceSnapshot.RoomCode);
        Assert.Contains("alice", aliceSnapshot.Members);

        var bobSnapshot = await bob.InvokeAsync<RoomStateSnapshot>("JoinRoom", "ROOM01", "bob");
        Assert.Contains("bob", bobSnapshot.Members);
        Assert.Contains("alice", bobSnapshot.Members);       // geç katılan mevcut üyeleri görür

        Assert.Equal("bob", await WaitAsync(memberJoined));  // mevcut üye bildirimi alır
    }

    [Fact]
    public async Task Play_IsBroadcastToOthersOnly()
    {
        await using var alice = CreateConnection();
        await using var bob = CreateConnection();
        await alice.StartAsync();
        await bob.StartAsync();
        await alice.InvokeAsync<RoomStateSnapshot>("JoinRoom", "ROOM02", "alice");
        await bob.InvokeAsync<RoomStateSnapshot>("JoinRoom", "ROOM02", "bob");

        var bobPlay = new TaskCompletionSource<double>(TaskCreationOptions.RunContinuationsAsynchronously);
        bob.On<double>("Play", pos => bobPlay.TrySetResult(pos));
        var alicePlayReceived = false;
        alice.On<double>("Play", _ => alicePlayReceived = true);

        await alice.InvokeAsync("Play", "ROOM02", 30.0);

        Assert.Equal(30.0, await WaitAsync(bobPlay), precision: 3);
        Assert.False(alicePlayReceived);                     // gönderen kendi komutunu geri almaz
    }

    [Fact]
    public async Task AdCompensation_PausesOthers_ThenResumesEveryoneAtLatestTimestamp()
    {
        await using var alice = CreateConnection();
        await using var bob = CreateConnection();
        await alice.StartAsync();
        await bob.StartAsync();
        await alice.InvokeAsync<RoomStateSnapshot>("JoinRoom", "ROOM03", "alice");
        await bob.InvokeAsync<RoomStateSnapshot>("JoinRoom", "ROOM03", "bob");
        await alice.InvokeAsync("Play", "ROOM03", 100.0);

        var bobPaused = new TaskCompletionSource<double>(TaskCreationOptions.RunContinuationsAsynchronously);
        var bobAdWaitStarted = new TaskCompletionSource<int>(TaskCreationOptions.RunContinuationsAsynchronously);
        var bobAdWaitEnded = new TaskCompletionSource<double>(TaskCreationOptions.RunContinuationsAsynchronously);
        var aliceAdWaitEnded = new TaskCompletionSource<double>(TaskCreationOptions.RunContinuationsAsynchronously);
        bob.On<double>("Pause", pos => bobPaused.TrySetResult(pos));
        bob.On<int>("AdWaitStarted", n => bobAdWaitStarted.TrySetResult(n));
        bob.On<double>("AdWaitEnded", pos => bobAdWaitEnded.TrySetResult(pos));
        alice.On<double>("AdWaitEnded", pos => aliceAdWaitEnded.TrySetResult(pos));

        // Alice'in oynatıcısı reklama girdi → PAUSE_SYNC_AD
        await alice.InvokeAsync("ReportAdStarted", "ROOM03", 101.0);

        await WaitAsync(bobPaused);                          // diğer üyeler duraklatıldı
        Assert.Equal(1, await WaitAsync(bobAdWaitStarted));

        // Reklam bitti: raporlanan en güncel timestamp (104.5) kazanır.
        await alice.InvokeAsync("ReportAdEnded", "ROOM03", 104.5);

        var bobResume = await WaitAsync(bobAdWaitEnded);
        var aliceResume = await WaitAsync(aliceAdWaitEnded);
        Assert.Equal(104.5, bobResume, precision: 3);        // herkes aynı saniyeye eşitlenir
        Assert.Equal(bobResume, aliceResume, precision: 3);  // raporlayan dahil
    }

    [Fact]
    public async Task Chat_IsBroadcastToWholeRoom()
    {
        await using var alice = CreateConnection();
        await using var bob = CreateConnection();
        await alice.StartAsync();
        await bob.StartAsync();
        await alice.InvokeAsync<RoomStateSnapshot>("JoinRoom", "ROOM04", "alice");
        await bob.InvokeAsync<RoomStateSnapshot>("JoinRoom", "ROOM04", "bob");

        var bobChat = new TaskCompletionSource<ChatMessage>(TaskCreationOptions.RunContinuationsAsynchronously);
        bob.On<ChatMessage>("ChatReceived", msg => bobChat.TrySetResult(msg));

        await alice.InvokeAsync("SendChat", "ROOM04", "alice", "selam!");

        var received = await WaitAsync(bobChat);
        Assert.Equal("alice", received.Username);
        Assert.Equal("selam!", received.Text);
    }
}
