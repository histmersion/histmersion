package com.histmersion
package domain.media.covers

import api.jobs.JobDetail
import api.media.assets.Asset as WireAsset
import api.media.covers.MediaCovers
import api.media.pictures.Picture
import domain.media.assets.{Asset, MediaRole}
import domain.media.figures.IllustrationService
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.registry.Answers
import util.jobs.Job

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import io.github.iltotore.iron.constraint.any.Pure

final class CoverReports(answers: Answers):
  import CoverReports.Text
  private def text(value: String): MediaCovers.Text = MediaCovers.Text.lift.carried(Text.of(value))
  private def line(source: Asset.Source, role: MediaRole, provider: Asset.Provider, detail: MediaCovers.Text) =
    MediaCovers.Line(
      WireAsset.Source.lift.carried(source),
      role = text(role.word),
      Picture.Provider.lift.carried(provider),
      detail = detail
    )

  private def cover(source: Asset.Source, result: SourcePictures.Result): Option[MediaCovers.Line] = result match
    case SourcePictures.Result.Preview(CoverChoice.Pick.Calibre(key)) =>
      Some(line(source, MediaRole.Cover, Asset.Provider("calibre"), text(s"Calibre id ${key.shown}")))
    case SourcePictures.Result.Preview(CoverChoice.Pick.OpenLibrary(key)) =>
      Some(
        line(
          source,
          MediaRole.Cover,
          Asset.Provider("open-library"),
          MediaCovers.Text.lift.carried(OpenLibrary.Key.stored(key))
        )
      )
    case SourcePictures.Result.Stored(asset) =>
      asset.origin match
        case Asset.Origin.Provider(provider, key, _, _) =>
          Some(
            line(
              source,
              MediaRole.Cover,
              provider,
              if provider == Asset.Provider("calibre") then text(s"Calibre id ${key.shown}")
              else MediaCovers.Text.lift.carried(key)
            )
          )
        case Asset.Origin.Source(_, _, _) => None
    case SourcePictures.Result.Skipped(_) | SourcePictures.Result.LocalSkipped(_) | SourcePictures.Result.Failed(_) =>
      None

  private def skipped(entry: CoverRun.Entry): Option[MediaCovers.Text] = entry match
    case CoverRun.Entry.Cover(_, SourcePictures.Result.LocalSkipped(reason)) =>
      Some(text("cover: " + (reason match
        case SourcePictures.Local.Reason.MissingBook  => "Calibre id not in the library"
        case SourcePictures.Local.Reason.MissingCover => "no cover file in Calibre, no ISBN")))
    case CoverRun.Entry.Cover(_, SourcePictures.Result.Skipped(reason)) =>
      Some(text("cover: " + (reason match
        case OpenLibrary.Reason.NoKey           => "no usable ISBN or OCLC number"
        case OpenLibrary.Reason.Missing         => "Open Library has no cover"
        case OpenLibrary.Reason.DownloadLimit   => "cover is larger than media.max-bytes"
        case OpenLibrary.Reason.Oversized(size) => s"cover of ${size.shown} bytes is larger than media.max-bytes"
        case OpenLibrary.Reason.NotImage(mime)  => s"Open Library answered ${mime.shown}, not an image")))
    case CoverRun.Entry.Illustration(_, IllustrationService.Selection.Skipped(reason)) =>
      Some(text("illustration: " + (reason match
        case IllustrationService.Reason.NoFigures => "no figures"
        case IllustrationService.Reason.NoFit     => "no figure fit to illustrate it")))
    case CoverRun.Entry.Cover(
          _,
          SourcePictures.Result.Preview(_) | SourcePictures.Result.Stored(_) | SourcePictures.Result.Failed(_)
        ) | CoverRun.Entry.Illustration(_, IllustrationService.Selection.Selected(_)) |
        CoverRun.Entry.Refused(_, _, _) =>
      None

  def report(request: CoverRun.Request, report: CoverRun.Report): MediaCovers.Report =
    val lines = report.entries.flatMap {
      case CoverRun.Entry.Cover(source, result)                                               => cover(source, result)
      case CoverRun.Entry.Illustration(source, IllustrationService.Selection.Selected(asset)) =>
        Some(
          line(
            source,
            MediaRole.Illustration,
            Asset.Provider("source"),
            MediaCovers.Text.lift.carried(asset.figure.name)
          )
        )
      case CoverRun.Entry.Illustration(_, IllustrationService.Selection.Skipped(_)) | CoverRun.Entry.Refused(_, _, _) =>
        None
    }
    val sources = report.entries.map {
      case CoverRun.Entry.Cover(source, _)        => source
      case CoverRun.Entry.Illustration(source, _) => source
      case CoverRun.Entry.Refused(source, _, _)   => source
    }.distinct
    val notes = report.entries.flatMap(skipped)
    val tallies = MediaCovers.Text
      .ordered(notes.distinct)
      .map(key =>
        MediaCovers.Tally(key, MediaCovers.Count.of(notes.filter(_ == key)), MediaCovers.Flag(literal = true))
      )
    val failures = report.entries.flatMap {
      case CoverRun.Entry.Cover(source, SourcePictures.Result.Failed(problems)) =>
        Some(
          text(
            s"${source.shown}: Open Library: ${problems.toVector.map(answers.wire(_).text.shown).mkString("; ")}"
          )
        )
      case CoverRun.Entry.Refused(source, _, problems) =>
        Some(
          text(s"${source.shown}: ${problems.toVector.map(answers.wire(_).text.shown).mkString("; ")}")
        )
      case CoverRun.Entry.Cover(
            _,
            SourcePictures.Result.Preview(_) | SourcePictures.Result.Stored(_) | SourcePictures.Result.Skipped(_) |
            SourcePictures.Result.LocalSkipped(_)
          ) | CoverRun.Entry.Illustration(_, _) =>
        None
    }
    MediaCovers.Report(
      if request.mode == OpenLibraryService.Mode.Preview then MediaCovers.Flag(literal = true)
      else MediaCovers.Flag(literal = false),
      sources = MediaCovers.Count.of(sources),
      covers = MediaCovers.Count.of(lines.filter(_.role == MediaCovers.Text("cover"))),
      illustrations = MediaCovers.Count.of(lines.filter(_.role == MediaCovers.Text("illustration"))),
      lines,
      MediaCovers.Count.ranked(tallies),
      failures
    )

  def progress(request: CoverRun.Request, completed: CoverRun.Report): Job.Progress =
    val result = report(request, completed)
    Job.Progress.lift.carried(
      text(
        s"${result.sources.shown} source(s) · ${result.covers.shown} cover(s) · ${result.illustrations.shown} illustration(s) · ${result.failed.size.toString} failed"
      )
    )

  def detail(request: CoverRun.Request, completed: CoverRun.Report): Job.Detail =
    Job.Detail.lift.carried(
      text(
        writeToString(
          JobDetail(
            about = None,
            basemap = None,
            eventImport = None,
            eventRederive = None,
            events = None,
            init = None,
            mergeApply = None,
            media = Some(JobDetail.Raw.lift.carried(MediaCovers.markdown(report(request, completed)))),
            planHash = None,
            recheck = None,
            skippedPeriodCount = JobDetail.SkippedCount(0),
            skippedPeriods = Vector.empty,
            vacuum = None
          )
        )
      )
    )

object CoverReports:
  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    private[CoverReports] def of(text: String): Text = carry(text)
