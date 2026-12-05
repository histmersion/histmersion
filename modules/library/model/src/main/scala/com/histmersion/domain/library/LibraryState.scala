package com.histmersion.domain.library

import com.histmersion.domain.library.citations.Edge
import com.histmersion.domain.library.findings.Finding
import com.histmersion.domain.library.sources.{Body, Source}

final case class LibraryState(
    sources: Map[Citekey, Source],
    renamed: Map[Citekey, Citekey],
    bodies: Map[Citekey, Body],
    edges: Vector[Edge],
    unresolved: Vector[Edge.Unresolved],
    findings: Vector[Finding]
)

object LibraryState:
  def empty: LibraryState =
    LibraryState(
      sources = Map.empty,
      renamed = Map.empty,
      bodies = Map.empty,
      edges = Vector.empty,
      unresolved = Vector.empty,
      findings = Vector.empty
    )
