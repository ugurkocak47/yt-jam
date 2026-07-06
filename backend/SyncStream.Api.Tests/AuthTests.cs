using System.IdentityModel.Tokens.Jwt;
using System.Net;
using System.Net.Http.Headers;
using System.Security.Claims;
using System.Text;
using Microsoft.AspNetCore.Http.Connections;
using Microsoft.AspNetCore.Mvc.Testing;
using Microsoft.AspNetCore.SignalR.Client;
using Microsoft.IdentityModel.Tokens;
using SyncStream.Api.Models;

namespace SyncStream.Api.Tests;

/// <summary>
/// SUPABASE_JWT_SECRET tanımlıyken Supabase Auth JWT doğrulamasını uçtan uca test eder.
/// Secret tanımlı DEĞİLKEN API'nin açık kaldığı diğer test sınıflarıyla örtük olarak doğrulanır.
/// </summary>
public sealed class AuthTests : IAsyncLifetime
{
    // Supabase JWT secret'ları uzun rastgele dizilerdir; HS256 için >= 32 bayt gerekir.
    private const string Secret = "test-secret-test-secret-test-secret-1234567890";

    private WebApplicationFactory<Program> _factory = null!;
    private HttpClient _client = null!;

    public Task InitializeAsync()
    {
        _factory = new WebApplicationFactory<Program>().WithWebHostBuilder(builder =>
            builder.UseSetting("SUPABASE_JWT_SECRET", Secret));
        _client = _factory.CreateClient();
        return Task.CompletedTask;
    }

    public async Task DisposeAsync()
    {
        _client.Dispose();
        await _factory.DisposeAsync();
    }

    private static string CreateToken(
        string secret = Secret,
        string audience = "authenticated",
        DateTime? expires = null)
    {
        var handler = new JwtSecurityTokenHandler();
        var expiresAt = expires ?? DateTime.UtcNow.AddHours(1);
        var token = handler.CreateJwtSecurityToken(
            audience: audience,
            subject: new ClaimsIdentity([new Claim("sub", Guid.NewGuid().ToString())]),
            notBefore: expiresAt.AddHours(-1),
            expires: expiresAt,
            signingCredentials: new SigningCredentials(
                new SymmetricSecurityKey(Encoding.UTF8.GetBytes(secret)),
                SecurityAlgorithms.HmacSha256));
        return handler.WriteToken(token);
    }

    [Fact]
    public async Task Health_StaysPublic()
    {
        var response = await _client.GetAsync("/health");
        Assert.Equal(HttpStatusCode.OK, response.StatusCode);
    }

    [Fact]
    public async Task StoreEndpoints_RejectMissingToken()
    {
        var response = await _client.GetAsync("/api/customizations");
        Assert.Equal(HttpStatusCode.Unauthorized, response.StatusCode);
    }

    [Fact]
    public async Task StoreEndpoints_AcceptValidToken()
    {
        _client.DefaultRequestHeaders.Authorization = new AuthenticationHeaderValue("Bearer", CreateToken());

        var response = await _client.GetAsync("/api/customizations");
        Assert.Equal(HttpStatusCode.OK, response.StatusCode);
    }

    [Theory]
    [InlineData("wrong-secret-wrong-secret-wrong-secret-000", "authenticated")] // yanlış imza
    [InlineData(Secret, "anon")]                                                // yanlış audience
    public async Task StoreEndpoints_RejectInvalidToken(string secret, string audience)
    {
        _client.DefaultRequestHeaders.Authorization =
            new AuthenticationHeaderValue("Bearer", CreateToken(secret, audience));

        var response = await _client.GetAsync("/api/customizations");
        Assert.Equal(HttpStatusCode.Unauthorized, response.StatusCode);
    }

    [Fact]
    public async Task StoreEndpoints_RejectExpiredToken()
    {
        _client.DefaultRequestHeaders.Authorization = new AuthenticationHeaderValue(
            "Bearer", CreateToken(expires: DateTime.UtcNow.AddMinutes(-10)));

        var response = await _client.GetAsync("/api/customizations");
        Assert.Equal(HttpStatusCode.Unauthorized, response.StatusCode);
    }

    [Fact]
    public async Task Hub_AcceptsTokenViaAccessTokenProvider()
    {
        await using var connection = new HubConnectionBuilder()
            .WithUrl("http://localhost/hubs/room", options =>
            {
                options.HttpMessageHandlerFactory = _ => _factory.Server.CreateHandler();
                options.Transports = HttpTransportType.LongPolling;
                // LongPolling'de header, WebSocket'te access_token query kullanılır;
                // her ikisi de AccessTokenProvider üzerinden beslenir.
                options.AccessTokenProvider = () => Task.FromResult<string?>(CreateToken());
            })
            .Build();

        await connection.StartAsync();
        var snapshot = await connection.InvokeAsync<RoomStateSnapshot>("JoinRoom", "AUTH01", "alice");
        Assert.Equal("AUTH01", snapshot.RoomCode);
    }

    [Fact]
    public async Task Hub_RejectsConnectionWithoutToken()
    {
        await using var connection = new HubConnectionBuilder()
            .WithUrl("http://localhost/hubs/room", options =>
            {
                options.HttpMessageHandlerFactory = _ => _factory.Server.CreateHandler();
                options.Transports = HttpTransportType.LongPolling;
            })
            .Build();

        await Assert.ThrowsAnyAsync<Exception>(() => connection.StartAsync());
    }
}
