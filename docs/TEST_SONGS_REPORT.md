# VIBRA AI Music Intelligence — `test_songs` Dataset Test Report

> Generated automatically by `TestSongsDatasetBenchmarkTest` against local audio files (read-only; zero original files modified, zero external uploads).

## 1. Dataset Inspection Summary
- **Folder:** `C:\Users\ASUS\C-Practice\music_app\test_songs`
- **Total files discovered:** `47` *(note: user prompt mentioned 50; actual file count in folder is 47)*
- **Scanned into DB:** `47`
- **File formats:** `mp3`: 47
- **Duplicate groups detected:** `0`
- **Missing / incomplete metadata (before AI audio extraction):**
  - Missing Artist (`Unknown Artist`): `3 / 47`
  - Missing Album (`Unknown Album`): `1 / 47`
  - Missing Genre: `16 / 47`
  - Missing Year: `9 / 47`
  - Missing Track Number: `37 / 47`
  - Missing Artwork: `2 / 47`
  - Missing Bitrate: `0 / 47`

## 2. Pipeline Execution & Caching Verification
- **Stage 1 (Metadata Analysis):** `47` completed in `964 ms`
- **Stage 2 (Real Audio DSP Extraction — pass 1):** `47` succeeded, `0` failed in `12061 ms`
- **Stage 2 (Incremental Cache Verification — pass 2):** `47` unchanged tracks skipped, `0` re-analyzed in `208 ms`
- **Stage 3 (Hybrid Mood & Genre Classification):** `47` classified
- **Persisted DB checks:** Reopened SQLite DB from disk — `47` feature rows, `47` classification rows, `3` generated playlists persisted
- **Registered analyzers:** vibra-classifier-hybrid-v1 (vibra-classifier-hybrid-1.0.0), vibra-dsp-v1 (vibra-dsp-1.0.0), vibra-metadata-v1 (1.0.0)
- **Original file integrity:** Verified `0` original audio files modified.

## 3. Failed Files
None — all `47` files decoded and analyzed cleanly.

## 4. Extracted Audio Features & Classification Results (All 47 Tracks)
> Mood labels are deterministic estimates of musical/acoustic characteristics (not listener emotion). Acousticness, instrumentalness, and danceability are DSP heuristics.

| # | Title | Artist | BPM | Energy | Loud (dB) | Centroid (Hz) | Acoustic | Instr. | Dance | Primary Mood (Conf) | Top Genre (Conf / Src) |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 1 | Barsaat | Unknown Artist | 136 | 0.78 | -11.1 | 1829 | 0.51 | 0.56 | 0.81 | Energetic (0.88) | Hip-hop (0.83 / AUDIO_DSP) |
| 2 | Bhula Dunga - Pagalworld.mobi | Darshan Raval - Pagalw | 79 | 0.68 | -13.4 | 2466 | 0.33 | 0.41 | 0.72 | Energetic (0.62) | Bollywood (0.88 / HYBRID) |
| 3 | Blue Eyes Yo Yo Honey Singh - PagalWor | Yo Yo Honey Singh - Pa | 63 | 0.86 | -10.1 | 2089 | 0.45 | 0.46 | 0.68 | Energetic (0.72) | Rock (0.67 / AUDIO_DSP) |
| 4 | Born To Shine - Pagalworld.mobi | Diljit Dosanjh - Pagal | 89 | 0.83 | -11.6 | 3165 | 0.16 | 0.47 | 0.75 | Party (0.70) | Punjabi (0.90 / HYBRID) |
| 5 | BTS - Dynamite 320-(PagalWorld) | PagalWorldi.Com | 113 | 0.92 | -9.7 | 2796 | 0.25 | 0.53 | 0.88 | Party (0.94) | Pop (0.87 / AUDIO_DSP) |
| 6 | Chaand Baaliyan(PagalWorld.com.se) | Aditya A | 96 | 0.48 | -14.9 | 1875 | 0.53 | 0.52 | 0.50 | Romantic (0.77) | Indie (0.84 / AUDIO_DSP) |
| 7 | Chale Aana (Pagalworld.Live) | Armaan Malik , Amaal M | 144 | 0.72 | -12.6 | 2376 | 0.33 | 0.51 | 0.77 | Energetic (0.84) | Bollywood (0.88 / HYBRID) |
| 8 | Chaleya(PagalWorld.com.pe) | Arijit Singh, Shilpa R | 96 | 0.84 | -10.2 | 1828 | 0.50 | 0.57 | 0.82 | Party (0.78) | Hip-hop (0.92 / AUDIO_DSP) |
| 9 | Chann Sitare | Ammy Virk | 84 | 0.81 | -11.1 | 2310 | 0.37 | 0.53 | 0.78 | Energetic (0.69) | Hip-hop (0.92 / AUDIO_DSP) |
| 10 | Check It Out(PagalWorld.com.se) | Parmish Verma, Paradox | 96 | 0.74 | -11.8 | 2173 | 0.41 | 0.36 | 0.69 | Party (0.69) | Hip-hop (0.87 / AUDIO_DSP) |
| 11 | Cheques(PagalWorld.com.se) | Shubh | 89 | 0.65 | -13.5 | 1797 | 0.53 | 0.47 | 0.75 | Romantic (0.69) | Hip-hop (0.91 / AUDIO_DSP) |
| 12 | Dariya | Sidharth Malhotra | 100 | 0.61 | -12.3 | 2320 | 0.37 | 0.49 | 0.47 | Romantic (0.63) | Indie (0.78 / AUDIO_DSP) |
| 13 | Dheeth-(PagalWorld.Com.IN) | Yo Yo Honey Singh-(Pag | 100 | 0.85 | -11.1 | 3045 | 0.17 | 0.46 | 0.80 | Party (0.81) | Hip-hop (0.94 / AUDIO_DSP) |
| 14 | Dope Shope (DjPunjab.CoM) | Honey Singh (DjPunjab. | 136 | 0.73 | -13.3 | 3249 | 0.11 | 0.35 | 0.88 | Party (0.89) | Electronic (0.89 / AUDIO_DSP) |
| 15 | Duaa - www.PagalWorld.com | Nandini Srikar, Arijit | 93 | 0.55 | -15.3 | 1873 | 0.51 | 0.43 | 0.82 | Romantic (0.73) | Bollywood (0.88 / HYBRID) |
| 16 | Ek Tarfa - PagalSongs.com | Darshan Raval | 81 | 0.71 | -11.9 | 2105 | 0.43 | 0.52 | 0.64 | Romantic (0.61) | Bollywood (0.88 / HYBRID) |
| 17 | Ek Zindagi - Pagalworld.mobi | Taniskaa Sanghvi - Pag | 112 | 0.82 | -10.9 | 2293 | 0.37 | 0.59 | 0.82 | Party (0.89) | Bollywood (0.88 / HYBRID) |
| 18 | Feel Khasa Aala Chahar-(PagalWorld.uk) | Khasa Aala Chahar, | 162 | 0.77 | -11.6 | 2271 | 0.38 | 0.46 | 0.76 | Energetic (0.87) | Hip-hop (0.87 / AUDIO_DSP) |
| 19 | Filhaal 2 Mohabbat(PagalWorld.com.se) | B Praak | 86 | 0.65 | -12.3 | 1998 | 0.46 | 0.53 | 0.55 | Romantic (0.66) | Indie (0.83 / AUDIO_DSP) |
| 20 | Gaadi Nuye Chalegi(PagalWorld) | PagaliWorld.Com | 123 | 0.94 | -10.0 | 3442 | 0.09 | 0.48 | 0.82 | Energetic (0.95) | Electronic (0.93 / AUDIO_DSP) |
| 21 | Gabbar Bhi Nachega - Masoom Sharma | Masoom Sharma, Ashu Tw | 104 | 0.92 | -10.1 | 3341 | 0.10 | 0.45 | 0.78 | Party (0.85) | Hip-hop (0.93 / AUDIO_DSP) |
| 22 | Ganga Ji(KoshalWorld.Com) | Harender Nagar | 144 | 0.61 | -13.6 | 2946 | 0.19 | 0.52 | 0.48 | Motivational (0.70) | Rock (0.82 / AUDIO_DSP) |
| 23 | GOAT (Pagalworld.mobi) | Diljit Dosanjh (Pagalw | 89 | 0.89 | -10.4 | 3001 | 0.20 | 0.54 | 0.80 | Party (0.73) | Punjabi (0.90 / HYBRID) |
| 24 | Goli Chal Javegi // Latest Song 2016 / | Unknown Artist | 136 | 0.75 | -12.5 | 2794 | 0.25 | 0.52 | 0.84 | Party (0.88) | Hip-hop (0.86 / AUDIO_DSP) |
| 25 | Gunde Chacha Tau Ke - Masoom Sharma | Masoom Sharma, Ashu Tw | 96 | 0.85 | -11.3 | 3343 | 0.10 | 0.46 | 0.79 | Party (0.78) | Hip-hop (0.95 / AUDIO_DSP) |
| 26 | Halka Dupatta Tera Muh Dikhe(PagalWorl | PagalWorld.To | 70 | 0.73 | -12.7 | 2693 | 0.27 | 0.47 | 0.75 | Energetic (0.65) | Hip-hop (0.83 / AUDIO_DSP) |
| 27 | Hornn Blow - PagalWorld.com | Harrdy Sandhu - PagalW | 172 | 0.94 | -9.4 | 2798 | 0.25 | 0.50 | 0.69 | Energetic (0.93) | Rock (0.88 / AUDIO_DSP) |
| 28 | Is Qadar(PaglaSongs) | PaglaSongs.Com | 123 | 0.89 | -9.5 | 2112 | 0.42 | 0.55 | 0.75 | Energetic (0.92) | Pop (0.80 / AUDIO_DSP) |
| 29 | Ishq Bulaava (Slowed + Reverb) - Sanam | Unknown Artist | 140 | 0.43 | -17.6 | 1933 | 0.47 | 0.56 | 0.68 | Party (0.72) | Hip-hop (0.81 / AUDIO_DSP) |
| 30 | Jaadugar(PagalWorld.com.se) | Paradox | 63 | 0.16 | -23.8 | 2156 | 0.42 | 0.61 | 0.41 | Sad (0.70) | Instrumental (0.59 / AUDIO_DSP) |
| 31 | Jeena Isi Ka Nam Hai - RiskyJaTT.CoM | Sonu Ramgarhia - Risky | 104 | 0.73 | -13.2 | 3078 | 0.16 | 0.52 | 0.86 | Party (0.84) | Hip-hop (0.96 / AUDIO_DSP) |
| 32 | Jhol - PaagalWorld.Com.Se | Maanu, Annural Khalid  | 79 | 0.73 | -11.9 | 1708 | 0.60 | 0.60 | 0.75 | Romantic (0.67) | Hip-hop (0.90 / AUDIO_DSP) |
| 33 | Jhoot | Harmeeet | 162 | 0.63 | -13.5 | 1794 | 0.54 | 0.39 | 0.65 | Energetic (0.80) | Hip-hop (0.82 / AUDIO_DSP) |
| 34 | Jo Tainu Dhoop Lagya Ve(PagalWorld.com | Rito Riba | 140 | 0.61 | -13.0 | 2036 | 0.43 | 0.53 | 0.53 | Energetic (0.71) | Hip-hop (0.71 / AUDIO_DSP) |
| 35 | Kabhi Jo Baadal Barse - PagalWorld.com | Arijit Singh - PagalWo | 74 | 0.65 | -13.3 | 2545 | 0.30 | 0.52 | 0.63 | Romantic (0.58) | Bollywood (0.88 / HYBRID) |
| 36 | Kabhi Tumhe(PagalWorld.com.se) | Darshan Raval | 96 | 0.54 | -13.1 | 1741 | 0.55 | 0.36 | 0.46 | Romantic (0.75) | Indie (0.83 / AUDIO_DSP) |
| 37 | Kabira - PagalWorld.com | Arijit Singh , Harshje | 86 | 0.60 | -14.1 | 2025 | 0.44 | 0.47 | 0.68 | Romantic (0.68) | Bollywood (0.88 / HYBRID) |
| 38 | Kadam Kadam Badhaye Ja 320Kbps-(Mr-Jat | Mr-Jat.In | 118 | 0.60 | -14.2 | 1951 | 0.47 | 0.60 | 0.84 | Party (0.84) | Indie (0.83 / AUDIO_DSP) |
| 39 | Kalank - Title Track (Pagalworld.io) | Arijit Singh (Pagalwor | 118 | 0.74 | -11.3 | 1309 | 0.69 | 0.58 | 0.86 | Party (0.88) | Bollywood (0.88 / HYBRID) |
| 40 | Kesariya(PagalWorld.com.se) | Arijit Singh | 96 | 0.67 | -12.6 | 1401 | 0.66 | 0.51 | 0.79 | Romantic (0.73) | Hip-hop (0.90 / AUDIO_DSP) |
| 41 | Khairiyat (Happy) (Pagalworld.Link) | Arijit Singh (Pagalwor | 84 | 0.83 | -10.2 | 1673 | 0.56 | 0.55 | 0.78 | Energetic (0.70) | Bollywood (0.88 / HYBRID) |
| 42 | Khalasi Coke Studio(PagalWorldl) | ditya Gadhvi, Achin(ww | 123 | 0.55 | -16.1 | 2592 | 0.30 | 0.51 | 0.80 | Party (0.82) | Electronic (0.79 / AUDIO_DSP) |
| 43 | Khat - PagalNew | Navjot Ahuja | 89 | 0.51 | -14.6 | 1626 | 0.58 | 0.56 | 0.59 | Romantic (0.78) | Indie (0.82 / AUDIO_DSP) |
| 44 | Khatole 2 | Masoom Sharma | 108 | 0.88 | -10.6 | 3094 | 0.17 | 0.51 | 0.83 | Party (0.90) | Hip-hop (0.95 / AUDIO_DSP) |
| 45 | Kinna Sona | Jubin Nautiyal, Dhawan | 100 | 0.84 | -10.8 | 2458 | 0.33 | 0.41 | 0.80 | Party (0.81) | Bollywood (0.88 / HYBRID) |
| 46 | Kitaab (DjPunjab.CoM) | Surjit Bhullar (DjPunj | 162 | 0.92 | -9.6 | 2573 | 0.30 | 0.58 | 0.81 | Energetic (0.94) | Hip-hop (0.88 / AUDIO_DSP) |
| 47 | Kitab (KoshalWorld.Com) | Mr Dutt, Vipin Foji (K | 70 | 0.59 | -14.0 | 1973 | 0.46 | 0.52 | 0.60 | Romantic (0.69) | Hip-hop (0.72 / AUDIO_DSP) |

### Distribution Summary
- **Primary Moods:** Party (18), Energetic (14), Romantic (13), Motivational (1), Sad (1)
- **Primary Genres:** Hip-hop (20), Bollywood (10), Indie (6), Rock (3), Electronic (3), Punjabi (2), Pop (2), Instrumental (1)

## 5. Generated Smart Playlists
### Gym Mode (9 tracks, 32m, avg energy=0.85, avg BPM=135)
1. **Gaadi Nuye Chalegi(PagalWorld)** — PagaliWorld.Com *(BPM 123, E=0.94, Mood=Energetic)*
2. **Kitaab (DjPunjab.CoM)** — Surjit Bhullar (DjPunjab.CoM) *(BPM 162, E=0.92, Mood=Energetic)*
3. **Dope Shope (DjPunjab.CoM)** — Honey Singh (DjPunjab.CoM) *(BPM 136, E=0.73, Mood=Party)*
4. **BTS - Dynamite 320-(PagalWorld)** — PagalWorldi.Com *(BPM 113, E=0.92, Mood=Party)*
5. **Kalank - Title Track (Pagalworld.io)** — Arijit Singh (Pagalworld.io) *(BPM 118, E=0.74, Mood=Party)*
6. **Hornn Blow - PagalWorld.com** — Harrdy Sandhu - PagalWorld.com *(BPM 172, E=0.94, Mood=Energetic)*
7. **Goli Chal Javegi || Latest Song 2016 || New Melody Song || Mor Music Company** — Unknown Artist *(BPM 136, E=0.75, Mood=Party)*
8. **Barsaat** — Unknown Artist *(BPM 136, E=0.78, Mood=Energetic)*
9. **Is Qadar(PaglaSongs)** — PaglaSongs.Com *(BPM 123, E=0.89, Mood=Energetic)*

### Study Mode (9 tracks, 32m, avg energy=0.52, avg BPM=90)
1. **Jaadugar(PagalWorld.com.se)** — Paradox *(BPM 63, E=0.16, Mood=Sad)*
2. **Khat - PagalNew** — Navjot Ahuja *(BPM 89, E=0.51, Mood=Romantic)*
3. **Chaand Baaliyan(PagalWorld.com.se)** — Aditya A *(BPM 96, E=0.48, Mood=Romantic)*
4. **Kabhi Tumhe(PagalWorld.com.se)** — Darshan Raval *(BPM 96, E=0.54, Mood=Romantic)*
5. **Dariya** — Sidharth Malhotra *(BPM 100, E=0.61, Mood=Romantic)*
6. **Kadam Kadam Badhaye Ja 320Kbps-(Mr-Jat.in)** — Mr-Jat.In *(BPM 118, E=0.60, Mood=Party)*
7. **Kitab (KoshalWorld.Com)** — Mr Dutt, Vipin Foji (KoshalWorld.Com) *(BPM 70, E=0.59, Mood=Romantic)*
8. **Kabira - PagalWorld.com** — Arijit Singh , Harshjeep - PagalWorld.me *(BPM 86, E=0.60, Mood=Romantic)*
9. **Duaa - www.PagalWorld.com** — Nandini Srikar, Arijit Singh , Shekhar Ravjiani - PagalWorld.me *(BPM 93, E=0.55, Mood=Romantic)*

### Relax Mode (9 tracks, 32m, avg energy=0.52, avg BPM=87)
1. **Khat - PagalNew** — Navjot Ahuja *(BPM 89, E=0.51, Mood=Romantic)*
2. **Jaadugar(PagalWorld.com.se)** — Paradox *(BPM 63, E=0.16, Mood=Sad)*
3. **Chaand Baaliyan(PagalWorld.com.se)** — Aditya A *(BPM 96, E=0.48, Mood=Romantic)*
4. **Kabhi Tumhe(PagalWorld.com.se)** — Darshan Raval *(BPM 96, E=0.54, Mood=Romantic)*
5. **Duaa - www.PagalWorld.com** — Nandini Srikar, Arijit Singh , Shekhar Ravjiani - PagalWorld.me *(BPM 93, E=0.55, Mood=Romantic)*
6. **Kitab (KoshalWorld.Com)** — Mr Dutt, Vipin Foji (KoshalWorld.Com) *(BPM 70, E=0.59, Mood=Romantic)*
7. **Kabira - PagalWorld.com** — Arijit Singh , Harshjeep - PagalWorld.me *(BPM 86, E=0.60, Mood=Romantic)*
8. **Dariya** — Sidharth Malhotra *(BPM 100, E=0.61, Mood=Romantic)*
9. **Cheques(PagalWorld.com.se)** — Shubh *(BPM 89, E=0.65, Mood=Romantic)*

## 6. Similar Songs & Recommendation Ranking
### Seed: **Jaadugar(PagalWorld.com.se)** — Paradox *(BPM 63, E=0.16, Mood=Sad)*
1. **Khat - PagalNew** — Navjot Ahuja *(score=0.49, BPM 89, E=0.51)* — Shared Sad mood, Jazz style
2. **Chaand Baaliyan(PagalWorld.com.se)** — Aditya A *(score=0.48, BPM 96, E=0.48)* — Shared Sad mood, Jazz style
3. **Kitab (KoshalWorld.Com)** — Mr Dutt, Vipin Foji (KoshalWorld.Com) *(score=0.47, BPM 70, E=0.59)* — Similar BPM (70 vs 63), shared Sad mood, Jazz style
4. **Kabhi Tumhe(PagalWorld.com.se)** — Darshan Raval *(score=0.46, BPM 96, E=0.54)* — Shared Sad mood, Jazz style
5. **Filhaal 2 Mohabbat(PagalWorld.com.se)** — B Praak *(score=0.39, BPM 86, E=0.65)* — Shared Sad mood, Jazz style

### Seed: **Dope Shope (DjPunjab.CoM)** — Honey Singh (DjPunjab.CoM) *(BPM 136, E=0.73, Mood=Party)*
1. **Goli Chal Javegi || Latest Song 2016 || New Melody Song || Mor Music Company** — Unknown Artist *(score=0.87, BPM 136, E=0.75)* — Similar BPM (136 vs 136), matching energy (0.75 vs 0.73), shared Party mood
2. **Halka Dupatta Tera Muh Dikhe(PagalWorld)** — PagalWorld.To *(score=0.82, BPM 70, E=0.73)* — Matching energy (0.73 vs 0.73), shared Party mood, Electronic style
3. **Ganga Ji(KoshalWorld.Com)** — Harender Nagar *(score=0.80, BPM 144, E=0.61)* — Similar BPM (144 vs 136), matching energy (0.61 vs 0.73), shared Energetic mood
4. **Feel Khasa Aala Chahar-(PagalWorld.uk)** — Khasa Aala Chahar, *(score=0.78, BPM 162, E=0.77)* — Matching energy (0.77 vs 0.73), shared Party mood, Electronic style
5. **Barsaat** — Unknown Artist *(score=0.77, BPM 136, E=0.78)* — Similar BPM (136 vs 136), matching energy (0.78 vs 0.73), shared Party mood

### Seed: **Hornn Blow - PagalWorld.com** — Harrdy Sandhu - PagalWorld.com *(BPM 172, E=0.94, Mood=Energetic)*
1. **Kitaab (DjPunjab.CoM)** — Surjit Bhullar (DjPunjab.CoM) *(score=0.90, BPM 162, E=0.92)* — Similar BPM (162 vs 172), matching energy (0.92 vs 0.94), shared Energetic mood
2. **Feel Khasa Aala Chahar-(PagalWorld.uk)** — Khasa Aala Chahar, *(score=0.86, BPM 162, E=0.77)* — Similar BPM (162 vs 172), matching energy (0.77 vs 0.94), shared Energetic mood
3. **Goli Chal Javegi || Latest Song 2016 || New Melody Song || Mor Music Company** — Unknown Artist *(score=0.77, BPM 136, E=0.75)* — Matching energy (0.75 vs 0.94), shared Energetic mood, Rock style
4. **Blue Eyes Yo Yo Honey Singh - PagalWorld.com** — Yo Yo Honey Singh - PagalWorld.com *(score=0.75, BPM 63, E=0.86)* — Matching energy (0.86 vs 0.94), shared Energetic mood, Rock style
5. **Jhoot** — Harmeeet *(score=0.74, BPM 162, E=0.63)* — Similar BPM (162 vs 172), shared Energetic mood, Electronic style

### Top Overall Recommended Tracks (Cold-Start Seeded)
1. **Ek Tarfa - PagalSongs.com** — Darshan Raval *(score=0.96)* — Similar BPM (81 vs 79), matching energy (0.71 vs 0.68), shared Energetic mood
2. **Khairiyat (Happy) (Pagalworld.Link)** — Arijit Singh (Pagalworld.Link) *(score=0.89)* — Similar BPM (84 vs 79), matching energy (0.83 vs 0.68), shared Energetic mood
3. **Kabhi Jo Baadal Barse - PagalWorld.com** — Arijit Singh - PagalWorld.me *(score=0.85)* — Similar BPM (74 vs 79), matching energy (0.65 vs 0.68), shared Energetic mood
4. **Kalank - Title Track (Pagalworld.io)** — Arijit Singh (Pagalworld.io) *(score=0.84)* — Matching energy (0.74 vs 0.72), shared Energetic mood, Bollywood style
5. **Kabira - PagalWorld.com** — Arijit Singh , Harshjeep - PagalWorld.me *(score=0.82)* — Similar BPM (86 vs 79), matching energy (0.60 vs 0.68), shared Party mood

## 7. Smart Shuffle Comparison (Seed = 42, 47 tracks)
- **Normal Shuffle** consecutive same-artist pairs: `0`
- **Smart Shuffle** consecutive same-artist pairs: `0` (all unique, zero duplicates)
- **Artist Mix Shuffle** consecutive same-artist pairs: `0`
- **Similar Songs Shuffle** top 6 starting from high-energy seed:
  1. Hornn Blow - PagalWorld.com — Harrdy Sandhu - PagalWorld.com (BPM 172, E=0.94)
  2. Kitaab (DjPunjab.CoM) — Surjit Bhullar (DjPunjab.CoM) (BPM 162, E=0.92)
  3. Feel Khasa Aala Chahar-(PagalWorld.uk) — Khasa Aala Chahar, (BPM 162, E=0.77)
  4. Blue Eyes Yo Yo Honey Singh - PagalWorld.com — Yo Yo Honey Singh - PagalWorld.com (BPM 63, E=0.86)
  5. Chaleya(PagalWorld.com.pe) — Arijit Singh, Shilpa Rao (BPM 96, E=0.84)
  6. Goli Chal Javegi || Latest Song 2016 || New Melody Song || Mor Music Company — Unknown Artist (BPM 136, E=0.75)

## 8. Recommendation & Classification Quality Observations
- **Measured BPM range:** `63 – 172 BPM` (mean `107 BPM`).
- **Measured Energy range:** `0.16 – 0.94` (mean `0.72`).
- **Playlist separation check:** Gym Mode favors higher energy & faster BPM tracks, while Study & Relax Modes pull lower-energy, warmer/more acoustic tracks.
- **Known limitation:** Because pure DSP has no neural vocal/language recognizer, culturally specific genres (`Punjabi`, `Bollywood`) are only assigned when embedded `GENRE` metadata indicates them; otherwise DSP falls back to acoustic/rhythmic profiles (`Pop`, `Electronic`, `Hip-hop`, `Indie`, `Rock`, `Instrumental`, `Classical`, `Jazz`).
- **Next stage improvements:** Stage 5 personalization (explicit favorites, completion ratio, early-skip decay) and optional licensed Stage 3 ML audio embeddings would further separate vocal Bollywood/Punjabi ballads from Western acoustic/pop tracks.
