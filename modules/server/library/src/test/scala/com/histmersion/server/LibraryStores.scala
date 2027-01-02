package com.histmersion
package server

import config.library.LibraryConfig
import config.settings.Layers
import domain.automation.goals.{GoalService, PostgresGoalRepository}
import domain.automation.worklists.{PostgresQueueRepository, QueueService}
import domain.catalogue.gazetteer.{GazetteerService, PostgresGazetteerRepository}
import domain.kernel.entity.Id
import domain.library.Citekey
import domain.library.sources.{
  ArticleMentions,
  AutomationSourceReferrer,
  MediaReferrer,
  PostgresSourceRepository,
  Source,
  SourceService
}
import domain.media.links.PostgresMediaReferences
import util.data.exchange.Carried
import util.database.Database
import util.identity.{IdentityExchange, Ids, Origin, OriginService, PostgresIdentityExchange, PostgresOriginRepository}

import munit.Assertions

import java.time.Clock
import java.util.Random

object LibraryStores:
  def settings: LibraryConfig =
    Layers
      .of(TestLibraryDefaults.bundled, Layers.UserFile.none, Map.empty)
      .left
      .map(_.toString)
      .flatMap(layers => LibraryConfig.settings(layers.resolved).left.map(_.toString))
      .fold(problem => Assertions.fail(problem), identity)

  def checks: LibraryConfig.Lint =
    Layers
      .of(TestLibraryDefaults.bundled, Layers.UserFile.none, Map.empty)
      .left
      .map(_.toString)
      .flatMap(layers => LibraryConfig.checks(layers.resolved).left.map(_.toString))
      .fold(problem => Assertions.fail(problem), identity)

  def stored(
      database: Database,
      origin: Id[Origin] = TestLibraryDefaults.origin,
      random: Random = Random(7),
      clock: Clock = TestLibraryDefaults.clock,
      above: Vector[Source.Referrer] = Vector.empty
  ): SourceService =
    val library = settings
    val core = SourceService(
      transactor = database.transactor,
      repository = PostgresSourceRepository(Some(PostgresGazetteerRepository() -> GazetteerService.ToleranceKm(10.0))),
      site = SourceService.Site(
        clock = clock,
        passages = library.limits,
        fullText = library.fullTextChars,
        chunk = library.chunkChars,
        mentions = ArticleMentions.Known(
          Map(
            Citekey("zqalpha1990_tell") -> Vector(
              ArticleMentions.Mention(
                slug = ArticleMentions.Slug("zq_article"),
                title = Some(ArticleMentions.Title("Zq walls"))
              )
            )
          )
        ),
        ids = Ids(clock, random),
        origin = origin
      ),
      referrers = Source.Referrer.Registry(
        Vector(MediaReferrer(PostgresMediaReferences(), clock)) ++ above ++ Vector(
          AutomationSourceReferrer(
            GoalService.References(PostgresGoalRepository()),
            QueueService.Worklog(PostgresQueueRepository(), Carried.Site(clock, Ids(clock, random), origin)),
            clock
          )
        )
      )
    )
    IdentitySources(
      core,
      IdentityExchange(database.transactor, PostgresIdentityExchange()),
      database.transactor,
      OriginService(database.transactor, PostgresOriginRepository()),
      TestLibraryDefaults.clock
    )
