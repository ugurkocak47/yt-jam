using System.Collections.Concurrent;
using SyncStream.Api.Models;

namespace SyncStream.Api.Services;

/// <summary>
/// Geliştirme/test için bellek içi mağaza. Yeni kullanıcı 500 coin ile başlar.
/// Üretimde Supabase RPC tabanlı implementasyon kullanılır (bkz. ICustomizationStore).
/// </summary>
public sealed class InMemoryCustomizationStore : ICustomizationStore
{
    private const int StartingCoins = 500;

    private static readonly IReadOnlyList<CustomizationItem> Catalog =
    [
        new("theme-neon", CustomizationKind.Theme, "Neon Tema", 200,
            new Dictionary<string, string> { ["primary"] = "#39FF14" }),
        new("theme-sunset", CustomizationKind.Theme, "Gün Batımı Teması", 200,
            new Dictionary<string, string> { ["primary"] = "#FF5E5B" }),
        new("color-ocean", CustomizationKind.Color, "Okyanus Vurgusu", 100,
            new Dictionary<string, string> { ["primary"] = "#1CA9C9" }),
        new("emoji-fire", CustomizationKind.Emoji, "Ateş Emojisi", 50,
            new Dictionary<string, string> { ["emoji"] = "🔥" }),
        new("emoji-headphones", CustomizationKind.Emoji, "Kulaklık Emojisi", 50,
            new Dictionary<string, string> { ["emoji"] = "🎧" }),
        new("priority-song", CustomizationKind.PrioritySong, "Öncelikli Şarkı Hakkı", 150,
            new Dictionary<string, string> { ["uses"] = "1" }),
    ];

    private sealed class UserEntry
    {
        public int Coins = StartingCoins;
        public readonly HashSet<string> Owned = new(StringComparer.OrdinalIgnoreCase);
        public readonly HashSet<string> Equipped = new(StringComparer.OrdinalIgnoreCase);
    }

    private readonly ConcurrentDictionary<string, UserEntry> _users = new(StringComparer.OrdinalIgnoreCase);

    private UserEntry GetUser(string username) => _users.GetOrAdd(username, _ => new UserEntry());

    private static CustomizationItem? Find(string slug) =>
        Catalog.FirstOrDefault(i => string.Equals(i.Slug, slug, StringComparison.OrdinalIgnoreCase));

    public Task<IReadOnlyList<CustomizationItem>> GetCatalogAsync(CancellationToken ct = default) =>
        Task.FromResult(Catalog);

    public Task<UserStoreProfile> GetProfileAsync(string username, CancellationToken ct = default)
    {
        var user = GetUser(username);
        lock (user)
        {
            return Task.FromResult(
                new UserStoreProfile(username, user.Coins, [.. user.Owned], [.. user.Equipped]));
        }
    }

    public Task<PurchaseResult> PurchaseAsync(string username, string slug, CancellationToken ct = default)
    {
        var item = Find(slug);
        if (item is null) return Task.FromResult(PurchaseResult.NotFound);

        var user = GetUser(username);
        lock (user)
        {
            if (user.Owned.Contains(item.Slug)) return Task.FromResult(PurchaseResult.AlreadyOwned);
            if (user.Coins < item.PriceCoins) return Task.FromResult(PurchaseResult.InsufficientCoins);

            user.Coins -= item.PriceCoins;
            user.Owned.Add(item.Slug);
            return Task.FromResult(PurchaseResult.Success);
        }
    }

    public Task<bool> ConsumeAsync(string username, string slug, CancellationToken ct = default)
    {
        var item = Find(slug);
        if (item is null) return Task.FromResult(false);

        var user = GetUser(username);
        lock (user)
        {
            if (!user.Owned.Remove(item.Slug)) return Task.FromResult(false);
            user.Equipped.Remove(item.Slug);
            return Task.FromResult(true);
        }
    }

    public Task<EquipResult> EquipAsync(string username, string slug, CancellationToken ct = default)
    {
        var item = Find(slug);
        if (item is null) return Task.FromResult(EquipResult.NotFound);

        var user = GetUser(username);
        lock (user)
        {
            if (!user.Owned.Contains(item.Slug)) return Task.FromResult(EquipResult.NotOwned);

            // Aynı türden yalnızca bir öğe aktif olabilir (tek tema, tek renk...).
            user.Equipped.RemoveWhere(s => Find(s)?.Kind == item.Kind);
            user.Equipped.Add(item.Slug);
            return Task.FromResult(EquipResult.Success);
        }
    }
}
