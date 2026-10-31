# Comment Threading (Phase 3)

Medium-inspired paragraph comments with local threads. Code:
`core:annotation/model/CommentModels.kt`, `core:annotation/repository/impl/DefaultCommentThreadRepository.kt`,
UI in `feature/annotate/text/` (CommentComposerSheet, CommentThreadCard).

## 1. Model

- `CommentThread(id, annotationId, rootCommentId, comments, createdAt, updatedAt)` —
  one thread per commenting annotation (TEXT_COMMENT / PARAGRAPH_COMMENT / MARGIN_NOTE /
  RESEARCH_REFERENCE may all carry threads).
- `Comment(id, threadId, parentCommentId?, body, status, createdAt, updatedAt)` —
  `parentCommentId == null` marks the root. Single local user with multiple replies;
  no multiuser/social features in Phase 3.

## 2. Integrity rules (enforced in the repository, tested)

1. Body: non-blank after trim, ≤ 20 000 characters (trimmed for storage edge
   whitespace; inner whitespace preserved).
2. Reply parent must: exist, belong to the SAME thread, and not be DELETED.
3. Acyclicity: the parent chain to the root is walked on every insert; any revisit of
   a comment id rejects the write ("Comment cycle detected").
4. Depth cap: 64 levels (documented; prevents pathological chains).
5. `rootCommentId` is fixed at thread creation and kept consistent.

## 3. Deletion semantics (undo-friendly)

- Comment deletion is SOFT (`status = DELETED`); the thread row and other comments
  survive; the UI renders a tombstone.
- Editing a soft-deleted comment REACTIVATES it — this is the deliberate recovery
  route used by `DeleteCommentCommand.undo()` in the annotation history.
- Creating a thread via `CreateCommentCommand` and undoing it soft-deletes every
  comment of the thread (audit data preserved, thread remains empty).

## 4. UI behavior

- Selecting text → contextual toolbar → "Add comment" opens a composer sheet showing
  the IMMUTABLE source quote above the note field (the popup never permanently covers
  the passage; it is a dismissible bottom sheet).
- Multiple comments per passage are supported (each annotation row can own a thread;
  the same quote can accumulate several annotations).
- Tapping a comment indicator (rendered next to the passage) reopens the thread card
  with: reply, edit, delete, copy source quote, navigate to source, close.
- Replies render indented by computed depth (parent chain walk, capped at 16 for
  display).

## 5. Interaction with other annotation types

Threads attach to an `Annotation` and therefore to its semantic anchors: "navigate to
source" uses the anchor's first page, and thread content participates in research
search through the owning annotation's FTS row. Deleting the owning annotation
(soft) keeps its threads readable for undo/audit but hidden from default queries.