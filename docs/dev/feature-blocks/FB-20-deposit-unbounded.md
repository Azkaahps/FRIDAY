# FB-20 — Deposit chest tanpa batas jarak (+ chunk guard)

**Lane D · Size XS · Branch `fb/20-deposit-unbounded` · Status: done (2026-12-12)**

## Goal

Jarvis mau berjalan ke chest deposit sejauh apa pun, bukan menolak di atas 64 blok.
Penolakan hanya saat chunk chest belum aktif. Anti-stuck tetap seperti sekarang.

## Audit first (sudah dikerjakan)

- `jarvis-core/src/main/java/com/gadgetman/jarvis/npc/DepositManager.java:75`
  `private static final double MAX_DEPOSIT_DISTANCE = 64.0;` — hardcode.
- Dipakai di `DepositManager.java:241`:
  `if (dist > MAX_DEPOSIT_DISTANCE) { … host.say(player, "The chest is rather far from here, sir. I'll hold onto things for now."); }`
- Watchdog lain di file yang sama: `lastPos` progress check (`:250`), `stalled > WALK_NUDGE_TICKS`
  → `butler.cancelNavigation()` + `butler.teleport(standAt, …)` (jalan terakhir).
- `config.yml` sudah punya `mining.navigator-range: 64.0` (baris 456) dan
  `mining.use-async-pathfinder: true` (457). Navigator berhenti di luar range ini.

## Implementation

1. `DepositManager`: `MAX_DEPOSIT_DISTANCE` tetap sebagai default, nilainya dibaca dari config
   (`chest.max-deposit-distance`, default 64, `0` atau negatif = tanpa batas).
2. Guard baru menggantikan penolakan jarak: kalau `!world.isChunkLoaded(chestPos)`
   (atau chunk belum dimuat per `core/platform/World`), batal dan lapor
   "The chest is in a chunk nobody has loaded, sir. I'll hold onto things for now."
   Jangan teleport, jangan nudge.
3. Saat batas jarak dinaikkan/dimatikan, ikut naikkan efektif `navigator-range`
   (`mining.navigator-range`) minimal sebesar jarak rencana — kalau tidak, navigator berhenti
   di tengah jalan dan watchdog yang akan mengambil alih (tidak diinginkan).
4. Teleport nudge: tetap ada, tapi hanya setelah N siklus repath gagal DAN jarak < 32 blok.

## Config

```yaml
chest:
  max-deposit-distance: 0        # 0 = tanpa batas; >0 = plafon blok
  require-loaded-chunk: true     # jangan berangkat kalau chunk chest belum aktif
  teleport-nudge-max-range: 32   # nudge hanya untuk jarak dekat
```

## Files

`npc/DepositManager.java`, `core/platform/World.java` (+ impl Paper & stub mod),
`jarvis-paper/src/main/resources/config.yml`, `docs/configuration.md`, `CHANGELOG.md`.

## Unit tests

`npc/DepositManagerTest.java` (fake world/npc):
- jarak 100 blok, batas 0 → tidak menolak, navigasi dijalankan.
- jarak 100 blok, batas 64 → tetap menolak (perilaku lama saat config default).
- chunk chest belum loaded + `require-loaded-chunk: true` → batal dengan pesan chunk, tanpa teleport.
- stalled 3 siklus, jarak 20 → teleport; jarak 80 → tidak teleport, lapor saja.

## In-game test

```
/jarvis chest            # daftarkan chest
/jarvis deposit          # dari jarak >100 blok
expect: dia berjalan, bukan "The chest is rather far from here"
```
