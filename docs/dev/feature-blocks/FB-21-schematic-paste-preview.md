# FB-21 — Preview paste schematic: garis ala Litematica + laporan bentrok

**Lane D · Size M · Branch `fb/21-schematic-preview` · Depends FB-20 · Status: done (2026-12-12)**

## Goal

`/friday schematic paste <nama>` tidak menaruh blok sebelum pemain melihat garis box,
laporan bentrok, dan menekan Confirm. Garis bisa diatur (geser/rotasi/flip) seperti Litematica.

## Audit first (sudah dikerjakan)

- Mesin preview **sudah ada** untuk build hasil AI:
  `building/BuildingAssistant.java:910 preview()` — partikel `end_rod` per titik outline,
  tiap 10 tick, kedaluwarsa `previewSeconds` (`:68`, config `build.guardrails.preview-seconds: 20`),
  diikat `ConfirmationManager` + `/jarvis confirm|cancel`.
  `building/BuildPolicy.java:117 bounds()` menghitung box; `BuildPolicy.check(...)` memvalidasi
  blok terlarang, `max-blocks` 8000, `max-size` 48, `max-distance` 64 (config baris 363–374).
- Jalur paste **tidak** lewat semua itu: `schematics/SchematicLibrary.java:383 pasteSchematic()`
  → `pasteNative()` → `placeSchematic()` (`:433`) langsung `undo.begin(...)` lalu menaruh
  50 blok/tick (`build.blocks-per-tick: 50`), origin = `player.pos().block()`.
- Cek tabrakan: **belum ada**. `grep -niE 'collide|overlap|occupied|conflict'` di
  `schematics/` + `building/` hanya menemukan kemiripan *nama* schematic
  (`SchematicLibrary.java:202`) dan komentar tak relevan.
- `core/platform/World` sudah punya `particle(Vec3, String, int, double)`; belum ada partikel
  berwarna maupun entity display.

## Implementation

1. `building/PreviewService.java` (baru, platform-free): dari daftar `BlockPlacement` +
   `BuildPolicy.bounds()` menghasilkan **outline garis** (12 rusuk + rusuk sampel tiap N blok,
   default 2) dan **daftar bentrok** (blok target yang posisinya sudah non-air).
   Mode render: `box`, `box+shell`, `shell` (config `preview.mode`).
2. Jalur paste dirutekan: `pasteSchematic()` → `BuildPolicy.check(...)` → `PreviewService.show()`
   → tunggu Confirm/Cancel → baru `placeSchematic()`. Paste tidak lagi langsung jalan.
3. Blok bentrok ditandai **outline merah tembus pandang**: `BlockDisplay` (paper) dengan
   `setGlowing(true)` + warna tim merah di scoreboard → outline tampak menembus bangunan,
   tanpa NMS. Hanya untuk blok bentrok (jumlah terbatas, default maksimum 200; di atas itu
   diwakili beberapa titik contoh + angka).
4. Laporan ke pemain: `1.284 dari 4.000 blok bentrok (32%) · area bentrok x… y… z…` plus
   tombol `[Lihat bentrok] [Geser] [Rotasi] [Flip] [Tarik ke aku] [Konfirmasi] [Batal]`.
5. Transformasi sebelum Confirm: offset X/Y/Z (langkah 1 blok), rotasi 90°, flip sumbu,
   `origin = player` — semua dihitung ulang lalu preview digambar lagi.
6. Tambahan ke `core/platform/World`: `particleDust(Vec3, int rgb, float size)` dan
   `ghostBlocks(List<BlockPos>, boolean glowing, int teamColor)` (+ impl Paper, stub mod).

## Config

```yaml
preview:
  line-spacing: 2            # titik partikel per blok garis
  line-color-rgb: 0x33CCFF
  collision-color-rgb: 0xFF3B30
  mode: box                  # box | box+shell | shell
  lifetime-seconds: 20
  max-collision-markers: 200
```

## Files

`building/PreviewService.java` (baru), `schematics/SchematicLibrary.java`,
`building/BuildPolicy.java`, `core/platform/World.java` (+ Paper & mod), `commands/CommandService.java`
(tombol transformasi), `ui/Menus.java`, `config.yml`, `plugin.yml`, `CHANGELOG.md`,
`docs/configuration.md`, `docs/features.md`.

## Unit tests

`building/PreviewServiceTest.java`:
- plan bersih di udara → 0 bentrok, outline = keliling box mode `box`.
- plan menimpa 3 blok → 3 entri bentrok dengan koordinat tepat, persen 3/N.
- `max-collision-markers` dilampaui → penanda dibatasi, angka tetap benar.
- mode `shell` tidak menghasilkan titik di tengah volume.
- geser +X 3 blok lalu rotasi 90° → koordinat hasil sesuai matriks, tidak ada blok di luar box baru.
`SchematicLibraryTest`: paste tanpa Confirm → tidak ada perubahan dunia; `no` → bersih;
`yes` → blok masuk `UndoService`.

## In-game test

```
/friday schematic paste rumah_kecil     # di lokasi kosong
expect: garis muncul, "0 blok bentrok", tombol Konfirmasi
/friday schematic paste rumah_kecil     # di tengah base yang sudah ada
expect: laporan persen + outline merah tembus pandang pada blok yang bentrok
```
