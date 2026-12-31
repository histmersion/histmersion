package com.histmersion
package server

import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.SourceService
import domain.media.assets.Asset
import domain.media.figures.{FigurePick, IllustrationService}
import util.nonempty.NonEmptyVector

final class SourceIllustrations(sources: SourceService) extends IllustrationService.Sources:
  def markdown(source: Asset.Source): Either[Problems, FigurePick.Text] =
    Citekey.lift.parsed(source).left.map(_ => NonEmptyVector.one(Asset.Problem.InvalidSource(source))).flatMap { key =>
      sources.scan(key).map(_.fold(FigurePick.Text(""))(FigurePick.Text.lift.carried(_)))
    }
