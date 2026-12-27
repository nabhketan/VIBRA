# VIBRA AI Model & Algorithm Documentation

> **Current Status (Stage 0–1):** No third-party pretrained machine-learning model weights are bundled in VIBRA at this time. All implemented analysis is deterministic and runs 100% locally.

## Registered Analyzers (`AIModelVersion`)

| ID | Component | Version | Type | Source / License | Input Format | Platforms | Status |
|---|---|---|---|---|---|---|---|
| `vibra-metadata-v1` | `MetadataNormalizer` + `FileFingerprint` + `DuplicateDetector` | `1.0.0` | Deterministic rules + SHA-256 partial content hash | First-party VIBRA code | Extended `Song` metadata + head/mid/tail 64 KB audio file chunks (or full file if ≤ 192 KB) | Android, Windows (JVM) | Implemented & Verified (Stage 1) |

## Future Model Governance Policy (Stage 3+)
Before integrating any external ML model (e.g., via ONNX Runtime or LiteRT), the following fields MUST be documented here and inserted into the `AIModelVersion` table:
1. Exact upstream model source URL and author.
2. License verification confirming commercial/distribution compatibility (reject GPL/AGPL unless compliant).
3. Exact input tensor format (sample rate, window size, channel count, normalization).
4. Supported target platforms (Android ABIs, Windows x64).
5. SHA-256 checksum of bundled/downloaded weights and version string.
6. Mandatory local deterministic fallback when weights are absent or inference fails.
7. Known biases, accuracy limitations, and explicit note that mood outputs describe **musical characteristics**, never the listener's emotional state.
