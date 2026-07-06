using SyncStream.Api.Models;

namespace SyncStream.Api.Services;

/// <summary>
/// Özelleştirme kataloğu ve kullanıcı envanteri.
/// Geliştirmede in-memory implementasyon kullanılır; üretimde Supabase
/// PostgREST/RPC tabanlı <see cref="SupabaseCustomizationStore"/> devreye girer
/// (satın alma coin düşümüyle atomik olarak veritabanında yapılır).
/// </summary>
public interface ICustomizationStore
{
    Task<IReadOnlyList<CustomizationItem>> GetCatalogAsync(CancellationToken ct = default);
    Task<UserStoreProfile> GetProfileAsync(string username, CancellationToken ct = default);
    Task<PurchaseResult> PurchaseAsync(string username, string slug, CancellationToken ct = default);

    /// <summary>Kuşanma: aynı türden önceki öğe otomatik çıkarılır (tek tema/renk aktif olur).</summary>
    Task<EquipResult> EquipAsync(string username, string slug, CancellationToken ct = default);

    /// <summary>Tek kullanımlık hakkı (örn. priority-song) harcar: envanterden düşer.
    /// Kullanıcı öğeye sahip değilse false döner.</summary>
    Task<bool> ConsumeAsync(string username, string slug, CancellationToken ct = default);
}
