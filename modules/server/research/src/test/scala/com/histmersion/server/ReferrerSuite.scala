package com.histmersion
package server

import domain.automation.goals.{GoalRecordService, GoalReferable, GoalService, PostgresGoalRepository}
import domain.automation.subjects.Goal
import domain.catalogue.events.{Event, EventService, GeometryCodec, PostgresEventRepository}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.library.Citekey
import domain.library.citations.{CitationService, PostgresEdgeRepository}
import domain.library.formatting.MarkdownParser
import domain.library.search.PostgresEventSourceFilter
import domain.library.sources.{
  ArticleMentions,
  Body,
  Deletion,
  PostgresSourceFacts,
  PostgresSourceRepository,
  Put,
  Source,
  SourceService
}
import domain.media.assets.AssetRepo
import domain.media.assets.IdentityService
import domain.media.assets.{Asset, AssetService, IdentityStore, Name}
import domain.personal.{
  BookmarkService,
  Personal,
  PostgresBookmarkRepository,
  PostgresReadMarkRepository,
  ReadingService,
  ReadMark,
  Target
}
import domain.research.articles.{
  Article,
  ArticleService,
  FormattingService,
  PostgresArticleRepository,
  ResearchReferrer,
  Slug,
  WritingService
}
import kernel.Words
import kernel.boundary.json.Uuid
import server.views.{ArticleReadable, ArticleReferable, ArticleTitles, PictureReferable}
import util.data.exchange.Carried
import util.database.{Database, Instance, TestDatabase}
import util.identity.{
  Ids,
  Origin,
  OriginService,
  PostgresOriginRepository,
  PostgresRecordRepository,
  RecordService,
  Referable,
  Reference
}

import munit.FunSuite

import java.util.Random

import scala.concurrent.duration.Duration

final class ReferrerSuite extends FunSuite:
  import ReferrerSuite.*

  override val munitTimeout: Duration = Duration(5, "min")

  private def sources(database: Database, origin: Id[Origin]): SourceService =
    SourceService(
      transactor = database.transactor,
      repository = PostgresSourceRepository(),
      site = SourceService.Site(
        clock = TestResearchDefaults.clock,
        passages = TestResearchDefaults.passages,
        fullText = Body.Length(60000),
        chunk = Body.Length(4000),
        mentions = ArticleMentions.none,
        ids = Ids(TestResearchDefaults.clock, Random(41)),
        origin = origin
      ),
      referrers =
        Source.Referrer.Registry(Vector(ResearchReferrer(PostgresArticleRepository(), TestResearchDefaults.clock)))
    )

  private def events(database: Database): EventService =
    EventService(
      database.transactor,
      PostgresEventRepository(
        catalogues = Vector.empty,
        linksKm = EventService.Tolerance.Km(0.0),
        linksYears = EventService.Tolerance.Years(0L),
        nearFindingsLimit = EventService.Limit(0),
        leadsKm = EventService.Tolerance.Km(0.0),
        leadsYears = EventService.Tolerance.Years(0L)
      ),
      PostgresEventSourceFilter(_ => Right(Vector.empty)),
      Vector.empty,
      GeometryCodec(),
      TestResearchDefaults.clock
    )

  private def writing(
      database: Database,
      library: SourceService,
      articles: ArticleService,
      origin: Id[Origin]
  ): WritingService =
    val citations = CitationService(
      transactor = database.transactor,
      repository = PostgresEdgeRepository(),
      site = CitationService.Site(
        sources = library,
        articles = ArticleTitles(articles),
        depth = LibraryStores.settings.graph.depth,
        deepest = LibraryStores.settings.graph.maxDepth
      )
    )
    WritingService(
      WritingService.Site(
        articles = articles,
        sources = library,
        citations = citations,
        formatting = FormattingService(
          FormattingService.Site(articles, library, MarkdownParser.tables, TestResearchDefaults.clock)
        ),
        reasons = Article.Rationale.Chars(500),
        ids = Ids(TestResearchDefaults.clock, Random(53)),
        origin = origin,
        clock = TestResearchDefaults.clock
      )
    )

  private def changed(
      library: SourceService,
      research: WritingService,
      happenings: EventService,
      assets: AssetService,
      goals: GoalRecordService
  )(using
      Granted.LibraryWrite,
      Granted.ResearchWrite,
      Granted.CatalogueWrite,
      Granted.MediaWrite
  ): Map[Reference.Kind, Vector[Either[String, Unit]]] =
    given Creator = manual
    Map(
      Reference.Kind.Goal -> Vector(
        goals.rename(slug = MovedGoal.slug, to = MovedGoalTo.slug).map(_ => ()).left.map(_.toString),
        goals.delete(GoneGoal.slug).map(_ => ()).left.map(_.toString)
      ),
      Reference.Kind.Event -> Vector(
        happenings.rename(from = MovedEvent.id, to = MovedEventTo.id).map(_ => ()).left.map(_.toString),
        happenings.delete(GoneEvent.id).map(_ => ()).left.map(_.toString)
      ),
      Reference.Kind.Article -> Vector(
        research
          .rename(slug = MovedArticle.slug, to = MovedArticleTo.slug, manual)
          .map(_ => ())
          .left
          .map(_.toString),
        research.delete(GoneArticle.slug).map(_ => ()).left.map(_.toString)
      ),
      Reference.Kind.Picture -> Vector(
        assets
          .replaceFigures(
            Asset.Source.lift.carried(Kept.citekey),
            Vector(
              AssetServiceContract.figure(Name("kept.png"), 1),
              AssetServiceContract.figure(Name("renamed.png"), 2)
            ),
            manual
          )
          .map(_ => ())
          .left
          .map(_.toString)
      ),
      Reference.Kind.Source -> Vector(
        library
          .rename(citekey = Moved.citekey, to = MovedTo.citekey, creator = manual)
          .map(_ => ())
          .left
          .map(_.toString),
        library
          .delete(citekey = Gone.citekey, mode = Deletion.Mode.Apply, creator = manual)
          .map(_ => ())
          .left
          .map(_.toString)
      )
    )

  private def shown(listed: Vector[(Target, Referable.State)]): Map[Target.Key, Referable.State] =
    listed.flatMap((target, state) => Target.item(target).map(found => found.key -> state)).toMap

  private def pictured(asset: Asset): Target.Item =
    Target.Item(Reference.Kind.Picture, Target.Key.lift.carried(Uuid.written(asset.uid)), None)

  private def asked: BookmarkService.Asked =
    BookmarkService.Asked(shape = None, words = Words.everything, size = Paging.Size(100))

  test("a deleted or renamed item of every referable kind leaves no bookmark, read mark or article dangling (G102)"):
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
    given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
    TestDatabase.scratch("referrers") { settings =>
      TestDatabase.opened(settings, Instance.Holder("library-referrers")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val here = OriginService(database.transactor, PostgresOriginRepository())
          .here()
          .fold(problems => fail(problems.toString), _.id)
        val library = sources(database, here)
        val articles = ArticleService(database.transactor, PostgresArticleRepository())
        val research = writing(database, library, articles, here)
        val happenings = events(database)
        val assets = AssetService(
          transactor = database.transactor,
          sources = PostgresSourceFacts(PostgresSourceRepository()),
          site = AssetService.Site(TestResearchDefaults.clock, Ids(TestResearchDefaults.clock, Random(59)), here),
          repository = AssetRepo()
        )
        val owners = PersonalOwners
          .of(
            Vector(
              PersonalOwners.Targets
                .owned(Vector(GoalReferable(GoalService(database.transactor, PostgresGoalRepository()))), Vector.empty),
              PersonalOwners.Targets
                .owned(Vector(Event.Referable(happenings, TestResearchDefaults.eventReading)), Vector.empty),
              PersonalOwners.Targets.referable(
                PictureReferable(
                  IdentityService(
                    database.transactor,
                    IdentityStore(),
                    RecordService(database.transactor, PostgresRecordRepository())
                  )
                )
              ),
              PersonalOwners.Targets.owned(Vector(Source.Referable(library)), Vector(Source.Readable(library))),
              PersonalOwners.Targets.owned(Vector(ArticleReferable(articles)), Vector(ArticleReadable(articles)))
            ),
            RecordService(database.transactor, PostgresRecordRepository())
          )
          .fold(problems => fail(problems.toString), identity)
        val bookmarks = BookmarkService(
          transactor = database.transactor,
          repository = PostgresBookmarkRepository(),
          site = BookmarkService.Site(
            clock = TestResearchDefaults.clock,
            ids = Ids(TestResearchDefaults.clock, Random(43)),
            origin = here,
            referables = owners.referables
          )
        )
        val reading = ReadingService(
          transactor = database.transactor,
          repository = PostgresReadMarkRepository(),
          site = ReadingService.Site(
            clock = TestResearchDefaults.clock,
            ids = Ids(TestResearchDefaults.clock, Random(47)),
            origin = here,
            referables = owners.referables,
            readables = owners.readables
          )
        )
        Vector(Kept, Moved, Gone).foreach { sample =>
          library.put(sample.citekey, written(sample.title), manual).fold(problems => fail(problems.toString), _ => ())
        }
        val pictureSource = Asset.Source.lift.carried(Kept.citekey)
        assets
          .addFigures(
            pictureSource,
            Vector(
              AssetServiceContract.figure(Name("kept.png"), 1),
              AssetServiceContract.figure(Name("moved.png"), 2),
              AssetServiceContract.figure(Name("gone.png"), 3)
            ),
            manual
          )
          .fold(problems => fail(problems.toString), _ => ())
        val pictures = assets
          .figures(pictureSource)
          .fold(problems => fail(problems.toString), _.map(asset => asset.figure.name -> pictured(asset)).toMap)
        pictures.values.foreach { item =>
          bookmarks
            .add(Personal.Owner.Local, BookmarkService.Added(target = item, label = None, shown = None), manual)
            .fold(problems => fail(problems.toString), _ => ())
        }
        Vector(MovedArticle, GoneArticle).foreach { sample =>
          research
            .put(sample.slug, article(sample.title), WritingService.Gate.Lenient, manual)
            .fold(problems => fail(problems.toString), _ => ())
        }
        research
          .put(KeptArticle.slug, citing, WritingService.Gate.Lenient, manual)
          .fold(problems => fail(problems.toString), _ => ())
        Vector(Kept.item, Moved.item, Gone.item, KeptArticle.item, MovedArticle.item, GoneArticle.item).foreach {
          item =>
            bookmarks
              .add(Personal.Owner.Local, BookmarkService.Added(target = item, label = None, shown = None), manual)
              .fold(problems => fail(problems.toString), _ => ())
            reading
              .mark(Personal.Owner.Local, ReadingService.Marked(item, ReadMark.Change.Read, None))
              .fold(problems => fail(problems.toString), _ => ())
        }
        val goalRecords = GoalRecordService(
          database.transactor,
          PostgresGoalRepository(),
          Carried.Site(TestResearchDefaults.clock, Ids(TestResearchDefaults.clock, Random(71)), here)
        )
        Vector(KeptGoal, MovedGoal, GoneGoal).foreach { sample =>
          given Creator = manual
          goalRecords.put(sample.slug, GoalServiceContract.asked).fold(problems => fail(problems.toString), _ => ())
          bookmarks
            .add(Personal.Owner.Local, BookmarkService.Added(target = sample.item, label = None, shown = None), manual)
            .fold(problems => fail(problems.toString), _ => ())
        }
        Vector(KeptEvent, MovedEvent, GoneEvent).foreach { sample =>
          given Creator = manual
          given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
          happenings.put(sample.id, happened(sample.label)).fold(problems => fail(problems.toString), _ => ())
          bookmarks
            .add(Personal.Owner.Local, BookmarkService.Added(target = sample.item, label = None, shown = None), manual)
            .fold(problems => fail(problems.toString), _ => ())
        }
        val changes =
          given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
          changed(library, research, happenings, assets, goalRecords)
        assertEquals(changes.keySet, owners.referables.kinds)
        assertEquals(changes.values.flatten.collect { case Left(problem) => problem }.toVector, Vector.empty)
        val kept = articles
          .load(KeptArticle.slug)
          .fold(problems => fail(problems.toString), identity)
          .getOrElse(fail("the citing article is gone"))
        assertEquals(articles.cites(KeptArticle.slug), Right(Vector(Article.Target("zqmoved2002_harbour"))))
        assertEquals(kept.body, Article.Body("## Overview\n\nThe harbour [[zqmoved2002_harbour]].\n"))
        assertEquals(kept.reasons.keySet, Set(Article.Target("zqmoved2002_harbour")))
        val stored = bookmarks
          .list(Personal.Owner.Local, asked)
          .fold(problems => fail(problems.toString), _.flatMap(found => Target.item(found.record.target)))
        val described = owners.referables
          .describe(stored.map(_.reference).toSet)
          .fold(problems => fail(problems.toString), identity)
        assertEquals(stored.size, 15)
        assertEquals(stored.filterNot(found => described.contains(found.reference)), Vector.empty)
        val listed = bookmarks
          .list(Personal.Owner.Local, asked)
          .fold(problems => fail(problems.toString), _.map(found => (found.shown.target, found.shown.state)))
        val marked = reading
          .marks(
            Personal.Owner.Local,
            ReadingService.Asked(kind = None, show = ReadMark.Show.All, size = Paging.Size(100))
          )
          .fold(problems => fail(problems.toString), _.map(found => (found.shown.target, found.shown.state)))
        Vector(shown(listed), shown(marked)).foreach { states =>
          Vector((Kept.key, MovedTo.key, Gone.key), (KeptArticle.key, MovedArticleTo.key, GoneArticle.key)).foreach {
            (kept, movedTo, gone) =>
              assertEquals(states.get(kept), Some(Referable.State.Live))
              assertEquals(states.get(movedTo), Some(Referable.State.Renamed(movedTo)))
              assert(
                states.get(gone).exists {
                  case Referable.State.Deleted(_)                                                        => true
                  case Referable.State.Live | Referable.State.Renamed(_) | Referable.State.MergedInto(_) => false
                },
                states.toString
              )
          }
        }
        val bookmarked = shown(listed)
        Vector(Name("kept.png"), Name("moved.png")).foreach { name =>
          val picture = pictures.getOrElse(name, fail("the picture fixture is missing"))
          assertEquals(bookmarked.get(picture.key), Some(Referable.State.Live))
        }
        val renamed =
          assets.detail(pictureSource, Name("renamed.png")).fold(problems => fail(problems.toString), identity)
        assertEquals(pictured(renamed), pictures.getOrElse(Name("moved.png"), fail("the moved picture is missing")))
        val removed = pictures.getOrElse(Name("gone.png"), fail("the removed picture is missing"))
        assert(
          bookmarked.get(removed.key).exists {
            case Referable.State.Deleted(_)                                                        => true
            case Referable.State.Live | Referable.State.Renamed(_) | Referable.State.MergedInto(_) => false
          },
          bookmarked.toString
        )
        assertEquals(bookmarked.get(KeptGoal.key), Some(Referable.State.Live))
        assertEquals(bookmarked.get(MovedGoalTo.key), Some(Referable.State.Renamed(MovedGoalTo.key)))
        assert(
          bookmarked.get(GoneGoal.key).exists {
            case Referable.State.Deleted(_)                                                        => true
            case Referable.State.Live | Referable.State.Renamed(_) | Referable.State.MergedInto(_) => false
          },
          bookmarked.toString
        )
        assertEquals(bookmarked.get(KeptEvent.key), Some(Referable.State.Live))
        assertEquals(bookmarked.get(MovedEventTo.key), Some(Referable.State.Renamed(MovedEventTo.key)))
        assert(
          bookmarked.get(GoneEvent.key).exists {
            case Referable.State.Deleted(_)                                                        => true
            case Referable.State.Live | Referable.State.Renamed(_) | Referable.State.MergedInto(_) => false
          },
          bookmarked.toString
        )
      }
    }

object ReferrerSuite:
  private def manual: Creator = Creator.Manual(Creator.Part.Unrecorded)

  final private case class Aimed(slug: Goal.Slug, key: Target.Key):
    def item: Target.Item = Target.Item(Reference.Kind.Goal, key, None)

  private def KeptGoal: Aimed = Aimed(Goal.Slug("zqkept-goal"), Target.Key("zqkept-goal"))
  private def MovedGoal: Aimed = Aimed(Goal.Slug("zqmoved-goal"), Target.Key("zqmoved-goal"))
  private def MovedGoalTo: Aimed = Aimed(Goal.Slug("zqmoved-goal-now"), Target.Key("zqmoved-goal-now"))
  private def GoneGoal: Aimed = Aimed(Goal.Slug("zqgone-goal"), Target.Key("zqgone-goal"))

  final private case class Happened(id: Event.Id, key: Target.Key, label: Event.Label):
    def item: Target.Item = Target.Item(Reference.Kind.Event, key, None)

  private def KeptEvent: Happened = Happened(Event.Id("zqkept_siege"), Target.Key("zqkept_siege"), Event.Label("Siege"))

  private def MovedEvent: Happened =
    Happened(Event.Id("zqmoved_flood"), Target.Key("zqmoved_flood"), Event.Label("Flood"))

  private def MovedEventTo: Happened =
    Happened(Event.Id("zqmoved_deluge"), Target.Key("zqmoved_deluge"), Event.Label("Flood"))

  private def GoneEvent: Happened =
    Happened(Event.Id("zqgone_comet"), Target.Key("zqgone_comet"), Event.Label("Comet"))

  private def happened(label: Event.Label): Event.Put = Event.Put(
    label = label,
    kind = Event.Kind("battle"),
    timeSpan = Event.TimeSpan(),
    historicity = Event.Historicity("attested"),
    geometry = None,
    placeId = None,
    parentId = None,
    description = None,
    citekey = None,
    scale = None,
    datings = Vector.empty,
    edges = Vector.empty,
    participants = Vector.empty
  )

  final private case class Sample(citekey: Citekey, key: Target.Key, title: Source.Title):
    def item: Target.Item = Target.Item(Reference.Kind.Source, key, None)

  private def Kept: Sample =
    Sample(Citekey("zqkept2000_walls"), Target.Key("zqkept2000_walls"), Source.Title("The Walls"))

  private def Gone: Sample =
    Sample(Citekey("zqgone2003_report"), Target.Key("zqgone2003_report"), Source.Title("A Lost Report"))

  private def Moved: Sample =
    Sample(Citekey("zqmoved2001_harbour"), Target.Key("zqmoved2001_harbour"), Source.Title("The Harbour"))

  private def MovedTo: Sample =
    Sample(Citekey("zqmoved2002_harbour"), Target.Key("zqmoved2002_harbour"), Source.Title("The Harbour"))

  final private case class Titled(slug: Slug, key: Target.Key, title: Article.Title):
    def item: Target.Item = Target.Item(Reference.Kind.Article, key, None)

  private def KeptArticle: Titled = Titled(Slug("zqkept_walls"), Target.Key("zqkept_walls"), Article.Title("Walls"))

  private def MovedArticle: Titled =
    Titled(Slug("zqmoved_harbour"), Target.Key("zqmoved_harbour"), Article.Title("Harbour"))

  private def MovedArticleTo: Titled =
    Titled(Slug("zqmoved_port"), Target.Key("zqmoved_port"), Article.Title("Harbour"))

  private def GoneArticle: Titled = Titled(Slug("zqgone_report"), Target.Key("zqgone_report"), Article.Title("Report"))

  private def article(title: Article.Title): Article.Put.Asked = Article.Put.Asked(
    title = title,
    kind = Article.Kind.Word("concept"),
    body = Article.Body("## Overview\n\nA reading.\n"),
    summary = None,
    tags = Vector.empty,
    regions = Vector.empty,
    start = None,
    end = None,
    filter = None,
    reasons = Vector.empty
  )

  private def citing: Article.Put.Asked = Article.Put.Asked(
    title = KeptArticle.title,
    kind = Article.Kind.Word("concept"),
    body = Article.Body("## Overview\n\nThe harbour [[zqmoved2001_harbour]].\n"),
    summary = None,
    tags = Vector.empty,
    regions = Vector.empty,
    start = None,
    end = None,
    filter = None,
    reasons = Vector(
      Article.Put.Reason(Article.Put.Reason.Name("zqmoved2001_harbour"), Article.Rationale("The harbour.")),
      Article.Put.Reason(Article.Put.Reason.Name("zqgone2003_report"), Article.Rationale("The lost report."))
    )
  )

  private def written(title: Source.Title): Put = Put(
    title = title,
    authors = Vector.empty,
    doi = None,
    year = None,
    venue = None,
    status = None,
    topics = Vector.empty,
    regions = Vector.empty,
    tags = Vector.empty,
    period = None,
    summary = None,
    body = None,
    notes = None,
    citedBy = None,
    influential = None,
    provenance = None,
    calibre = None,
    findings = Vector.empty,
    edges = Vector.empty
  )
