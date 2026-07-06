namespace SyncStream.Api.Models;

/// <summary>Satın alınabilir özelleştirme türleri.</summary>
public enum CustomizationKind
{
    Emoji,
    Theme,
    Color,
    PrioritySong
}

/// <summary>Katalog öğesi. Payload, türe göre serbest içerik taşır (örn. renk hex'i, emoji).</summary>
public sealed record CustomizationItem(
    string Slug,
    CustomizationKind Kind,
    string Title,
    int PriceCoins,
    IReadOnlyDictionary<string, string> Payload);

/// <summary>Kullanıcının mağaza görünümü: bakiye + sahip olunan + kuşanılan.</summary>
public sealed record UserStoreProfile(
    string Username,
    int Coins,
    IReadOnlyCollection<string> OwnedSlugs,
    IReadOnlyCollection<string> EquippedSlugs);

public enum PurchaseResult
{
    Success,
    AlreadyOwned,
    InsufficientCoins,
    NotFound
}

public enum EquipResult
{
    Success,
    NotOwned,
    NotFound
}
