using System.Net;
using System.Text;
using System.Text.Json;
using Microsoft.AspNetCore.Http.Connections;
using Microsoft.AspNetCore.Mvc.Testing;
using Microsoft.AspNetCore.SignalR.Client;
using Microsoft.AspNetCore.TestHost;
using Microsoft.Extensions.DependencyInjection;
using SyncStream.Api.Models;
using SyncStream.Api.Services;

namespace SyncStream.Api.Tests;

/// <summary>Oda durumunun Supabase'e best-effort yazılması.</summary>
public class RoomStatePersistenceTests
{
    // ---- SupabaseRoomStatePersistence: RPC istek şekli ----------------------

    private sealed class RecordingHandler : HttpMessageHandler
    {
        public string? Path;
        public string? Body;
        protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken ct)
        {
            Path = request.RequestUri!.PathAndQuery;
            Body = request.Content is null ? "" : await request.Content.ReadAsStringAsync(ct);
            return new HttpResponseMessage(HttpStatusCode.OK)
            {
                Content = new StringContent("\"saved\"", Encoding.UTF8, "application/json"),
            };
        }
    }

    [Fact]
    public async Task Save_PostsRpcWithMappedState()
    {
        var handler = new RecordingHandler();
        var persistence = new SupabaseRoomStatePersistence(new HttpClient(handler)
        {
            BaseAddress = new Uri("https://example.supabase.co/rest/v1/"),
        });

        await persistence.SaveAsync(new RoomStateSnapshot(
            "ROOM42", "vid9", PlaybackStatus.AdWait, 73.5, DateTimeOffset.UtcNow, ["ayse"]));

        Assert.Equal("/rest/v1/rpc/service_save_room_state", handler.Path);
        using var doc = JsonDocument.Parse(handler.Body!);
        Assert.Equal("ROOM42", doc.RootElement.GetProperty("p_code").GetString());
        Assert.Equal("vid9", doc.RootElement.GetProperty("p_video_id").GetString());
        Assert.Equal("AD_WAIT", doc.RootElement.GetProperty("p_state").GetString());
        Assert.Equal(73.5, doc.RootElement.GetProperty("p_position").GetDouble());
    }

    [Theory]
    [InlineData(PlaybackStatus.Idle, "IDLE")]
    [InlineData(PlaybackStatus.Playing, "PLAYING")]
    [InlineData(PlaybackStatus.Paused, "PAUSED")]
    [InlineData(PlaybackStatus.AdWait, "AD_WAIT")]
    public void StatusMapping_MatchesDbCheckConstraint(PlaybackStatus status, string expected) =>
        Assert.Equal(expected, SupabaseRoomStatePersistence.MapStatus(status));

    // ---- Best-effort garantisi: yazma hatası hub akışını bozmaz -------------

    private sealed class ThrowingPersistence : IRoomStatePersistence
    {
        public int Attempts;
        public Task SaveAsync(RoomStateSnapshot snapshot, CancellationToken ct = default)
        {
            Attempts++;
            throw new HttpRequestException("supabase down");
        }
    }

    [Fact]
    public async Task PersistenceFailure_DoesNotBreakStateSync()
    {
        var throwing = new ThrowingPersistence();
        await using var factory = new WebApplicationFactory<Program>().WithWebHostBuilder(builder =>
            builder.ConfigureTestServices(services =>
                services.AddSingleton<IRoomStatePersistence>(throwing)));

        HubConnection Connect() => new HubConnectionBuilder()
            .WithUrl("http://localhost/hubs/room", options =>
            {
                options.HttpMessageHandlerFactory = _ => factory.Server.CreateHandler();
                options.Transports = HttpTransportType.LongPolling;
            })
            .Build();

        await using var alice = Connect();
        await using var bob = Connect();
        await alice.StartAsync();
        await bob.StartAsync();
        await alice.InvokeAsync<RoomStateSnapshot>("JoinRoom", "PERS01", "alice");
        await bob.InvokeAsync<RoomStateSnapshot>("JoinRoom", "PERS01", "bob");

        var received = new TaskCompletionSource<double>(TaskCreationOptions.RunContinuationsAsynchronously);
        bob.On<double>("Play", pos => received.TrySetResult(pos));

        // Persistence her çağrıda fırlatıyor; Play yine de yayınlanmalı.
        await alice.InvokeAsync("Play", "PERS01", 12.0);

        // Playing durumunda pozisyon duvar saatiyle ilerler; küçük tolerans yeterli.
        Assert.Equal(12.0, await received.Task.WaitAsync(TimeSpan.FromSeconds(10)), precision: 1);
        Assert.True(throwing.Attempts > 0, "Persistence denenmiş olmalı");
    }
}
