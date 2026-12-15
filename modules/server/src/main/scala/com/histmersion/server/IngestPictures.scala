package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.ingest.Ingest
import domain.media.assets.{Asset, NewFigure}
import domain.media.covers.{CoverCandidates, OpenLibrary, OpenLibraryService}
import domain.media.figures.{FigurePick, IllustrationService}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.nonempty.NonEmptyVector
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure

final class IngestPictures(
    illustrations: IllustrationService,
    candidates: CoverCandidates,
    covers: OpenLibraryService,
    rules: Live[FigurePick.Rules],
    thumbnails: NewFigure.Thumbnails^,
    fetch: OpenLibrary.Fetch^,
    authorizer: Authorizer
) extends Ingest.Pictures:
  def stored(citekey: Citekey, creator: Creator)(using
      library: Granted.LibraryWrite
  ): Either[Problems, Option[Ingest.Note]] =
    authorizer
      .lend(Grant.MediaWrite, library.principal) {
        val source = Asset.Source.lift.carried(citekey)
        val illustration = illustrations
          .choose(source, IllustrationService.Mode.Apply, rules.current, creator, thumbnails)
          .map {
            case IllustrationService.Selection.Selected(asset) => Some(s"illustration ${asset.figure.name.shown}")
            case IllustrationService.Selection.Skipped(_)      => None
          }
        val cover = candidates
          .covers(CoverCandidates.Query(Some(source), CoverCandidates.Refresh.Reuse, CoverCandidates.Limit(1)))
          .flatMap { keys =>
            keys.headOption.fold[Either[Problems, Option[String]]](Right(None)) { key =>
              covers
                .acquire(source, key.isbn.toVector, key.oclc, OpenLibraryService.Mode.Apply, creator, fetch)
                .flatMap {
                  case OpenLibraryService.Result.Stored(asset) =>
                    Right(Some(s"cover ${asset.origin match
                        case Asset.Origin.Provider(_, key, _, _) => key.shown
                        case Asset.Origin.Source(_, _, _)        => asset.figure.name.shown
                      }"))
                  case OpenLibraryService.Result.Preview(_) | OpenLibraryService.Result.Skipped(_) => Right(None)
                  case OpenLibraryService.Result.Failed(problems)                                  => Left(problems)
                }
            }
          }
        val (failures, notes) = Vector(illustration, cover).partitionMap(identity)
        NonEmptyVector.from(failures.flatMap(_.toVector)).toLeft(notes.flatten).map(IngestPictures.Text.note)
      }
      .flatten

object IngestPictures:
  private object Text extends Newtype[String, Pure]:
    def note(parts: Vector[String]): Option[Ingest.Note] =
      Option.when(parts.nonEmpty)(Ingest.Note.lift.carried(carry(parts.mkString(" · "))))
