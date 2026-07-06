using System.Net;
using System.Net.Http.Json;
using Microsoft.AspNetCore.Mvc.Testing;
using SyncStream.Api.Models;

namespace SyncStream.Api.Tests;

public sealed class StoreEndpointsTests : IClassFixture<WebApplicationFactory<Program>>
{
    private readonly HttpClient _client;

    public StoreEndpointsTests(WebApplicationFactory<Program> factory) =>
        _client = factory.CreateClient();

    [Fact]
    public async Task Catalog_IsServed()
    {
        var catalog = await _client.GetFromJsonAsync<List<CustomizationItem>>("/api/customizations");

        Assert.NotNull(catalog);
        Assert.Contains(catalog, i => i.Slug == "theme-neon");
    }

    [Fact]
    public async Task PurchaseAndEquip_FlowWorksOverHttp()
    {
        var purchase = await _client.PostAsync("/api/users/testuser/purchase/theme-neon", null);
        purchase.EnsureSuccessStatusCode();
        var profile = await purchase.Content.ReadFromJsonAsync<UserStoreProfile>();
        Assert.NotNull(profile);
        Assert.Equal(300, profile.Coins);
        Assert.Contains("theme-neon", profile.OwnedSlugs);

        var equip = await _client.PostAsync("/api/users/testuser/equip/theme-neon", null);
        equip.EnsureSuccessStatusCode();
        var equipped = await equip.Content.ReadFromJsonAsync<UserStoreProfile>();
        Assert.Contains("theme-neon", equipped!.EquippedSlugs);

        // İkinci satın alma denemesi 409 döner.
        var again = await _client.PostAsync("/api/users/testuser/purchase/theme-neon", null);
        Assert.Equal(HttpStatusCode.Conflict, again.StatusCode);
    }

    [Fact]
    public async Task EquipWithoutOwnership_IsRejected()
    {
        var equip = await _client.PostAsync("/api/users/pooruser/equip/theme-neon", null);
        Assert.Equal(HttpStatusCode.BadRequest, equip.StatusCode);
    }
}
