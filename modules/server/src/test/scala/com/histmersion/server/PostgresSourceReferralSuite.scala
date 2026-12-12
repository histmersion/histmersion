package com.histmersion.server

import com.histmersion.domain.library.sources.{ArticleMentions, Body, PostgresSourceRepository, Source, SourceService}
import com.histmersion.domain.research.articles.{ArticleService, PostgresArticleRepository, ResearchReferrer}
import com.histmersion.util.database.{Instance, TestDatabase}
import com.histmersion.util.identity.{Ids, OriginService, PostgresOriginRepository}
import java.util.Random
import scala.concurrent.duration.Duration

final class PostgresSourceReferralSuite extends SourceReferralContract:
  import SourceReferralContract.*

  override def munitTimeout: Duration = Duration(5, "min")

  protected def withWorld[A](refusing: Refusal)(use: World => A): A =
    TestDatabase.scratch("source_referrals") { settings =>
      TestDatabase.opened(settings, Instance.Holder("source-referrals")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val here = OriginService(database.transactor, PostgresOriginRepository())
          .here()
          .fold(problems => fail(problems.toString), _.id)
        val referrers = Vector(ResearchReferrer(PostgresArticleRepository(), TestComposition.clock)) ++
          (refusing match
            case Refusal.None          => Vector.empty
            case Refusal.AfterResearch => Vector(Refusing()))
        use(
          World(
            sources = SourceService(
              transactor = database.transactor,
              repository = PostgresSourceRepository(),
              site = SourceService.Site(
                clock = TestComposition.clock,
                passages = TestComposition.passages,
                fullText = Body.Length(60000),
                chunk = Body.Length(4000),
                mentions = ArticleMentions.none,
                ids = Ids(TestComposition.clock, Random(67)),
                origin = here
              ),
              referrers = Source.Referrer.Registry(referrers)
            ),
            articles = ArticleService(database.transactor, PostgresArticleRepository())
          )
        )
      }
    }
