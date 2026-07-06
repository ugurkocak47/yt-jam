# SyncStream

YouTube üzerinden **senkronize müzik dinleme** uygulaması. Müzik dosyası değil,
oynatıcı **durumu** (play / pause / seek / timestamp) senkronize edilir — *State Sync* mimarisi.

## Mimari kurallar

1. **İçerik indirme / cache yok** — hiçbir ses/video parse edilmez veya saklanmaz.
2. **Resmî YouTube IFrame Player** — UI'da her zaman görünür "Mini Player" (gizlenemez).
3. **Yalnızca görsel banner reklam** — sesli reklam yok; reklam alanı oynatıcıdan izole.
4. **State Sync** — oynatıcı durumu SignalR üzerinden yayınlanır.

## Depo düzeni

```
backend/
  SyncStream.Api/        .NET 10 WebAPI + SignalR RoomHub
  SyncStream.Api.Tests/  xUnit birim testleri (Ad-Compensation dahil)
  SyncStream.slnx
supabase/
  migrations/0001_init.sql                    users, rooms, room_members, customizations (+RLS)
  migrations/0002_store_service_api.sql       katalog seed + service-role mağaza RPC'leri
  migrations/0003_consume_customization.sql   tek kullanımlık hak tüketimi (priority-song)
  migrations/0004_room_state_persistence.sql  oda son-durumu yazma RPC'si
mobile/
  composeApp/            KMP + Compose Multiplatform (Android + iOS)
  iosApp/                SwiftUI sarmalayıcı (Mac'te XcodeGen ile proje üretilir)
docker-compose.yml
```

Mobil derleme: `cd mobile && ./gradlew :composeApp:assembleDebug` (JDK 17+ gerekir;
bu makinede `gradle.properties` Android Studio JBR'ına işaret eder).
Testler: `./gradlew :composeApp:testDebugUnitTest`

## Çalıştırma

```bash
# Testler
dotnet test backend/SyncStream.slnx

# Lokal API
dotnet run --project backend/SyncStream.Api
# GET  /health
# HUB  /hubs/room  (SignalR)

# Docker
docker compose up --build
```

Supabase şemasını uygulamak için: `supabase db push` (Supabase CLI, proje bağlıyken)
veya `supabase/migrations/0001_init.sql` dosyasını SQL Editor'de çalıştırın.
Gizli anahtarlar `.env` üzerinden verilir (bkz. `docker-compose.yml`): `SUPABASE_URL`,
`SUPABASE_SERVICE_ROLE_KEY`, `SUPABASE_JWT_SECRET`.

**Mağaza kalıcılığı:** `SUPABASE_URL` + `SUPABASE_SERVICE_ROLE_KEY` tanımlıysa backend,
mağaza işlemlerini Supabase'e (PostgREST + `service_*` RPC'leri, 0002 migration) devreder;
tanımlı değilse in-memory mağaza kullanılır (yeni kullanıcı 500 coin). Supabase modunda
kullanıcılar Supabase Auth ile açılır — backend kullanıcı oluşturmaz.

**Kimlik doğrulama:** `SUPABASE_JWT_SECRET` tanımlıysa `/api/*` ve `/hubs/room`,
Supabase Auth JWT'si (HS256, `aud=authenticated`) ister; `/health` açık kalır.
SignalR istemcisi token'ı `access_token` query parametresiyle gönderir (WebSocket
el sıkışması header taşıyamaz). `SUPABASE_URL` de tanımlıysa issuer
(`{url}/auth/v1`) ayrıca doğrulanır. Secret tanımlı değilse API açıktır (geliştirme modu).

Mobil istemci tarafında karşılığı `AuthSession.accessToken`'dır: login sonrası bu tek
değer set edilir; `StoreApi` her isteğe `Authorization: Bearer` başlığını,
`SignalRConnection` hub URL'sine `access_token` parametresini otomatik ekler
(token null iken her ikisi de anonim çalışır).

**Mobil login akışı:** `SupabaseConfig.url` + `SupabaseConfig.anonKey` (public anon
anahtar — service-role mobil uygulamaya asla konmaz) set edilirse uygulama GoTrue
e-posta/şifre giriş ekranıyla açılır (`LoginScreen` + `AuthApi`: signin/signup/refresh,
e-posta doğrulaması bekleyen kayıtlar dahil). Yapılandırılmazsa veya "Misafir olarak
devam et" seçilirse anonim akış çalışır.

**Token yenileme:** `StoreApi` 401 aldığında `SessionRefresher` üzerinden
`AuthApi.refresh` çağrılır ve istek taze token'la BİR kez yeniden denenir (sonsuz
döngü yok, eşzamanlı 401'ler mutex ile teklenir). Refresh token reddedilirse oturum
kapatılır ve istekler anonim sürer.

## SignalR sözleşmesi (RoomHub)

İstemci → sunucu: `JoinRoom`, `LeaveRoom`, `SetVideo`, `Play`, `Pause`, `Seek`,
`EnqueueVideo(code, videoId, username, priority) → bool`, `PlayNextVideo`,
`ReportAdStarted` (PAUSE_SYNC_AD), `ReportAdEnded`, `SendChat`.

Sunucu → istemci: `StateSnapshot`, `Play`, `Pause`, `SeekTo`, `VideoChanged`,
`QueueUpdated(queue)`, `AdWaitStarted`, `AdWaitEnded(position)`, `MemberJoined`,
`MemberLeft`, `ChatReceived`.

### Şarkı kuyruğu ve öncelikli şarkı hakkı

`EnqueueVideo` FIFO kuyruğa ekler; `priority=true` istekler normal isteklerin önüne
(önceki öncelikli isteklerin arkasına) yerleşir ve kullanıcının satın aldığı bir
`priority-song` hakkını harcar (0003 migration: `service_consume_customization`).
Hakkı yoksa çağrı `false` döner, kuyruk değişmez. `PlayNextVideo` kuyruğun başını
çalınan video yapar (SetVideo ile aynı geçiş: Paused/0). Kuyruk, geç katılanlara
`StateSnapshot.queue` içinde gelir.

### Oda durumu kalıcılığı

Supabase yapılandırılmışsa hub, her durum değişiminde (SetVideo/Play/Pause/Seek/
reklam telafisi bitişi/PlayNextVideo) son bilinen durumu `service_save_room_state`
RPC'siyle (0004 migration) `rooms` tablosuna yazar. Yazma **best-effort**'tur: hata
yalnızca loglanır, senkronizasyon akışı asla bozulmaz. RPC sadece `rooms`'ta kayıtlı
odaları günceller; geçici (yalnızca kodla kurulan) odalar sessizce atlanır.

### Ad-Compensation akışı

1. Bir üyenin IFrame oynatıcısı reklama girer → istemci `ReportAdStarted(code, pos)` gönderir.
2. Backend odayı `AD_WAIT` durumunda dondurur, diğer herkese `Pause` yayınlar.
3. Reklam biten üye `ReportAdEnded(code, pos)` gönderir; bekleyen kalmayınca backend
   bildirilen **en güncel** timestamp ile herkese `AdWaitEnded(position)` yayınlar →
   istemciler `seekTo(position)` + `play` yapar.
4. Reklam bekleyen üye odadan koparsa oda otomatik devam eder.

## Yol haritası

- [x] Adım 1 — Supabase şemaları, .NET 10 SignalR backend, Docker
- [x] Adım 2 — KMP projesi + Compose Multiplatform UI iskeleti (`mobile/`)
- [x] Adım 3 — YouTube IFrame Mini Player entegrasyonu (expect/actual; iOS derlemesi Mac'te doğrulanmalı)
- [x] Adım 4 — SignalR istemcisi (Ktor WS üzerinde JSON protokolü) + Ad-Compensation + seek toleransı
- [x] Adım 5 — Banner reklam izolasyonu + customization mağazası (mağaza API'si, tema/renk kuşanma, öncelikli şarkı hakkı; gerçek reklam SDK'sı ve Supabase kalıcılığı entegrasyon aşamasına bırakıldı)
