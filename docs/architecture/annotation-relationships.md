# Annotation Relationships (Phase 3)

Code: `core:annotation/model/ResearchModels.kt` (`AnnotationRelation`, `RelationType`,
`RefType`), `core:annotation/repository/impl/DefaultResearchRepositories.kt`
(`DefaultResearchLinkRepository`), Room table `annotation_relations`.

## 1. Shape

A relation is a typed directed edge between STABLE references:

```
(fromType, fromId) --relation--> (toType, toId)
```

`RefType` ∈ {ANNOTATION, INK_STROKE, DOCUMENT}. Ink strokes participate WITHOUT being
duplicated into the annotations table (their `strokeId` is the stable reference), and
documents participate by `documentId`. This keeps Phase 2 ink the source of truth
while letting "a handwritten note references a paragraph" exist as an edge.

## 2. Relation types and cycle policy

| Relation | allowsCycles | Meaning |
|---|---|---|
| COMMENTS_ON | no | thread/annotation ownership-style link |
| EXPLAINS | no | e.g. AI explanation derived from a passage |
| DERIVED_FROM | no | note derived from another note |
| SUPPORTS | yes | semantic |
| CONTRADICTS | yes | semantic |
| RELATED_TO | yes | semantic (naturally symmetric/cyclic) |
| REFERENCES | yes | semantic |

Ownership-style relations (allowsCycles = false) are validated with a DFS over the
same relation type before insert; a cycle is rejected with a typed error. Semantic
relations may form cycles without corrupting the graph (edges are independent rows;
reads never recurse unboundedly).

## 3. Validation rules (tested)

1. Self-reference (same type + id) rejected.
2. Duplicate identical edges are idempotent: the EXISTING relation is returned as Ok.
3. ANNOTATION endpoints must exist at link time (typed NotFound otherwise).
   INK_STROKE/DOCUMENT endpoints are not checked against their tables (they live
   outside this schema by design).
4. Dangling semantics: when a referenced annotation is deleted (including SOFT
   deletion), its edges are retained but reported by `danglingFor()` — links are never
   silently cascaded away, so undo/restore keeps the graph intact.

## 4. UI usage in Phase 3

At minimum: note ↔ source navigation and highlight ↔ comment association (the thread
is attached to the annotation). The research notebook shows an annotation's relations
and allows creating RELATED_TO / REFERENCES links between notes. A full graph
visualization is explicitly out of scope for Phase 3.