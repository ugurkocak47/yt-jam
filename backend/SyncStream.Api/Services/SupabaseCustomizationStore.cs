using System.Net.Http.Json;
using System.Text.Json;
using System.Text.Json.Serialization;
using SyncStream.Api.Models;

namespace SyncStream.Api.Services;

/// <summary>
/// Supabase (PostgREST + RPC) üzerinde kalıcı mağaza.
///
/// HttpClient DI'da yapılandırılır: BaseAddress = {SUPABASE_URL}/rest/v1/,
/// `apikey` + `Authorization: Bearer {SUPABASE_SERVICE_ROLE_KEY}` başlıkları.
/// Satın alma/kuşanma, 0002 migration'ındaki security-definer service RPC'lerine
/// devredilir; coin düşümü veritabanında atomiktir. Kullanıcılar Supabase Auth
/// üzerinden açılır — burada otomatik kullanıcı oluşturma YOKTUR (bilinmeyen
/// kullanıcı 0 coin / boş envanter profili görür).
/// </summary>
public sealed class SupabaseCustomizationStore(HttpClient http) : ICustomizationStore
{
    private static readonly JsonSerializerOptions Json = new(JsonSerializerDefaults.Web);

    // -- PostgREST satır/RPC şekilleri (snake_case) --------------------------

    private sealed record CatalogRow(
        [property: JsonPropertyName("slug")] string Slug,
        [property: JsonPropertyName("kind")] string Kind,
        [property: JsonPropertyName("title")] string Title,
        [property: JsonPropertyName("payload")] JsonElement Payload,
        [property: JsonPropertyName("price_coins")] int PriceCoins);

    private sealed record ProfileRow(
        [property: JsonPropertyName("coins")] int Coins,
        [property: JsonPropertyName("owned")] string[] Owned,
        [property: JsonPropertyName("equipped")] string[] Equipped);

    public async Task<IReadOnlyList<CustomizationItem>> GetCatalogAsync(CancellationToken ct = default)
    {
        var rows = await http.GetFromJsonAsync<List<CatalogRow>>(
            "customizations?select=slug,kind,title,payload,price_coins&is_active=eq.true&order=slug",
            Json, ct) ?? [];

        return [.. rows.Select(r => new CustomizationItem(
            r.Slug, ParseKind(r.Kind), r.Title, r.PriceCoins, ParsePayload(r.Payload)))];
    }

    public async Task<UserStoreProfile> GetProfileAsync(string username, CancellationToken ct = default)
    {
        var row = await RpcAsync<ProfileRow>("service_get_store_profile", new { p_username = username }, ct);
        return new UserStoreProfile(username, row?.Coins ?? 0, row?.Owned ?? [], row?.Equipped ?? []);
    }

    public async Task<PurchaseResult> PurchaseAsync(string username, string slug, CancellationToken ct = default)
    {
        var code = await RpcAsync<string>(
            "service_purchase_customization", new { p_username = username, p_slug = slug }, ct);
        return code switch
        {
            "success" => PurchaseResult.Success,
            "already_owned" => PurchaseResult.AlreadyOwned,
            "insufficient_coins" => PurchaseResult.InsufficientCoins,
            _ => PurchaseResult.NotFound,
        };
    }

    public async Task<EquipResult> EquipAsync(string username, string slug, CancellationToken ct = default)
    {
        var code = await RpcAsync<string>(
            "service_equip_customization", new { p_username = username, p_slug = slug }, ct);
        return code switch
        {
            "success" => EquipResult.Success,
            "not_owned" => EquipResult.NotOwned,
            _ => EquipResult.NotFound,
        };
    }

    public async Task<bool> ConsumeAsync(string username, string slug, CancellationToken ct = default)
    {
        var code = await RpcAsync<string>(
            "service_consume_customization", new { p_username = username, p_slug = slug }, ct);
        return code == "success";
    }

    // -- yardımcılar ---------------------------------------------------------

    private async Task<T?> RpcAsync<T>(string function, object args, CancellationToken ct)
    {
        using var response = await http.PostAsJsonAsync($"rpc/{function}", args, Json, ct);
        response.EnsureSuccessStatusCode();
        return await response.Content.ReadFromJsonAsync<T>(Json, ct);
    }

    private static CustomizationKind ParseKind(string kind) => kind switch
    {
        "emoji" => CustomizationKind.Emoji,
        "theme" => CustomizationKind.Theme,
        "color" => CustomizationKind.Color,
        "priority_song" => CustomizationKind.PrioritySong,
        _ => throw new InvalidOperationException($"Bilinmeyen customization kind: '{kind}'"),
    };

    private static Dictionary<string, string> ParsePayload(JsonElement payload)
    {
        var result = new Dictionary<string, string>();
        if (payload.ValueKind != JsonValueKind.Object) return result;

        foreach (var prop in payload.EnumerateObject())
        {
            result[prop.Name] = prop.Value.ValueKind == JsonValueKind.String
                ? prop.Value.GetString()!
                : prop.Value.GetRawText();
        }
        return result;
    }
}
