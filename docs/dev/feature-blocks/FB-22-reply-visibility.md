# FB-22 — Visibilitas balasan AI per pemain (privat / publik)

**Lane A · Size S · Branch `fb/22-reply-visibility` · Status: done (2026-12-12)**

## Goal

Tiap pemain bisa memilih: balasan Jarvis hanya untuk dia, atau untuk semua pemain di server.
Formatnya tetap sama (`Jarvis: …`) — bukan format broadcast vanilla. Termasuk pesan
"thinking" dan pesan error. Tanpa penyensoran koordinat (server privat).

## Audit first (sudah dikerjakan)

- Balasan sekarang **privat**: `IntentPipeline` mengirim ke satu pemain lewat
  `sink.feedback(player, …)`.
- Publik hanya kalau model memilih salah satu `PUBLIC_ACTIONS`
  (`broadcast`, `discord_broadcast`, `server_say`) — lihat `commands/CommandService.java:1438`
  dan `IntentPipeline` sekitar `:506` (`PUBLIC_ACTIONS.contains(chosen)`).
- `IntentPipeline:225 privateReply(...)` dan `:495`–`:498`
  (`keptPrivate` → `chosen = "chat"`) mengatur aksi yang tidak diminta; bukan sakelar visibilitas.
- Tema "thinking" ada di config `ai.streaming` / blok FB-02 dan FB-05 (`intent:` baris 622
  `enabled: true # Show that Jarvis is working on an answer`).
- Menu sudah punya pola sakelar: `ui/Menus.java:176 toggle(String path, boolean def)`,
  contoh `mining.place-torches` (`:312`, `:639`) dan `onOff(...)` (`:638`).
- Top-level config `ai:` ada di baris 5 `config.yml`.

## Implementation

1. `intent/ReplySink.java` (baru, platform-free): satu tempat yang tahu visibilitas.
   `ReplySink.deliver(player, text, kind)` dengan `kind ∈ {ANSWER, THINKING, ERROR, ACTION}`.
   Mode `private` → `player.message(...)` seperti sekarang; mode `public` →
   `platform.players().broadcast("Jarvis: " + text)` **tanpa** prefiks `[Server]`/format vanilla.
2. Mode disimpan per pemain (UUID) dengan default dari config `ai.reply-visibility: private`.
   Persistensi di tabel kecil SQLite (pola `DatabaseManager`, sama seperti quota FB-07) supaya
   tidak hilang saat restart.
3. Semua jalur balasan dirutekan ke `ReplySink`: jawaban akhir, thinking (FB-02), error
   provider, dan pesan hasil aksi. Tidak ada `player.message` langsung untuk balasan AI.
4. Menu: `settings()` (baris ~638) dapat entri "Balasan AI: publik/privat — klik untuk ubah",
   memakai `toggle(...)`. Perubahan langsung berlaku dan tersimpan.
5. Nama penanya **tidak** ditambahkan di mode publik (pemain sudah tahu siapa yang bicara);
   kalau perlu, jadi opsi config `ai.public-reply-prefix: ""`.

## Config

```yaml
ai:
  reply-visibility: private      # private | public (default per pemain)
  public-includes-thinking: true # pesan "thinking" ikut publik
  public-includes-errors: true   # pesan error ikut publik
```

## Files

`intent/ReplySink.java` (baru), `intent/IntentPipeline.java`, `ui/Menus.java`,
`memory/DatabaseManager.java` (+ tabel `reply_visibility`), `config.yml`, `CHANGELOG.md`,
`docs/configuration.md`.

## Unit tests

`intent/ReplySinkTest.java` (FakePlayers):
- mode privat → hanya pemain penanya menerima; `FakePlayers.broadcasts` kosong.
- mode publik → semua pemain online menerima teks berawalan `Jarvis: `; tidak ada `[Server]`.
- thinking publik saat `public-includes-thinking: false` → tetap privat.
- error provider saat `public-includes-errors: true` → publik.
- balasan aksi (mis. `broadcast`) tidak dobel kirim.

## In-game test

```
/jeeves  → menu → Settings → Balasan AI: privat
/jeeves status
expect: hanya penanya yang melihat "Jarvis: …"
/jeeves  → menu → Settings → Balasan AI: publik
/jeeves status
expect: semua pemain melihat "Jarvis: …" dengan format sama, bukan [Server]
```
