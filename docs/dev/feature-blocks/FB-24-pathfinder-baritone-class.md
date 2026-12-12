# FB-24 — Pathfinding kelas Baritone (planner kita, Citizens yang jalan)

**Lane H (baru) · Size L · Branch `fb/24-pathfinder` · Status: done (2026-12-12)**

## Goal

Gerak Jarvis berhenti kelihatan bodoh: tidak menyerah di jarak 64 blok, tidak diam lalu
teleport, bisa memilih menembus/memanjat/melompati/menurun rintangan seperti Baritone —
dengan tetap ada pencegahan nyangkut.

## Keputusan lisensi (dikunci)

Baritone **tidak** di-vendor. Baritone = mod **client** (LGPL-3.0, 48.797 LOC, 392 file,
389 di antaranya ber-header LGPL) dan menggerakkan pemain client lewat simulasi input
(`LookBehavior`, `IPlayerContext` dipakai 26 file, `BlockStateInterface` butuh client chunk
provider). Butler kita di Paper adalah NPC **sisi server**.

Yang diambil hanya **perilaku** dan model biaya (algoritma/perilaku tidak berhak cipta),
diimplementasi ulang di `jarvis-nav` → fork tetap MIT, tanpa kewajiban relink LGPL.

## Titik integrasi (terverifikasi dari jar plugin di server)

Diunduh `Citizens-2.0.44-b4280.jar` dari panel, dibaca dengan `javap`:

```
net.citizensnpcs.api.ai.Navigator:
  void setTarget(Iterable<org.bukkit.util.Vector>)                  ← jalur waypoint OUR
  void setTarget(Function<NavigatorParameters, PathStrategy>)       ← atau PathStrategy kita
  boolean canNavigateTo(Location, NavigatorParameters)
  void setStraightLineTarget(Location) / (Entity, boolean)
  PathStrategy getPathStrategy()
net.citizensnpcs.api.ai.PathfinderType: CITIZENS | CITIZENS_ASYNC | MINECRAFT | PLUGIN
net.citizensnpcs.api.npc.NPC: getDefaultBehaviorController()
```

Artinya: **planner kita yang merencanakan, Citizens yang menggerakkan badan.** Tidak perlu
menimpa controller internal Citizens.

## Arsitektur

```
jarvis-nav (MIT, platform-free)
  planner/Planner.java        A* segmented + incremental cost backoff
  planner/CostModel.java      biaya per MoveType (walk/step/diagonal/ascend/descend/fall/
                              parkour/pillar/break/place/swim/climb/door)
  planner/ChunkCache.java     ringkasan blok 2-bit (AIR/SOLID/WATER/AVOID), LRU + opsional disk
  planner/PathHints.java      anotasi per langkah: BREAK(pos) | PLACE(pos,id) | FALL(n) | CLIMB
  nav/AStar.java, nav/PathFollower.java   (sudah ada, diperluas)
core/platform/                 pembacaan blok batch, tinggi dunia, WorldGuard hook
npc/path/PathDriver.java       antarmuka: navigate(List<Vector>), isNavigating(), onStuck()
paper: CitizensButlerPathDriver → Navigator.setTarget(Iterable<Vector>)
mods : FakeDriver yang sudah ada → memakai planner yang sama
```

## Perilaku yang diadopsi dari Baritone (reimplementasi, bukan salin kode)

1. **Segmented planning**: berhenti menghitung saat menyentuh tepi chunk yang termuat,
   pilih segmen terbaik dengan incremental cost backoff, lanjut menghitung segmen berikutnya
   sambil jalan → jarak jauh tanpa menunggu perhitungan penuh.
2. **Cost model sadar alat**: menembus batu lebih murah dari memanjat kalau dia bawa
   pickaxe bagus; kalau tidak, jalan memutar.
3. **Place untuk menyeberang**: bridge / pillar dengan blok murah (cobble/dirt/netherrack),
   tunduk pada `ai.break-through` dan whitelist FB-23.
4. **Fall & air**: jatuh aman ≤ `max-fall` (default 3), lebih dalam pakai air/ladder,
   hindari lava/magma/tebing lava.
5. **Parkour**: lompat celah 1–3 blok, sprint-jump.
6. **Climb**: ladder/vine naik-turun, termasuk menangkap ladder saat jatuh.
7. **Chunk cache 2-bit** untuk jarak jauh (default LRU 4096 chunk, opsional simpan ke disk).
8. **Anti-stuck tetap**: watchdog `stationaryTicks` → repath → tukar strategi (mundur,
   lompat, hancurkan penghalang bila diizinkan) → teleport hanya sebagai upaya terakhir
   dan hanya dalam 32 blok (lihat FB-20).

## Config

```yaml
pathing:
  engine: planner            # planner | citizens (fallback cepat)
  segment-chunk-radius: 8
  max-fall: 3
  allow-parkour: true
  allow-break-through: false # samakan dengan ai.break-through
  allow-place-bridge: true
  cache-chunks: 4096
  cache-to-disk: false
  repath-after-stuck-ticks: 60
  teleport-last-resort-range: 32
```

## Files

`jarvis-nav/**` (planner baru), `npc/path/PathDriver.java` (baru, core),
`jarvis-paper/.../npc/provider/CitizensButler.java` + `CitizensPathDriver.java`,
`jarvis-vanilla/.../butler/FakeDriver.java`, `config.yml`, `plugin.yml`, `CHANGELOG.md`,
`docs/features.md`, `docs/configuration.md`.

## Unit tests

Di `jarvis-nav` (grid sintetis, tanpa server):
- rintangan batu tipis + pickaxe cukup → path memuat langkah BREAK; tanpa pickaxe → memutar.
- celah 3 blok → langkah PARKOUR; celah 4 blok → tidak ada path (partial).
- jurang 2 blok → FALL; jurang 40 blok tanpa air → memutar.
- target di luar radius segmen → path sebagian + lanjut menghitung segmen berikutnya.
- cache: dua permintaan berurutan pada area sama → pembacaan blok turun (dihitung lewat `Terrain` fake).
- anti-stuck: `PathFollower` yang dipaksa macet → menandai `onStuck` sekali, tidak berulang tiap tick.

## In-game test

```
/friday come          # dari jarak 300+ blok, lintas hutan dan sungai
expect: jalan tanpa "The chest is rather far from here"-style menyerah, tanpa teleport

/friday mine here     # mulai dari balik dinding batu, bawa pickaxe batu
expect: hanya kalau ai.break-through true — dia menembus dinding batu; kalau false — memutar lewat pintu
```
