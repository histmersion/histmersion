package com.histmersion.domain.library.notes

import com.histmersion.domain.library.citations.{Edge, Neighbor}
import com.histmersion.domain.library.findings.Finding
import com.histmersion.domain.library.sources.Source
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final case class SourceNote(
    source: Source,
    findings: Vector[Finding],
    supersededBy: Option[Edge.Name],
    body: Option[Source.Notes]
)

object SourceNote:
  type Text = Text.T
  object Text extends Newtype[String, Pure]

  trait Format:
    def written(note: SourceNote): Text

  def of(source: Source, findings: Vector[Finding], neighbors: Vector[Neighbor]): SourceNote =
    SourceNote(
      source = source,
      findings = findings,
      supersededBy = neighbors.collectFirst {
        case neighbor if neighbor.direction == Neighbor.Direction.Out && neighbor.kind == Edge.Kind.SupersededBy =>
          neighbor.other.name
      },
      body = source.notes.flatMap(_.trimmed)
    )
