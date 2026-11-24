# Local Vector Storage Architecture

## Design Choice (`RoomExactVectorIndex`)

Based on the Phase 8 technical audit (`docs/research/android-vector-index-options.md`), Lexpira implements the replaceable `VectorIndex` interface using a **pure-Kotlin Room BLOB exact vector index** (`chunk_embeddings` and `note_embeddings` tables in Room v12):

- **Zero native `.so` dependencies:** Guarantees 100% 16 KiB ELF page-size alignment compliance on Android 15+/16+ devices and zero GPL/AGPL license risk.
- **Little-Endian Float32 BLOB codec (`VectorMath`):** Stores L2-normalized Float32 vectors (`4 * dimensions` bytes per chunk) with ACID transactional guarantees alongside `research_chunks` and `ON DELETE CASCADE` cleanup when a document or profile is deleted.
- **Strict Dimensionality Validation:** Both `upsertChunkVectors()` and `search()` verify `vector.size == profile.dimensions` and throw `IllegalArgumentException` on mismatch rather than silently computing invalid dot products.
- **Replaceable Abstraction:** Because all callers depend solely on the `VectorIndex` interface, an optional ANN index can be plugged in later if a user's corpus grows beyond tens of thousands of chunks without changing `HybridRetrievalEngine`, `EmbeddingEngine`, or Room schemas.
