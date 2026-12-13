package com.histmersion
package domain.media.assets

import api.media.assets.Asset as WireAsset
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.boundary.json.Base64
import util.nonempty.NonEmptyVector

final class FigureUploads(assets: AssetService, measured: NewFigure.Measure, limit: Bytes.Limit):
  import FigureUploads.*

  def store(source: WireAsset.Source, inputs: Vector[WireAsset.Input])(using
      Granted.MediaWrite
  ): Either[Problems, WireAsset.Stored] =
    for
      admitted <- assets.admitted(Asset.Source.lift.carried(source))
      figures <- decode(inputs)
      stored <- assets.addFigures(
        admitted,
        figures,
        Creator.Unattributed(Creator.Surface.Rest)
      )
    yield WireAsset.Stored(source, WireAsset.Count.lift.carried(stored.accepted))

  private[media] def decode(inputs: Vector[WireAsset.Input]): Either[Problems, Vector[NewFigure]] =
    inputs.foldLeft[Either[Problems, Vector[NewFigure]]](Right(Vector.empty)) { (before, input) =>
      for
        previous <- before
        name = Name.safe(Name.text(Name.lift.carried(input.name)))
        described = WireAsset.Name.lift.carried(name)
        bytes <- Base64
          .decoded(Base64.lift.carried(input.base64))
          .left
          .map(reason => NonEmptyVector.one(Problem.InvalidBase64(described, reason)))
        value = Bytes.from(bytes.toVector)
        _ <- Either.cond(
          Bytes.admitted(value, limit),
          (),
          NonEmptyVector.one(Problem.Unusable(described, Bytes.size(value), limit))
        )
        size = measured.file(name, value)
      yield previous :+ NewFigure(
        name,
        Mime.lift.carried(input.mime),
        value,
        input.width.map(NewFigure.Width.lift.carried(_)).orElse(size.width),
        input.height.map(NewFigure.Height.lift.carried(_)).orElse(size.height)
      )
    }

object FigureUploads:
  enum Problem extends KernelProblem derives CanEqual:
    case InvalidBase64(name: WireAsset.Name, reason: Base64.Failure)
    case Unusable(name: WireAsset.Name, size: Bytes.Size, limit: Bytes.Limit)

    def outcome: Outcome = Outcome.Usage
