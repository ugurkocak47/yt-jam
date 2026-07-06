using System.Text;
using Microsoft.AspNetCore.Authentication.JwtBearer;
using Microsoft.IdentityModel.Tokens;
using SyncStream.Api.Hubs;
using SyncStream.Api.Models;
using SyncStream.Api.Services;

var builder = WebApplication.CreateBuilder(args);

builder.Services.AddSingleton(TimeProvider.System);
builder.Services.AddSingleton<IRoomStateStore, InMemoryRoomStateStore>();

// SUPABASE_URL + SUPABASE_SERVICE_ROLE_KEY tanımlıysa kalıcı mağaza ve oda-durumu
// yazıcısı (PostgREST/RPC), değilse geliştirme/test için in-memory + no-op kullanılır.
var supabaseUrl = builder.Configuration["SUPABASE_URL"];
var supabaseKey = builder.Configuration["SUPABASE_SERVICE_ROLE_KEY"];
if (!string.IsNullOrWhiteSpace(supabaseUrl) && !string.IsNullOrWhiteSpace(supabaseKey))
{
    void ConfigureSupabase(HttpClient client)
    {
        client.BaseAddress = new Uri(supabaseUrl.TrimEnd('/') + "/rest/v1/");
        client.DefaultRequestHeaders.Add("apikey", supabaseKey);
        client.DefaultRequestHeaders.Authorization = new("Bearer", supabaseKey);
    }

    builder.Services.AddHttpClient<ICustomizationStore, SupabaseCustomizationStore>(ConfigureSupabase);
    builder.Services.AddHttpClient<IRoomStatePersistence, SupabaseRoomStatePersistence>(ConfigureSupabase);
}
else
{
    builder.Services.AddSingleton<ICustomizationStore, InMemoryCustomizationStore>();
    builder.Services.AddSingleton<IRoomStatePersistence, NoOpRoomStatePersistence>();
}

// SUPABASE_JWT_SECRET tanımlıysa Supabase Auth JWT'leri (HS256) doğrulanır ve
// hub + mağaza endpoint'leri kimlik doğrulama ister; tanımlı değilse API açıktır
// (geliştirme modu). Issuer, SUPABASE_URL varsa {url}/auth/v1 olarak doğrulanır.
var jwtSecret = builder.Configuration["SUPABASE_JWT_SECRET"];
var authEnabled = !string.IsNullOrWhiteSpace(jwtSecret);
if (authEnabled)
{
    builder.Services.AddAuthentication(JwtBearerDefaults.AuthenticationScheme)
        .AddJwtBearer(options =>
        {
            options.TokenValidationParameters = new TokenValidationParameters
            {
                ValidateIssuerSigningKey = true,
                IssuerSigningKey = new SymmetricSecurityKey(Encoding.UTF8.GetBytes(jwtSecret!)),
                ValidateAudience = true,
                ValidAudience = "authenticated",            // Supabase Auth kullanıcı token'ları
                ValidateIssuer = !string.IsNullOrWhiteSpace(supabaseUrl),
                ValidIssuer = string.IsNullOrWhiteSpace(supabaseUrl)
                    ? null : supabaseUrl.TrimEnd('/') + "/auth/v1",
                ClockSkew = TimeSpan.FromSeconds(30),
            };
            options.Events = new JwtBearerEvents
            {
                // WebSocket el sıkışmasında Authorization başlığı taşınamaz;
                // SignalR istemcisi token'ı access_token query parametresiyle gönderir.
                OnMessageReceived = context =>
                {
                    var accessToken = context.Request.Query["access_token"];
                    if (!string.IsNullOrEmpty(accessToken) &&
                        context.HttpContext.Request.Path.StartsWithSegments("/hubs"))
                    {
                        context.Token = accessToken;
                    }
                    return Task.CompletedTask;
                },
            };
        });
    builder.Services.AddAuthorization();
}

builder.Services.AddSignalR();

// Mobil istemciler (KMP) farklı origin'lerden bağlanır.
builder.Services.AddCors(options => options.AddDefaultPolicy(policy =>
    policy.SetIsOriginAllowed(_ => true)
          .AllowAnyHeader()
          .AllowAnyMethod()
          .AllowCredentials()));

var app = builder.Build();

app.UseCors();
if (authEnabled)
{
    app.UseAuthentication();
    app.UseAuthorization();
}

app.MapGet("/health", () => Results.Ok(new { status = "ok", time = DateTimeOffset.UtcNow }));

var hub = app.MapHub<RoomHub>("/hubs/room");
if (authEnabled) hub.RequireAuthorization();

// ---- Customization mağazası ----
var api = app.MapGroup("/api");
if (authEnabled) api.RequireAuthorization();

api.MapGet("/customizations", async (ICustomizationStore store, CancellationToken ct) =>
    Results.Ok(await store.GetCatalogAsync(ct)));

api.MapGet("/users/{username}/profile", async (string username, ICustomizationStore store, CancellationToken ct) =>
    Results.Ok(await store.GetProfileAsync(username, ct)));

api.MapPost("/users/{username}/purchase/{slug}", async (string username, string slug, ICustomizationStore store, CancellationToken ct) =>
    await store.PurchaseAsync(username, slug, ct) switch
    {
        PurchaseResult.Success => Results.Ok(await store.GetProfileAsync(username, ct)),
        PurchaseResult.AlreadyOwned => Results.Conflict(new { error = "already_owned" }),
        PurchaseResult.InsufficientCoins => Results.BadRequest(new { error = "insufficient_coins" }),
        _ => Results.NotFound(new { error = "not_found" }),
    });

api.MapPost("/users/{username}/equip/{slug}", async (string username, string slug, ICustomizationStore store, CancellationToken ct) =>
    await store.EquipAsync(username, slug, ct) switch
    {
        EquipResult.Success => Results.Ok(await store.GetProfileAsync(username, ct)),
        EquipResult.NotOwned => Results.BadRequest(new { error = "not_owned" }),
        _ => Results.NotFound(new { error = "not_found" }),
    });

app.Run();

// WebApplicationFactory tabanlı entegrasyon testleri için.
public partial class Program;
