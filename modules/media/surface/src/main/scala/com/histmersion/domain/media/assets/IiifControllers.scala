package com.histmersion
package domain.media.assets

import api.media.assets.IiifOperations
import api.media.assets.{Asset as WireAsset, Blob, Iiif as WireIiif}
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers as OperationHandlers
import util.nonempty.NonEmptyVector
import util.runtime.Live

import io.scalaland.chimney.dsl.*

final class IiifControllers(assets: AssetService, renderer: Iiif.Renderer, settings: Live[Iiif.Settings]):
  def info(source: WireAsset.Source, name: WireAsset.Name): Either[Problems, WireIiif.Info] =
    val current = settings.current
    val safe = Name.safe(Name.text(name.transformInto[Name]))
    for
      asset <- figure(source, safe)
      size <- renderer.info(asset.figure.bytes, current.budget).left.map(NonEmptyVector.one(_))
    yield WireIiif.Info.of(
      WireIiif.PublicUrl
        .id(current.publicUrl.transformInto[WireIiif.PublicUrl], source, safe.transformInto[WireAsset.Name]),
      width = size.width.transformInto[WireIiif.Dimension],
      height = size.height.transformInto[WireIiif.Dimension],
      context = renderer.profile.context.transformInto[WireIiif.PublicUrl],
      protocol = renderer.profile.protocol.transformInto[WireIiif.PublicUrl]
    )

  def image(
      source: WireAsset.Source,
      name: WireAsset.Name,
      region: WireIiif.Text,
      size: WireIiif.Text,
      rotation: WireIiif.Text,
      filename: WireIiif.Text
  ): Either[Problems, (Blob.Bytes, WireAsset.Mime)] =
    val current = settings.current
    for
      request <- Iiif.Text
        .request(
          region = region.transformInto[Iiif.Text],
          size = size.transformInto[Iiif.Text],
          rotation = rotation.transformInto[Iiif.Text],
          filename = filename.transformInto[Iiif.Text]
        )
        .left
        .map(reason =>
          NonEmptyVector.one(
            IiifControllers.Problem.Invalid(
              reason,
              reason match
                case Iiif.Problem.Region   => region
                case Iiif.Problem.Size     => size
                case Iiif.Problem.Rotation => rotation
                case Iiif.Problem.Format   => filename
                case Iiif.Problem.Outside | Iiif.Problem.Budget | Iiif.Problem.Corrupt | Iiif.Problem.Encoding =>
                  filename
            )
          )
        )
      asset <- figure(source, Name.safe(Name.text(name.transformInto[Name])))
      bytes <- renderer.image(asset.figure.bytes, request, current.budget).left.map(NonEmptyVector.one(_))
    yield (
      bytes.transformInto[Blob.Bytes],
      request.format match
        case Iiif.Format.Png  => WireAsset.Mime("image/png")
        case Iiif.Format.Jpeg => WireAsset.Mime("image/jpeg")
    )

  private def figure(source: WireAsset.Source, name: Name): Either[Problems, Asset] =
    assets
      .detail(source.transformInto[Asset.Source], name)
      .left
      .map(_.map {
        case Asset.Problem.MissingFigure(_, _) | Asset.Problem.MissingSource(_) =>
          IiifControllers.Problem.NoAsset(source, name.transformInto[WireAsset.Name])
        case other => other
      })

object IiifControllers:
  final class Handlers(controllers: IiifControllers, authorizer: Authorizer) extends OperationHandlers[IiifOperations]:
    def answer[I, O](operation: IiifOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
      operation match
        case IiifOperations.Info =>
          authorizer.lend(Grant.MediaRead, principal)(controllers.info(input._1, input._2)).flatten
        case IiifOperations.Image =>
          authorizer
            .lend(Grant.MediaRead, principal)(
              controllers.image(
                input._1._1,
                input._1._2,
                region = input._2._1._1,
                size = input._2._1._2,
                rotation = input._2._2._1,
                filename = input._2._2._2
              )
            )
            .flatten

  enum Problem extends KernelProblem derives CanEqual:
    case Invalid(reason: Iiif.Problem, input: WireIiif.Text)
    case NoAsset(source: WireAsset.Source, name: WireAsset.Name)
    def outcome: Outcome = this match
      case Invalid(_, _) => Outcome.Usage
      case NoAsset(_, _) => Outcome.NotFound
