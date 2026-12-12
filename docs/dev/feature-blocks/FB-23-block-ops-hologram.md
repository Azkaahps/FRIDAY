# FB-23 — Aksi blok manual + hologram blok

**Lane D · Size M · Branch `fb/23-block-ops` · Depends FB-21 · Status: done (2026-12-12)**

## Goal

Pemain bisa menyuruh Jarvis menaruh/menghancurkan blok secara tepat sesuai keinginannya,
dengan pratinjau hologram blok dan konfirmasi yes/no. Blok yang ditaruh diambil dari
inventory Jarvis; hasil hancuran masuk inventory dia.

## Audit first (sudah dikerjakan)

- Kosakata aksi model ada di `commands/CommandService.java:1434`–`:1439`
  (`paste`, `build`, `dig`, `mine`, `tunnel`, `light_area`, …) dan subcommand di `:280` (`case "dig"`).
- Guardrail build: `build/BuildPolicy.java` (blok terlarang, `max-blocks`, `max-size`,
  `max-distance`), kuota `build/BuildQuota.java`, undo `building/UndoService.java`
  (dipakai juga oleh paste schematic).
- Planner `/fill` sudah ada: `building/ScriptBuildPlanner.java:437`
  ("Modes match the vanilla /fill vocabulary") — dipakai ulang untuk `fill_area`/`clear_area`.
- Inventory butler + view: `jarvis-paper/.../npc/provider/ButlerInventoryView.java`,
  perintah `/jarvis loot`.
- Belum ada: aksi blok granular, hologram blok, dan sakelar "jangan asal hancurin blok".

## Implementation

1. Aksi baru (vocabulary + prompt model + `CommandService`):
   `place_block{x,y,z,block}`, `break_block{x,y,z}`, `fill_area{x1..z2,block}`,
   `clear_area{x1..z2}`, `replace_area{x1..z2,from,to}`.
   Semua lewat `BuildPolicy.check(...)` dan dicatat `UndoService`.
2. Hologram: `ui/GhostBlocks.java` (Paper) memakai `BlockDisplay` — skala mis. 0.98, tanpa
   collision, `setGlowing(true)` untuk mode tembus pandang. Dipakai untuk ≤ `max-ghost-blocks`
   (default 200). Di atas itu otomatis jatuh ke mode garis (`PreviewService` FB-21).
3. Konfirmasi wajib: aksi blok masuk `ConfirmationManager` dengan teks
   "Taruh 12 blok batu di 100 64 200? ya/tidak", tombol `[Ya] [Tidak]` — sama seperti build AI.
4. Sumber blok: dari inventory Jarvis (`ButlerInventory`). Kalau kurang, lapor
   "I'm short 4 stone, sir." dan batalkan (tidak ada conjure kecuali op memaksa lewat config).
5. Hasil hancuran → inventory Jarvis (drop diambil seperti mining), kecuali inventory penuh
   → drop di tanah + lapor.
6. Sakelar **break-through** (bukan bagian movement, bagian aksi): `ai.break-through: false`.
   Kalau false, `break_block` tetap boleh (aksi eksplisit) tapi planner movement tidak boleh
   menghancurkan blok untuk membuka jalan. Kalau true: hanya blok di `break-through-whitelist`
   (`stone`, `deepslate`, `dirt`, `grass_block`, `netherrack`, `oak_leaves`, …), hanya kalau
   tool Jarvis cukup, dan **tidak boleh** blok di area WorldGuard atau blok pemain.

## Config

```yaml
block-ops:
  max-blocks: 512              # batas satu aksi manual
  confirm: true                # wajib yes/no
  max-ghost-blocks: 200        # di atas ini turun ke mode garis
  ghost-glowing: true          # outline tembus pandang
  source: jarvis-inventory     # jarvis-inventory | conjure (conjure hanya op)
ai:
  break-through: false
  break-through-whitelist: [stone, deepslate, dirt, grass_block, netherrack, oak_leaves]
```

## Files

`commands/CommandService.java`, `commands/ActionExecutor` terkait, `ai/AIConnector.java` (prompt),
`building/BuildPolicy.java`, `ui/GhostBlocks.java` (baru, Paper), `core/platform/World.java`,
`config.yml`, `plugin.yml`, `CHANGELOG.md`, `docs/commands.md`, `docs/features.md`.

## Unit tests

`commands/BlockOpsTest.java`:
- `place_block` tanpa konfirmasi → tidak ada blok; dengan `ya` → ada + masuk undo.
- inventory kurang → batal dengan pesan jumlah kurang.
- `fill_area` 600 blok dengan `max-blocks: 512` → ditolak dengan pesan batas.
- blok terlarang (TNT) lewat `place_block` → ditolak `BuildPolicy`.
- `clear_area` → blok pecah, drop masuk inventory butler.
`ai/BreakThroughTest.java`: `break-through: false` → planner tidak pernah memanggil hancur;
`true` + blok di luar whitelist → tetap tidak.

## In-game test

```
jarvis, taruh 5 batu di 100 64 200
expect: hologram blok muncul, tanya ya/tidak, setelah "ya" blok terpasang, /friday undo membatalkan
jarvis, hancurkan blok di 100 64 200
expect: konfirmasi, blok hilang, hasil masuk inventory Jarvis
```
