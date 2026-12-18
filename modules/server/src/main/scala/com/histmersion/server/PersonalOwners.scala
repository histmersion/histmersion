package com.histmersion
package server

import domain.automation.goals.{GoalReferable, GoalService}
import domain.catalogue.events.{Event, EventService}
import domain.kernel.problem.Problems
import domain.library.sources.{Source, SourceService}
import domain.media.assets.IdentityService
import domain.research.articles.ArticleService
import server.views.{ArticleReadable, ArticleReferable, PictureReferable}
import util.identity.{Readable, Readables, RecordService, Referable, Referables}

final case class PersonalOwners(referables: Referables, readables: Readables)

object PersonalOwners:
  def of(
      sources: SourceService,
      articles: ArticleService,
      pictures: IdentityService,
      records: RecordService
  ): Either[Problems, PersonalOwners] =
    of(
      Vector(Source.Referable(sources), ArticleReferable(articles)),
      Vector(Source.Readable(sources), ArticleReadable(articles)),
      records,
      Vector(PictureReferable(pictures))
    )

  def of(sources: SourceService, records: RecordService): Either[Problems, PersonalOwners] =
    of(Vector(Source.Referable(sources)), Vector(Source.Readable(sources)), records)

  def of(
      sources: SourceService,
      articles: ArticleService,
      events: EventService,
      reading: Event.Referable.Reading,
      goals: GoalService,
      pictures: IdentityService,
      records: RecordService
  ): Either[Problems, PersonalOwners] =
    of(
      Vector(
        Source.Referable(sources),
        ArticleReferable(articles),
        Event.Referable(events, reading),
        GoalReferable(goals)
      ),
      Vector(Source.Readable(sources), ArticleReadable(articles)),
      records,
      Vector(PictureReferable(pictures))
    )

  private def of(
      owners: Vector[Referable.Owner],
      readers: Vector[Readable],
      records: RecordService,
      additional: Vector[Referable] = Vector.empty
  ): Either[Problems, PersonalOwners] =
    for
      referables <- Referables.of(owners.map(owner => Referable.Recorded(owner, records)) ++ additional)
      readables <- Readables.of(readers)
    yield PersonalOwners(referables = referables, readables = readables)
