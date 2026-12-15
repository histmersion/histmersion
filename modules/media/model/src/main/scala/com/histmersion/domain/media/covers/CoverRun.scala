package com.histmersion
package domain.media.covers

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.media.assets.{Asset, AssetService, DisplayService, MediaRole, Name, NewFigure}
import domain.media.figures.{FigurePick, IllustrationService}

import scala.annotation.tailrec
import scala.caps.SharedCapability

final class CoverRun(
    candidates: CoverCandidates,
    assets: AssetService,
    displays: DisplayService,
    pictures: SourcePictures,
    illustrations: IllustrationService,
    local: SourcePictures.Local^,
    files: CoverService.Files^,
    fetch: OpenLibrary.Fetch^,
    rules: FigurePick.Rules,
    thumbnails: NewFigure.Thumbnails^
) extends SharedCapability:
  import CoverRun.*

  private val withoutLocal = new SourcePictures.Local:
    def acquire(source: Asset.Source, mode: OpenLibraryService.Mode, creator: Creator, files: CoverService.Files^)(using
        Granted.MediaWrite
    ): Either[Problems, SourcePictures.Local.Result] =
      Right(SourcePictures.Local.Result.Missing(Vector.empty, None, OpenLibraryService.Check.none))

  private def acquire(key: CoverCandidates.Keys, request: Request)(using
      Granted.MediaWrite
  ): Either[Problems, SourcePictures.Result] =
    val isbns = key.isbn.orElse(request.isbn.filter(_ => request.query.only.nonEmpty)).toVector
    if request.providers.openLibrary == Include.Yes then
      pictures.cover(
        key.source,
        isbns,
        key.oclc,
        request.mode,
        request.creator,
        if request.providers.calibre == Include.Yes then local else withoutLocal,
        files,
        fetch
      )
    else
      for
        current <- assets.admitted(key.source)
        result <- local.acquire(current, request.mode, request.creator, files)
      yield result match
        case SourcePictures.Local.Result.Preview(key) =>
          SourcePictures.Result.Preview(CoverChoice.Pick.Calibre(CoverChoice.Local.lift.carried(key)))
        case SourcePictures.Local.Result.Stored(asset)    => SourcePictures.Result.Stored(asset)
        case SourcePictures.Local.Result.Missing(_, _, _) => SourcePictures.Result.Skipped(OpenLibrary.Reason.NoKey)
        case SourcePictures.Local.Result.Unavailable(reason, _) => SourcePictures.Result.LocalSkipped(reason)

  def run(request: Request, control: Control)(using Granted.MediaWrite): Either[Problems, Outcome] =
    for
      only <- request.query.only.fold[Either[Problems, Option[Asset.Source]]](Right(None)) { source =>
        assets.admitted(source).map(Some(_))
      }
      query = CoverCandidates.Query(only, request.query.refresh, request.query.limit)
      localKeys <-
        if request.covers == Include.Yes && request.providers.calibre == Include.Yes then candidates.calibre(query)
        else Right(Vector.empty)
      remoteKeys <-
        if request.covers == Include.Yes && request.providers.openLibrary == Include.Yes then candidates.covers(query)
        else Right(Vector.empty)
      hinted <-
        if request.covers == Include.Yes && request.providers.openLibrary == Include.Yes && localKeys.isEmpty && remoteKeys.isEmpty
        then
          (only, request.isbn) match
            case (Some(source), Some(isbn)) =>
              displays.sourcePicture(source, MediaRole.Cover).map { current =>
                if query.refresh == CoverCandidates.Refresh.Refresh || current.isEmpty then
                  Vector(CoverCandidates.Keys(source, Some(isbn), None, None))
                else Vector.empty
              }
            case _ => Right(Vector.empty)
        else Right(Vector.empty)
      figures <- if request.illustrations == Include.Yes then candidates.illustrations(query) else Right(Vector.empty)
      keys = (localKeys ++ remoteKeys ++ hinted).foldLeft(Vector.empty[CoverCandidates.Keys]) { (found, key) =>
        if found.exists(_.source == key.source) then found else found :+ key
      }
      byName = keys.map(key => Name.lift.carried(key.source) -> key).toMap
      ordered = Name.ordered(byName.keys.toVector).flatMap(byName.get)
      tasks = ordered.map(Task.Cover.apply) ++ figures.map(Task.Illustration.apply)
      outcome <- resume(Cursor(request, tasks, Report(Vector.empty)), control)
    yield outcome

  def resume(cursor: Cursor, control: Control)(using Granted.MediaWrite): Either[Problems, Outcome] =
    @tailrec def walk(remaining: Vector[Task], report: Report): Either[Problems, Outcome] =
      remaining.headOption match
        case None       => Right(Outcome.Finished(report))
        case Some(task) =>
          control.stop match
            case Some(Stop.Pause)  => Right(Outcome.Paused(Cursor(cursor.request, remaining, report)))
            case Some(Stop.Cancel) => Right(Outcome.Cancelled(report))
            case None              =>
              val entry = task match
                case Task.Cover(key) =>
                  acquire(key, cursor.request)
                    .fold(Entry.Refused(key.source, MediaRole.Cover, _), Entry.Cover(key.source, _))
                case Task.Illustration(source) =>
                  illustrations
                    .choose(
                      source,
                      if cursor.request.mode == OpenLibraryService.Mode.Preview then IllustrationService.Mode.Preview
                      else IllustrationService.Mode.Apply,
                      rules,
                      cursor.request.creator,
                      thumbnails
                    )
                    .fold(Entry.Refused(source, MediaRole.Illustration, _), Entry.Illustration(source, _))
              val next = Report(report.entries :+ entry)
              control.progress(next) match
                case Left(problems) => Left(problems)
                case Right(())      => walk(remaining.tail, next)
    walk(cursor.remaining, cursor.report)

object CoverRun:
  enum Include derives CanEqual:
    case Yes, No

  final case class Providers(calibre: Include, openLibrary: Include)

  final case class Request(
      query: CoverCandidates.Query,
      mode: OpenLibraryService.Mode,
      covers: Include,
      illustrations: Include,
      isbn: Option[CoverChoice.Isbn],
      creator: Creator,
      providers: Providers = Providers(calibre = Include.Yes, openLibrary = Include.Yes)
  )

  enum Task:
    case Cover(keys: CoverCandidates.Keys)
    case Illustration(source: Asset.Source)

  enum Entry:
    case Cover(source: Asset.Source, result: SourcePictures.Result)
    case Illustration(source: Asset.Source, result: IllustrationService.Selection)
    case Refused(source: Asset.Source, role: MediaRole, problems: Problems)

  final case class Report(entries: Vector[Entry])
  final case class Cursor(request: Request, remaining: Vector[Task], report: Report)

  enum Stop derives CanEqual:
    case Pause, Cancel

  enum Outcome:
    case Finished(report: Report)
    case Paused(cursor: Cursor)
    case Cancelled(report: Report)

  trait Control extends SharedCapability:
    def stop: Option[Stop]
    def progress(report: Report): Either[Problems, Unit]
