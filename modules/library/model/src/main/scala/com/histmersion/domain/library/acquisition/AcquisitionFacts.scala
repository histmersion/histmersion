package com.histmersion
package domain.library.acquisition

import domain.kernel.grant.{Granted, Permission}
import domain.kernel.problem.Problems
import domain.library.sources.{Source, SourceService}

final class AcquisitionFacts(sources: SourceService, worklist: WorklistService, attempts: AttemptService):
  def open()(using Granted[Permission.LibraryRead | Permission.LibraryWrite]): Either[Problems, Vector[Recheck.Fact]] =
    worklist.list(Worklist.Scope.Open).flatMap(gathered)

  def one(item: Worklist.Item)(using
      Granted[Permission.LibraryRead | Permission.LibraryWrite]
  ): Either[Problems, Recheck.Fact] =
    gathered(Vector(item)).flatMap(_.headOption.toRight(Worklist.missing(item.id)))

  private def gathered(
      items: Vector[Worklist.Item]
  )(using Granted[Permission.LibraryRead | Permission.LibraryWrite]): Either[Problems, Vector[Recheck.Fact]] =
    for
      histories <- attempts.of(items.map(_.id))
      held <- sources.holdingDois(
        items
          .flatMap(item => Work.Doi.within(Work.Written.lift.carried(item.text)))
          .map(Source.Doi.lift.carried(_))
          .toSet
      )
      originals <- held.toVector.sortBy(_._2).foldLeft[Either[Problems, Map[Work.Doi, Recheck.Held]]](Right(Map.empty)) {
        (before, pair) =>
          for
            found <- before
            source <- sources.get(pair._2)
            scan <- sources.scan(pair._2)
          yield found.updated(
            Work.Doi.lift.carried(pair._1),
            Recheck.Held(
              source.citekey,
              if source.sha256.isDefined || scan.flatMap(_.converted).isDefined then Recheck.Held.Original.Stored
              else Recheck.Held.Original.Missing
            )
          )
      }
    yield items.map(item =>
      Recheck.Fact(item, Recheck.action(item.text, originals), histories.getOrElse(item.id, Vector.empty))
    )
