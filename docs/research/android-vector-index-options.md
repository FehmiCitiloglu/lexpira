# Android Vector Index Options Evaluation

Date: 2026-11-24

---

## 1. Selection Criteria
Per Master Prompt §18 and Lexpira release gates (`tools/release/check_release.sh`):
1. Android compatibility (`minSdk 28`, `targetSdk 36`, `compileSdk 37`, Robolectric/JVM unit testability)
2. Zero GPL / AGPL / LGPL dependencies
3. **16 KiB ELF native page-size alignment** (`audit_native_alignment.py` + `zipalign -c -P 16 4`)
4. Persistence across app restarts (Room SQLite)
5. Profile isolation (`EmbeddingProfile`: provider, model, revision, dimensions, distance metric)
6. Update/delete support (document edits, page reorders, document deletion)
7. Query latency and memory footprint on Samsung Galaxy Tab S10 Ultra (12–16 GB RAM) for 1–500 academic PDFs (~1,000–50,000 chunks)

---

## 2. Candidate Evaluation

| Option | Android & 16 KiB Alignment | License | Update / Delete | Testability (JVM/Robolectric) | Verdict |
|---|---|---|---|---|---|
| **A. Pure-Kotlin Exact Vector Search backed by Room BLOBs (`Float32` LE + L2-normalized dot product)** | **100% pure Kotlin/JVM — zero native `.so` binaries**, guaranteed 16 KiB safe | Apache-2.0 (in-house) | Full SQL `DELETE`/`UPSERT` with FK cascade to `research_chunks` & `embedding_profiles` | Identical code path on JVM, Robolectric, and Android devices | **SELECTED (Default Implementation: `RoomExactVectorIndex`)** |
| **B. `sqlite-vec` / custom SQLite C extension** | Android platform `android.database.sqlite` does **not** allow `sqlite3_load_extension()` without shipping a full bundled SQLite JNI fork; requires compiling/maintaining 16 KiB-aligned `.so` binaries for `arm64-v8a` & `x86_64` | MIT / Apache-2.0 | Manual virtual table sync | Poor in standard Robolectric | Deferred (unnecessary complexity & binary bloat for <100k chunks) |
| **C. ObjectBox / HNSW native JNI (`hnswlib`, `FAISS`)** | Adds multi-MB native `.so` binaries; higher risk of 16 KiB alignment issues and native crashes; ObjectBox core is proprietary/dual-licensed | Mixed / Proprietary / MIT | Varies; deletions often tombstoned | Requires native libs on host OS | Rejected for Phase 8 |
| **D. Pure-Kotlin In-Memory HNSW / Quantized Index** | Zero native `.so` | In-house | Requires rebuild/compaction on frequent chunk edits | High | Future drop-in behind `VectorIndex` interface if corpus exceeds ~50k chunks |

---

## 3. Performance & Storage Analysis (Pure-Kotlin Exact Search)
- A single `768`-dim `Float32` vector occupies `3,072` bytes (`3 KiB`).
- For **10,000 chunks** (~100 academic papers × 100 chunks each):
  - Raw storage: ~`30 MiB` in Room `chunk_embeddings` (or ~`15 MiB` with `Float16` quantization if enabled later).
  - Exact L2-normalized dot-product scan over 10,000 × 768 floats = `7.68M` multiply-adds, executing in ~`15–40 ms` on a single ARMv9 Cortex-X4 core (Snapdragon 8 Gen 3 / Dimensity 9300+ on Galaxy Tab S10 Ultra) and ~`5–20 ms` on JVM.
  - Because `VectorIndex` enforces strict `embeddingProfileId` filtering and optional `documentIds` pre-filtering in SQL before scoring, single-document and collection queries scan only `50–2,000` vectors (`< 5 ms`).
- **Replaceable Seam:** All retrieval code depends exclusively on the `VectorIndex` interface (`upsert`, `deleteByDocument`, `deleteByProfile`, `search(profileId, queryVector, topK, filter)`), allowing a quantized/ANN implementation to replace `RoomExactVectorIndex` transparently without changing RAG or database callers.
