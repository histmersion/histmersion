package com.histmersion
package domain.library

import com.histmersion.api.library.{Edge, Source}
import com.histmersion.util.ocr.Chunk

import java.time.Instant
import java.util.UUID
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
final case class LibraryState(
    sources: Map[LibraryState.SourcesKey, LibraryState.Stored],
    aliases: Map[LibraryState.AliasesKey, LibraryState.AliasesValue],
    aliasTombstones: Set[LibraryState.AliasTombstones],
    edges: Set[Edge],
    parked: Set[Edge]
)

object LibraryState:
  type SourcesKey = SourcesKey.T
  object SourcesKey extends Newtype[String, Pure]:
    def ofCitekey(citekey: Citekey): SourcesKey = SourcesKey(s"$citekey")
  type AliasesKey = AliasesKey.T
  object AliasesKey extends Newtype[String, Pure]:
    def ofCitekey(citekey: Citekey): AliasesKey = AliasesKey(s"$citekey")
  type AliasesValue = AliasesValue.T
  object AliasesValue extends Newtype[String, Pure]:
    def ofCitekey(citekey: Citekey): AliasesValue = AliasesValue(s"$citekey")
  type AliasTombstones = AliasTombstones.T
  object AliasTombstones extends Newtype[String, Pure]:
    def ofCitekey(citekey: Citekey): AliasTombstones = AliasTombstones(s"$citekey")

  val empty: LibraryState = LibraryState(Map.empty, Map.empty, Set.empty, Set.empty, Set.empty)

  final case class Stored(
      source: Source,
      uid: UUID,
      findingUids: Map[Stored.FindingUidsKey, UUID],
      chunks: List[Chunk],
      updatedAt: Instant,
      sha256: Option[Sha256] = None,
      licence: Option[Stored.Licence] = None
  )

  object Stored:
    type FindingUidsKey = FindingUidsKey.T
    object FindingUidsKey extends Newtype[String, Pure]
    type Licence = Licence.T
    object Licence extends Newtype[String, Pure]
