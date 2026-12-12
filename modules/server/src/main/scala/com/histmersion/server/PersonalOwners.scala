package com.histmersion.server

import com.histmersion.domain.catalogue.events.{Event, EventService}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.sources.{Source, SourceService}
import com.histmersion.domain.research.articles.ArticleService
import com.histmersion.server.views.{ArticleReadable, ArticleReferable}
import com.histmersion.util.identity.{Readable, Readables, RecordService, Referable, Referables}

final case class PersonalOwners(referables: Referables, readables: Readables)

object PersonalOwners:
  def of(sources: SourceService, records: RecordService): Either[Problems, PersonalOwners] =
    of(Vector(Source.Referable(sources)), Vector(Source.Readable(sources)), records)

  def of(
      sources: SourceService,
      articles: ArticleService,
      events: EventService,
      reading: Event.Referable.Reading,
      records: RecordService
  ): Either[Problems, PersonalOwners] =
    of(
      Vector(Source.Referable(sources), ArticleReferable(articles), Event.Referable(events, reading)),
      Vector(Source.Readable(sources), ArticleReadable(articles)),
      records
    )

  private def of(
      owners: Vector[Referable.Owner],
      readers: Vector[Readable],
      records: RecordService
  ): Either[Problems, PersonalOwners] =
    for
      referables <- Referables.of(owners.map(owner => Referable.Recorded(owner, records)))
      readables <- Readables.of(readers)
    yield PersonalOwners(referables = referables, readables = readables)
