using System.Net;
using System.Text;
using System.Text.Json;
using SyncStream.Api.Models;
using SyncStream.Api.Services;

namespace SyncStream.Api.Tests;

/// <summary>
/// SupabaseCustomizationStore, PostgREST'e giden istekleri sahte bir
/// HttpMessageHandler ile doğrulanır — canlı Supabase gerekmez.
/// </summary>
public class SupabaseCustomizationStoreTests
{
    private sealed class FakeHandler(Func<HttpRequestMessage, string, (HttpStatusCode, string)> respond)
        : HttpMessageHandler
    {
        public readonly List<(string Path, string Body)> Requests = [];

        protected override async Task<HttpResponseMessage> SendAsync(
            HttpRequestMessage request, CancellationToken ct)
        {
            var body = request.Content is null ? "" : await request.Content.ReadAsStringAsync(ct);
            Requests.Add((request.RequestUri!.PathAndQuery, body));

            var (status, json) = respond(request, body);
            return new HttpResponseMessage(status)
            {
                Content = new StringContent(json, Encoding.UTF8, "application/json"),
            };
        }
    }

    private static (SupabaseCustomizationStore Store, FakeHandler Handler) Create(
        Func<HttpRequestMessage, string, (HttpStatusCode, string)> respond)
    {
        var handler = new FakeHandler(respond);
        var http = new HttpClient(handler) { BaseAddress = new Uri("https://example.supabase.co/rest/v1/") };
        return (new SupabaseCustomizationStore(http), handler);
    }

    [Fact]
    public async Task Catalog_ParsesKindAndPayloadFromPostgrest()
    {
        var (store, handler) = Create((_, _) => (HttpStatusCode.OK, """
            [
              {"slug":"theme-neon","kind":"theme","title":"Neon Tema",
               "payload":{"primary":"#39FF14"},"price_coins":200},
              {"slug":"priority-song","kind":"priority_song","title":"Öncelikli Şarkı Hakkı",
               "payload":{"uses":"1"},"price_coins":150}
            ]
            """));

        var catalog = await store.GetCatalogAsync();

        Assert.Equal(2, catalog.Count);
        var theme = catalog[0];
        Assert.Equal("theme-neon", theme.Slug);
        Assert.Equal(CustomizationKind.Theme, theme.Kind);
        Assert.Equal(200, theme.PriceCoins);
        Assert.Equal("#39FF14", theme.Payload["primary"]);
        Assert.Equal(CustomizationKind.PrioritySong, catalog[1].Kind);

        // is_active filtresi PostgREST sorgusunda uygulanmalı.
        Assert.Contains("is_active=eq.true", handler.Requests.Single().Path);
    }

    [Fact]
    public async Task Profile_MapsRpcJson_AndUnknownUserGetsEmptyProfile()
    {
        var (store, _) = Create((_, _) => (HttpStatusCode.OK,
            """{"coins":350,"owned":["theme-neon","emoji-fire"],"equipped":["theme-neon"]}"""));

        var profile = await store.GetProfileAsync("ayse");

        Assert.Equal("ayse", profile.Username);
        Assert.Equal(350, profile.Coins);
        Assert.Equal(["theme-neon", "emoji-fire"], profile.OwnedSlugs);
        Assert.Equal(["theme-neon"], profile.EquippedSlugs);

        // Bilinmeyen kullanıcı: RPC 0 coin / boş listeler döndürür.
        var (emptyStore, _) = Create((_, _) => (HttpStatusCode.OK,
            """{"coins":0,"owned":[],"equipped":[]}"""));
        var empty = await emptyStore.GetProfileAsync("bilinmeyen");
        Assert.Equal(0, empty.Coins);
        Assert.Empty(empty.OwnedSlugs);
    }

    [Theory]
    [InlineData("success", PurchaseResult.Success)]
    [InlineData("already_owned", PurchaseResult.AlreadyOwned)]
    [InlineData("insufficient_coins", PurchaseResult.InsufficientCoins)]
    [InlineData("not_found", PurchaseResult.NotFound)]
    public async Task Purchase_MapsRpcResultCodes(string code, PurchaseResult expected)
    {
        var (store, handler) = Create((_, _) => (HttpStatusCode.OK, $"\"{code}\""));

        Assert.Equal(expected, await store.PurchaseAsync("ayse", "theme-neon"));

        // RPC'ye kullanıcı adı ve slug parametre olarak gitmeli.
        var (path, body) = handler.Requests.Single();
        Assert.Equal("/rest/v1/rpc/service_purchase_customization", path);
        using var doc = JsonDocument.Parse(body);
        Assert.Equal("ayse", doc.RootElement.GetProperty("p_username").GetString());
        Assert.Equal("theme-neon", doc.RootElement.GetProperty("p_slug").GetString());
    }

    [Theory]
    [InlineData("success", EquipResult.Success)]
    [InlineData("not_owned", EquipResult.NotOwned)]
    [InlineData("not_found", EquipResult.NotFound)]
    public async Task Equip_MapsRpcResultCodes(string code, EquipResult expected)
    {
        var (store, handler) = Create((_, _) => (HttpStatusCode.OK, $"\"{code}\""));

        Assert.Equal(expected, await store.EquipAsync("ayse", "theme-neon"));
        Assert.Equal("/rest/v1/rpc/service_equip_customization", handler.Requests.Single().Path);
    }

    [Theory]
    [InlineData("success", true)]
    [InlineData("not_owned", false)]
    [InlineData("not_found", false)]
    public async Task Consume_MapsRpcResultCodes(string code, bool expected)
    {
        var (store, handler) = Create((_, _) => (HttpStatusCode.OK, $"\"{code}\""));

        Assert.Equal(expected, await store.ConsumeAsync("ayse", "priority-song"));
        Assert.Equal("/rest/v1/rpc/service_consume_customization", handler.Requests.Single().Path);
    }

    [Fact]
    public async Task ServerError_Throws_InsteadOfSilentlyFailing()
    {
        var (store, _) = Create((_, _) => (HttpStatusCode.InternalServerError, """{"message":"boom"}"""));

        await Assert.ThrowsAsync<HttpRequestException>(() => store.PurchaseAsync("ayse", "theme-neon"));
    }
}
