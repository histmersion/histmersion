package com.histmersion
package domain.library.data

import domain.kernel.problem.Problems
import domain.library.sources.SourceService
import util.data.diagnostics.{Figure, Figures}
import util.data.registry.Contribution

final class LibraryFigures(sources: SourceService) extends Figures:
  def owner: Contribution.Owner = LibraryProtocol.contribution.owner

  def counted(): Either[Problems, Vector[Figure]] =
    sources.figures.map(found =>
      Vector(Figure(Figure.Noun("sources"), found.sources), Figure(Figure.Noun("findings"), found.findings))
    )
