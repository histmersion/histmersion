package com.histmersion
package server

import api.kernel.problem.Problem as WireProblem
import domain.kernel.problem.Problem
import domain.media.assets.{
  Asset,
  FigureControllers,
  FigureUploads,
  Iiif,
  IiifControllers,
  MediaWording,
  PictureControllers
}
import domain.media.covers.{CoversControllers, CoverService, SourcePictures}
import domain.media.figures.{FigureService, IllustrationService}
import domain.media.imports.{ImportProvider, ImportsControllers, ImportTarget, ImportWording, MediaJobRunner}
import domain.media.links.AssetLink
import kernel.boundary.text.Show.shown
import operations.registry.Answers

final class MediaAnswers private (lower: Answers) extends Answers:
  def wire(problem: Problem): WireProblem = problem match
    case request: CoversControllers.Problem =>
      val (kind, message) = request match
        case CoversControllers.Problem.DryJob =>
          (WireProblem.Case("DryJob"), WireProblem.Text("a dry run answers at once: POST /api/media/covers"))
        case CoversControllers.Problem.BulkApply =>
          (
            WireProblem.Case("BulkApply"),
            WireProblem.Text("a run over every source is a job: POST /api/media/covers/job")
          )
        case CoversControllers.Problem.Stopped =>
          (WireProblem.Case("Stopped"), WireProblem.Text("the synchronous source pictures run stopped unexpectedly"))
      UtilAnswers.entry(WireProblem.Group("media"), kind, message)
    case SourcePictures.Problem.Changed(source) =>
      UtilAnswers.entry(
        WireProblem.Group("media"),
        WireProblem.Case("Changed"),
        UtilAnswers.text(
          s"the Calibre link of '${source.shown}' changed while its cover was being prepared; try again"
        )
      )
    case IllustrationService.Problem.Changed(source) =>
      UtilAnswers.entry(
        WireProblem.Group("media"),
        WireProblem.Case("Changed"),
        UtilAnswers.text(
          s"the figures or converted text of '${source.shown}' changed while its illustration was being prepared; try again"
        )
      )
    case cover: CoverService.Problem   => MediaWording.cover(cover)
    case FigureService.Problem.Changed =>
      UtilAnswers.entry(
        WireProblem.Group("media"),
        WireProblem.Case("Changed"),
        WireProblem.Text("the eligible figures changed while their licences were being filled; try again")
      )
    case request: ImportsControllers.Problem => ImportWording.request(request)
    case provider: ImportProvider.Problem    => ImportWording.provider(provider)
    case target: ImportTarget.Problem        => ImportWording.target(target)
    case job: MediaJobRunner.Problem         => ImportWording.job(job)
    case image: Iiif.Problem                 => MediaWording.iiif(image)
    case image: IiifControllers.Problem      => MediaWording.iiifRequest(image)
    case asset: Asset.Problem                => MediaWording.asset(asset)
    case link: AssetLink.Problem             => MediaWording.link(link)
    case asked: PictureControllers.Problem   => MediaWording.request(asked)
    case asked: FigureControllers.Problem    => MediaWording.figure(asked)
    case upload: FigureUploads.Problem       => MediaWording.upload(upload)
    case _                                   => lower.wire(problem)

object MediaAnswers:
  def apply(): MediaAnswers = new MediaAnswers(CatalogueAnswers())
