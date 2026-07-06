using SyncStream.Api.Models;
using SyncStream.Api.Services;

namespace SyncStream.Api.Tests;

public class CustomizationStoreTests
{
    [Fact]
    public async Task NewUser_StartsWithCoinsAndEmptyInventory()
    {
        var store = new InMemoryCustomizationStore();
        var profile = await store.GetProfileAsync("ayse");

        Assert.Equal(500, profile.Coins);
        Assert.Empty(profile.OwnedSlugs);
        Assert.Empty(profile.EquippedSlugs);
    }

    [Fact]
    public async Task Purchase_DeductsCoinsAndAddsToInventory()
    {
        var store = new InMemoryCustomizationStore();

        var result = await store.PurchaseAsync("ayse", "theme-neon");   // 200 coin

        Assert.Equal(PurchaseResult.Success, result);
        var profile = await store.GetProfileAsync("ayse");
        Assert.Equal(300, profile.Coins);
        Assert.Contains("theme-neon", profile.OwnedSlugs);
    }

    [Fact]
    public async Task Purchase_FailsWhenAlreadyOwnedOrInsufficient()
    {
        var store = new InMemoryCustomizationStore();
        await store.PurchaseAsync("ayse", "theme-neon");      // 300 kaldı
        await store.PurchaseAsync("ayse", "theme-sunset");    // 100 kaldı

        Assert.Equal(PurchaseResult.AlreadyOwned, await store.PurchaseAsync("ayse", "theme-neon"));
        Assert.Equal(PurchaseResult.InsufficientCoins, await store.PurchaseAsync("ayse", "priority-song")); // 150 > 100
        Assert.Equal(PurchaseResult.NotFound, await store.PurchaseAsync("ayse", "yok-boyle-bir-sey"));
        Assert.Equal(100, (await store.GetProfileAsync("ayse")).Coins);   // başarısız denemeler coin düşürmez
    }

    [Fact]
    public async Task Equip_RequiresOwnership_AndReplacesSameKind()
    {
        var store = new InMemoryCustomizationStore();
        Assert.Equal(EquipResult.NotOwned, await store.EquipAsync("ayse", "theme-neon"));

        await store.PurchaseAsync("ayse", "theme-neon");
        await store.PurchaseAsync("ayse", "theme-sunset");

        Assert.Equal(EquipResult.Success, await store.EquipAsync("ayse", "theme-neon"));
        Assert.Equal(EquipResult.Success, await store.EquipAsync("ayse", "theme-sunset"));

        var equipped = (await store.GetProfileAsync("ayse")).EquippedSlugs;
        Assert.Single(equipped);                              // aynı türden tek öğe aktif
        Assert.Contains("theme-sunset", equipped);
    }

    [Fact]
    public async Task UsersAreIsolated()
    {
        var store = new InMemoryCustomizationStore();
        await store.PurchaseAsync("ayse", "emoji-fire");

        Assert.DoesNotContain("emoji-fire", (await store.GetProfileAsync("mehmet")).OwnedSlugs);
        Assert.Equal(500, (await store.GetProfileAsync("mehmet")).Coins);
    }
}
