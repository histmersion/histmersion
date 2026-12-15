package com.histmersion
package domain.media.figures

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.media.assets.{Asset, AssetService, DisplayService, MediaRole, Mime, NewFigure, PictureService}
import util.database.SharedTransactor
import util.nonempty.NonEmptyVector

import io.scalaland.chimney.dsl.*

trait IllustrationService:
  def choose(
      source: Asset.Source,
      mode: IllustrationService.Mode,
      rules: FigurePick.Rules,
      creator: Creator,
      thumbnails: NewFigure.Thumbnails^
  )(using Granted.MediaWrite): Either[Problems, IllustrationService.Selection]

object IllustrationService:
  enum Mode derives CanEqual:
    case Preview, Apply

  enum Selection:
    case Selected(asset: Asset)
    case Skipped(reason: Reason)

  enum Reason derives CanEqual:
    case NoFigures, NoFit

  enum Problem extends KernelProblem derives CanEqual:
    case Changed(source: Asset.Source)
    def outcome: Outcome = Outcome.Conflict

  trait Sources:
    def markdown(source: Asset.Source): Either[Problems, FigurePick.Text]

  def apply(
      transactions: SharedTransactor,
      assets: AssetService,
      pictures: PictureService,
      displays: DisplayService,
      sources: Sources
  ): IllustrationService = Implementation(transactions, assets, pictures, displays, sources)

  final class InMemory(
      transactions: SharedTransactor,
      assets: AssetService,
      pictures: PictureService,
      displays: DisplayService,
      sources: Sources
  ) extends IllustrationService:
    private val service = Implementation(transactions, assets, pictures, displays, sources)
    def choose(
        source: Asset.Source,
        mode: Mode,
        rules: FigurePick.Rules,
        creator: Creator,
        thumbnails: NewFigure.Thumbnails^
    )(using Granted.MediaWrite): Either[Problems, Selection] = service.choose(source, mode, rules, creator, thumbnails)

  private def ranked(figures: Vector[Asset], text: FigurePick.Text, rules: FigurePick.Rules): Selection =
    if figures.isEmpty then Selection.Skipped(Reason.NoFigures)
    else
      val candidates = figures.map(
        _.figure
          .into[FigurePick]
          .withFieldComputed(_.width, _.width.map(FigurePick.Pixels.lift.carried(_)))
          .withFieldComputed(_.height, _.height.map(FigurePick.Pixels.lift.carried(_)))
          .withFieldConst(_.refs, FigurePick.References(0))
          .withFieldConst(_.firstAt, None)
          .withFieldUnused(_.mime)
          .withFieldUnused(_.bytes)
          .transform
      )
      FigurePick
        .choose(FigurePick.Text.referenced(text, candidates), rules)
        .flatMap(pick => figures.find(_.figure.name == pick.name))
        .fold[Selection](Selection.Skipped(Reason.NoFit))(Selection.Selected.apply)

  final private class Implementation(
      transactions: SharedTransactor,
      assets: AssetService,
      pictures: PictureService,
      displays: DisplayService,
      sources: Sources
  ) extends IllustrationService:
    private def selection(source: Asset.Source, rules: FigurePick.Rules): Either[Problems, Selection] =
      for
        figures <- assets.figures(source).map(_.filter(asset => Mime.image(asset.figure.mime)))
        text <- sources.markdown(source)
      yield ranked(figures, text, rules)

    def choose(
        source: Asset.Source,
        mode: Mode,
        rules: FigurePick.Rules,
        creator: Creator,
        thumbnails: NewFigure.Thumbnails^
    )(using Granted.MediaWrite): Either[Problems, Selection] =
      transactions.readOnly(selection(source, rules)).flatMap {
        case skipped @ Selection.Skipped(_)                           => Right(skipped)
        case selected @ Selection.Selected(_) if mode == Mode.Preview => Right(selected)
        case Selection.Selected(before)                               =>
          val thumbnail = if before.thumbnail.isDefined then None else thumbnails.thumbnail(before.figure).toOption
          transactions.atomically {
            for
              _ <- displays.setSourcePicture(source, before.uid, MediaRole.Illustration, None, creator)
              checked <- selection(source, rules)
              _ <- checked match
                case Selection.Selected(current) if current.uid == before.uid && current.revision == before.revision =>
                  Right(())
                case Selection.Selected(_) | Selection.Skipped(_) => Left(NonEmptyVector.one(Problem.Changed(source)))
              stored <- thumbnail.fold[Either[Problems, Asset]](assets.show(before.uid))(figure =>
                pictures.setThumbnail(before.uid, before.revision, figure, creator)
              )
            yield Selection.Selected(stored)
          }
      }
