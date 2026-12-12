# FRIDAY fork — block plan (FB-20 … FB-24)

Fork kerja: `Azkaahps/FRIDAY`, basis `iamgadgetman/jarvis` @ `5666294` (0.18.0, MIT).
Toolchain: Temurin JDK 25.0.5.1 + Maven 3.9.16 (`~/.local/opt/env-jarvis.sh`).

## Baseline (verified 2026-12-09)

```
cd ~/friday-mc && mvn -B -pl jarvis-core test
Tests run: 423, Failures: 0, Errors: 0, Skipped: 0, Time: 53.8 s
```

`CLAUDE.md` upstream menyebut "~238 tests" — sudah ketinggalan; angka benar 423.

## Target produksi (dibaca langsung dari panel, bukan asumsi)

| Hal | Nilai |
|---|---|
| Panel | `panel.alstore.space`, server id `ea140642-969d-4ae2-8332-66c4a7dca996` |
| Node | BASIC-2 · ID-DC2 · RAM 4096 (heap efektif 3G) · disk 12 GB · CPU 200% · swap 0, `oom_disabled: false` |
| Paper | **26.3** dipin sengaja (26.4 mematahkan Veinminer/TAB/Citizens) |
| Alamat main | `basic-2.alstore.space:20798` · `online-mode=false` · view 8 / sim 6 |
| Plugin wajib | Citizens **2.0.44-b4280**, WorldEdit **7.4.6** |
| Jarvis live | `jarvis-paper-0.18.0.jar` **slim FB-24**, 26.703.111 B, sha256 `1449d8e5…` (2026-12-12 deploy, backup slot `96b375c2`) |
| Config live | `provider: openai` → `tokenharbor/deepseek-v4.1-flash:free`; guardrails 8000/48/64/20 s; `navigator-range 64`; `auto-deposit true` |

Jar **slim** = tanpa nested jar (`META-INF/jars/` kosong); GraalJS diunduh ke `libraries/` saat boot pertama.
Basis deploy fork ini = varian slim, bukan yang 86 MB.

⚠️ 3 slot backup tersedia, **0 terpakai**. Buat backup sebelum deploy pertama.

## Blok

| Block | Nama | Lane | Size | Ketergantungan | Status |
|---|---|---|---|---|---|
| FB-20 | Deposit tanpa batas jarak + chunk guard | D | XS | — | **done** (2026-12-12, 7 test) |
| FB-21 | Preview paste schematic (garis + bentrok) | D | M | FB-20 | **done** (2026-12-12, 8 test) |
| FB-22 | Visibilitas balasan AI per pemain | A | S | — | **done** (2026-12-12, 6 test) |
| FB-23 | Aksi blok manual + hologram blok | D | M | FB-21 | **done** (2026-12-12, 8 test) |
| FB-24 | Pathfinding kelas Baritone | H (baru) | L | — | **done** (2026-12-12, 9 test nav) |

Lane H adalah jalur baru (tidak ada di README upstream), jadi tidak bentrok dengan lane A–G.

## Aturan lisensi fork

- Kode Baritone **tidak** di-vendor. Baritone LGPL-3.0 dan mod client; yang diambil hanya
  perilaku/model biaya yang diimplementasi ulang di `jarvis-nav` (MIT).
- Semua blok di atas menjaga seluruh fork tetap MIT.
