package com.histmersion
package domain.library

import domain.kernel.entity.Id
import domain.library.citations.Edge
import domain.library.findings.Finding
import domain.library.sources.{Body, Source}
import domain.media.MediaState
import util.identity.Record

final case class LibraryState(
    sources: Map[Citekey, Source],
    renamed: Map[Citekey, Citekey],
    bodies: Map[Citekey, Body],
    scans: Map[Citekey, Body.Text],
    edges: Vector[Edge],
    unresolved: Vector[Edge.Unresolved],
    findings: Vector[Finding],
    isbns: Map[Id[Record], Vector[Source.Isbn]] = Map.empty,
    media: MediaState = MediaState.empty,
    aliasTimes: Map[Citekey, Source.Time] = Map.empty,
    oclcs: Map[Id[Record], Vector[Source.Oclc]] = Map.empty
)

object LibraryState:
  def empty: LibraryState =
    LibraryState(
      sources = Map.empty,
      renamed = Map.empty,
      bodies = Map.empty,
      scans = Map.empty,
      edges = Vector.empty,
      unresolved = Vector.empty,
      findings = Vector.empty
    )
