package com.histmersion
package server

import api.library.Citekey as WireCitekey
import api.library.sources.Put as WireSourcePut
import api.research.articles.Article as WireArticle
import api.research.articles.Slug as WireSlug
import api.research.exchange.Payload
import config.data.MergeConfig
import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryState, WritingControllers}
import domain.library.citations.{Articles, CitationService, Cited, PostgresEdgeRepository}
import domain.library.formatting.MarkdownParser
import domain.library.sources.{PostgresSourceRepository, Samples, Source, SourceService}
import domain.library.stored.exchange.SourceLine
import domain.research.articles.{
  Article,
  ArticleExchange,
  ArticlePlan,
  ArticleService,
  FormattingService,
  PatchControllers,
  PostgresArticleExchange,
  PostgresArticleRepository,
  PutControllers,
  ResearchReferrer,
  ResearchState,
  Slug,
  TextMerge,
  WritingService
}
import domain.research.data.{ResearchExchange, ResearchProtocol}
import domain.research.stored.ResearchLine
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import util.data.exchange.{
  Bundle,
  BundleEncoding,
  BundlePlan,
  Carried,
  Diff3,
  Entry,
  Kind,
  ManifestEncoding,
  MergeEncoding,
  MergePlanner,
  MergeRule,
  PlanMerge,
  PlanQuestions,
  PlanRelabels,
  Resolution
}
import util.data.registry.Registry
import util.database.{DatabaseProblem, Instance, Schema, SharedMemory, SharedState, SharedTransactor, TestDatabase}
import util.identity.{Alias, IdentityExchange, Ids, Origin, PostgresIdentityExchange, Record}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.{Random, UUID}
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.GZIPInputStream

final class ResearchContributionSuite extends FunSuite:
  private enum Twin(val label: String):
    case Memory extends Twin("memory")
    case Postgres extends Twin("postgres")

  final private case class World(
      articles: ArticleService,
      exchange: ArticleExchange,
      sources: SourceService,
      identities: IdentityExchange,
      transaction: SharedTransactor,
      carried: ResearchExchange,
      citations: CitationService,
      planning: Option[SharedState[Unit]]
  ):
    def writer(site: Carried.Site): WritingService = WritingService(
      WritingService.Site(
        articles,
        sources,
        citations,
        FormattingService(FormattingService.Site(articles, sources, MarkdownParser.tables, site.clock)),
        Article.Rationale.Chars(500),
        site.ids,
        site.origin,
        site.clock
      )
    )

  private val codec = BundleEncoding.withManifests(ManifestEncoding())
  private val clock = Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC)
  private val ids = Ids(clock, Random(83))
  private val creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))
  private def at: Article.Time = Article.Time.of(clock)
  private def article: Article = Article(
    slug = Slug("walls"),
    uid = ids.next[Record](),
    title = Article.Title("Walls 𐎀"),
    kind = Article.Kind.Concept,
    body = Article.Body("Old [[alpha1990_walls]].\n"),
    summary = Some(Article.Summary("A summary")),
    tags = Vector(Article.Tag("walls")),
    regions = Vector(Article.Region("north")),
    period = None,
    filter = None,
    reasons = Map.empty,
    creator = creator,
    origin = TestComposition.origin,
    created = Some(at),
    updated = at
  )

  private def withWorld[A](
      twin: Twin,
      site: Carried.Site = Carried.Site(clock, ids, TestComposition.origin),
      name: String = "m8_research_contribution"
  )(
      use: World^ => A
  ): A =
    val sourceSite =
      Samples.site.modify(_.clock).setTo(site.clock).modify(_.ids).setTo(site.ids).modify(_.origin).setTo(site.origin)
    def citationSite(sources: SourceService): CitationService.Site =
      CitationService.Site(sources, Articles.none, depth = Cited.Graph.Depth(1), deepest = Cited.Graph.Depth(3))
    twin match
      case Twin.Memory =>
        val memory = SharedMemory()
        val state = memory.cell(ResearchState.empty)
        val articles = ArticleService.InMemory(state, Some(site))
        val exchange = ArticleExchange.InMemory(state)
        val library = memory.cell(LibraryState.empty)
        val sources = SourceService.InMemory(
          library,
          sourceSite,
          Source.Referrer.Holding(Vector(ResearchReferrer.InMemory(state, site.clock, Some(site))))
        )
        val identities = IdentityExchange.InMemory(memory.cell(IdentityExchange.State.empty))
        use(
          World(
            articles,
            exchange,
            sources,
            identities,
            memory,
            ResearchExchange(exchange, memory, codec, Bundle.Chunk(2)),
            CitationService.InMemory(library, citationSite(sources)),
            Some(memory.cell(()))
          )
        )
      case Twin.Postgres =>
        TestDatabase.scratch(name, collation = TestDatabase.Collation.Linguistic) { settings =>
          TestDatabase.opened(settings, Instance.Holder("research-contribution")) { database =>
            val _ = database.migrate().fold(problems => fail(problems.toString), identity)
            val repository = PostgresArticleRepository()
            val articles = ArticleService(database.transactor, repository)
            val exchange = ArticleExchange(database.transactor, PostgresArticleExchange())
            val sources = SourceService(
              database.transactor,
              PostgresSourceRepository(),
              sourceSite,
              Source.Referrer.Registry(Vector(ResearchReferrer(repository, site.clock)))
            )
            use(
              World(
                articles,
                exchange,
                sources,
                IdentityExchange(database.transactor, PostgresIdentityExchange()),
                database.transactor,
                BundleWiring.research(database.transactor, database.transactor, Bundle.Chunk(2)),
                CitationService(database.transactor, PostgresEdgeRepository(), citationSite(sources)),
                None
              )
            )
          }
        }

  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)

  test("article folds keep local identity and fields while joining normalized tags and regions"):
    val local = article
      .modify(_.tags)
      .setTo(Vector(Article.Tag("Late-Bronze")))
      .modify(_.regions)
      .setTo(Vector(Article.Region("Güterbock")))
    val incoming = article
      .modify(_.summary)
      .setTo(Some(Article.Summary("Incoming")))
      .modify(_.tags)
      .setTo(Vector(Article.Tag("late_bronze"), Article.Tag("trade")))
      .modify(_.regions)
      .setTo(Vector(Article.Region("Guterbock"), Article.Region("east")))
    val folded = ArticlePlan.Fold(local = local, incoming = incoming, Article.Body("Merged")).result
    assertEquals(folded.uid, local.uid)
    assertEquals(folded.origin, local.origin)
    assertEquals(folded.creator, local.creator)
    assertEquals(folded.summary, local.summary)
    assertEquals(folded.tags, Vector(Article.Tag("Late-Bronze"), Article.Tag("trade")))
    assertEquals(folded.regions, Vector(Article.Region("Güterbock"), Article.Region("east")))
    assertEquals(
      ArticlePlan
        .Fold(local = local.modify(_.summary).setTo(None), incoming = incoming, Article.Body("Merged"))
        .result
        .summary,
      incoming.summary
    )

  test("source relabels apply simultaneously while preserving link suffixes and figure syntax"):
    val body = Article.Body("[[alpha1990_walls#Gate|walls]], [[beta2000_work]], ![[alpha1990_walls]]")
    assertEquals(
      ArticlePlan
        .Retarget(
          body,
          Map(
            Citekey("alpha1990_walls") -> Citekey("beta2000_work"),
            Citekey("beta2000_work") -> Citekey("alpha1990_walls")
          )
        )
        .result,
      Article.Body("[[beta2000_work#Gate|walls]], [[alpha1990_walls]], ![[alpha1990_walls]]")
    )
  test("retained metadata distinguishes the version-of clock from the replacement clock"):
    val first = article
    val earlier = Article.Time.of(Clock.fixed(clock.instant().minusSeconds(1L), ZoneOffset.UTC))
    val saved = ArticleExchange.Version(
      Carried.Mark(ids.next[Record](), first.origin, Bundle.Time.lift.carried(at), creator),
      first.uid,
      Article.Version.Saved(
        Article.Version.Id(1L),
        Article.Version(first.slug, first.body, None, updated = earlier, creator = creator, replaced = at)
      )
    )
    assertEquals(saved.checked, Right(()))
    assert(saved.modify(_.mark.updated).setTo(Bundle.Time.lift.carried(earlier)).checked.isLeft)
    assert(saved.modify(_.mark.creator).setTo(Creator.unrecorded).checked.isLeft)

  private def rows(world: World^, entry: Entry.Name, scope: Bundle.Scope = Bundle.Scope(None)): Vector[Bundle.Row] =
    val output = Vector.newBuilder[Bundle.Row]
    var cursor = Option.empty[Bundle.Cursor]
    var ended = false
    while !ended do
      val page = accepted(world.carried.page(entry, scope, cursor, Bundle.PageSize(1)))
      output ++= page.rows
      cursor = page.next
      ended = cursor.isEmpty
    output.result()

  private def archive(bytes: Vector[Byte]): Map[String, Vector[Json]] =
    val input = GZIPInputStream(ByteArrayInputStream(bytes.toArray))
    try
      val found = Map.newBuilder[String, Vector[Json]]
      var ended = false
      while !ended do
        val header = input.readNBytes(512)
        assertEquals(header.length, 512)
        if header.forall(_ == 0.toByte) then ended = true
        else
          val name = String(header.take(100).takeWhile(_ != 0.toByte), UTF_8)
          val size = Integer.parseInt(String(header.slice(124, 136).takeWhile(_ != 0.toByte), UTF_8).trim, 8)
          assert(size >= 0 && size <= 1048576)
          val content = input.readNBytes(size)
          assertEquals(content.length, size)
          if name.endsWith(".ndjson") then
            found += name -> String(content, UTF_8).linesIterator.map(DataOracle.json).toVector
          val padding = (512 - size % 512) % 512
          assertEquals(input.readNBytes(padding).length, padding)
      found.result()
    finally input.close()

  private def projection(json: Json, names: Map[String, String]): String =
    OracleAnswer(names).of(200, writeToString(json)).replaceAll("[0-9a-f]{64}", "DIGEST")

  private def carried(world: World^): Vector[PlanMerge.Entry] = world.carried.entries.flatMap(entry =>
    rows(world, entry.name).map(row =>
      PlanMerge.Entry(entry.name, accepted(codec.stamped(entry, row.payload, Bundle.File.Lines(1))))
    )
  )

  private def request(work: World^): MergePlanner.Request = MergePlanner.Request(
    Bundle.Manifest(
      Bundle.Format.current,
      Bundle.Version.current,
      Schema.Version("116"),
      Id.of[Bundle](UUID(0L, 77L)),
      Bundle.Instance(Id.of[Origin](UUID(0L, 88L)), Some(Origin.Label("work"))),
      since = None,
      asOf = None,
      Vector.empty,
      Bundle.Blobs(Bundle.Blobs.Count(0), Bundle.Bytes(0L)),
      Bundle.Reference(
        places = Bundle.Reference.Count(0),
        placesDigest = None,
        periods = Bundle.Reference.Count(0),
        periodsDigest = None
      )
    ),
    carried(work),
    Vector.empty,
    None,
    MergeConfig
      .read(
        ConfigFactory
          .parseResources("reference.conf")
          .getConfig("histmersion.merge")
          .resolve()
          .atPath("histmersion.merge")
      )
      .fold(error => fail(error.toString), identity)
  )

  private def planner(home: World^): MergePlanner^ =
    val registry = Registry.from(Vector(ResearchProtocol.contribution)).fold(error => fail(error.toString), identity)
    val identities = home.identities
    val foundation = new MergeRule.Set.Foundation:
      def detached: Either[Problems, MergeRule.Set.Base] = identities
        .snapshot(None)
        .map(state =>
          MergeRule.Set.Base(
            Bundle.Instance(TestComposition.origin, Some(Origin.Label("home"))),
            state.redirects.map(row => row.retired -> row.current).toMap,
            Map.empty,
            state.tombstones.map(_.record).toSet,
            Set.empty,
            Map.empty,
            Vector.empty
          )
        )
    val snapshots = accepted(MergeRule.Set.of(registry, Vector(home.carried), foundation))
    home.planning match
      case Some(state) => MergePlanner.InMemory(state, snapshots)
      case None        => MergePlanner(home.transaction, snapshots)

  private def readGrant: Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
  private def plannedArticle(result: MergePlanner.Result): ResearchLine.Article =
    readFromString[ResearchLine.Article](result.rows.find(_.line.kind == Kind.Article).get.line.payload.shown)

  Twin.values.foreach { twin =>
    test(s"${twin.label}: taking a concurrent article preserves its renamed slug under the same UID"):
      given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
      withWorld(twin) { home =>
        withWorld(Twin.Memory) { work =>
          val local = article.modify(_.body).setTo(Article.Body("local"))
          val incoming =
            local.modify(_.slug).setTo(Slug("renamed-walls")).modify(_.body).setTo(Article.Body("incoming"))
          accepted(home.exchange.stored(local, None))
          accepted(work.exchange.stored(incoming, None))
          val service = planner(home)
          val asked = request(work)
          val issue = accepted(service.plan(asked)(using readGrant)).issues.issues.head.issue
          val before = carried(home) -> carried(work)
          val answered = asked
            .modify(_.answers)
            .setTo(
              Vector(
                PlanQuestions.Answer(issue.id, PlanQuestions.Choice(PlanQuestions.Alternative.KeepRight, None), None)
              )
            )
          val result = accepted(service.plan(answered)(using readGrant))
          assertEquals(plannedArticle(result).uid, local.uid)
          assertEquals(plannedArticle(result).slug, incoming.slug)
          assertEquals(plannedArticle(result).body, incoming.body)
          assertEquals(result.rows.head.decision, BundlePlan.Decision.FastForward)
          assertEquals(carried(home) -> carried(work), before)
        }
      }

    test(s"${twin.label}: native planning merges retained history and previews its effects without writes"):
      given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
      withWorld(twin) { home =>
        withWorld(Twin.Memory) { work =>
          val base = article.modify(_.body).setTo(Article.Body("a\nb\nc"))
          val incomingBase = article.modify(_.body).setTo(base.body)
          val _ = accepted(home.articles.written(Article.Written(base, Set.empty), creator))
          val _ = accepted(work.articles.written(Article.Written(incomingBase, Set.empty), creator))
          val local = base
            .modify(_.body)
            .setTo(Article.Body("A\nb\nc"))
            .modify(_.updated)
            .setTo(Article.Time.of(Clock.fixed(clock.instant().plusSeconds(1L), ZoneOffset.UTC)))
          val incoming =
            incomingBase.modify(_.body).setTo(Article.Body("a\nb\nC")).modify(_.updated).setTo(local.updated)
          val _ = accepted(home.articles.written(Article.Written(local, Set.empty), creator))
          val _ = accepted(work.articles.written(Article.Written(incoming, Set.empty), creator))
          val before = carried(home) -> carried(work)
          val service = planner(home)
          val asked = request(work)
          val result = accepted(service.plan(asked)(using readGrant))
          assertEquals(result.problems, Vector.empty)
          assertEquals(result.issues.issues, Vector.empty)
          assertEquals(plannedArticle(result).uid, local.uid)
          assertEquals(plannedArticle(result).body, Article.Body("A\nb\nC"))
          assert(result.merge.folds.exists(fold => fold.from == incoming.uid && fold.to == local.uid))
          assertEquals(result.merge.effects.snapshots, Set(local.uid))
          assertEquals(result.merge.effects.versions.map(_.body), Vector(Diff3.Text.lift.carried(incoming.body)))
          assertEquals(result.merge.effects.reviews, Vector(PlanRelabels.Label.lift.carried(local.slug)))
          assertEquals(result.merge.effects.tally.count(_ == PlanMerge.Count.ArticlesThreeWay), 1)
          assertEquals(accepted(service.plan(asked)(using readGrant)).hash, result.hash)
          assertEquals(carried(home) -> carried(work), before)
          val refused: Either[Problems, Unit] = Left(NonEmptyVector.one(DatabaseProblem.Quiescing))
          val aborted = home.transaction.atomically {
            for
              _ <- home.exchange.stored(local.modify(_.body).setTo(Article.Body("staged")), Some(local.updated))
              staged <- service.plan(asked)(using readGrant)
              _ = assert(staged.issues.issues.nonEmpty)
              _ <- refused
            yield ()
          }
          assertEquals(aborted, refused)
          assertEquals(carried(home), before._1)
          accepted(
            work.exchange.stored(incoming.modify(_.body).setTo(Article.Body("other\nb\nc")), Some(incoming.updated))
          )
          val conflictingBefore = carried(home) -> carried(work)
          val conflict = accepted(service.plan(request(work))(using readGrant))
          assertEquals(conflict.issues.issues.head.issue.kind, PlanQuestions.Kind.ArticleDiverged)
          assertEquals(
            conflict.issues.issues.head.issue.detail.flatMap(_.text).flatMap(_.base),
            Some(Diff3.Text.lift.carried(base.body))
          )
          assertEquals(carried(home) -> carried(work), conflictingBefore)
        }
      }

    test(s"${twin.label}: native article questions preserve the comparison and accept both or file answers"):
      given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
      withWorld(twin) { home =>
        withWorld(Twin.Memory) { work =>
          val local = article.modify(_.body).setTo(Article.Body("local"))
          val incoming = article.modify(_.body).setTo(Article.Body("incoming"))
          accepted(home.exchange.stored(local, None))
          accepted(work.exchange.stored(incoming, None))
          val service = planner(home)
          val asked = request(work)
          val open = accepted(service.plan(asked)(using readGrant))
          val issue = open.issues.issues.head.issue
          assertEquals(issue.kind, PlanQuestions.Kind.ArticleDiverged)
          assertEquals(issue.detail.flatMap(_.text).map(_.base), Some(None))
          assertEquals(issue.detail.flatMap(_.text).map(_.left), Some(Diff3.Text("local")))
          assertEquals(issue.detail.flatMap(_.text).map(_.right), Some(Diff3.Text("incoming")))
          val both = accepted(
            service.plan(
              asked
                .modify(_.answers)
                .setTo(
                  Vector(
                    PlanQuestions.Answer(issue.id, PlanQuestions.Choice(PlanQuestions.Alternative.Both, None), None)
                  )
                )
            )(using readGrant)
          )
          assertEquals(plannedArticle(both).slug, Slug("walls-work"))
          assertEquals(plannedArticle(both).uid, incoming.uid)
          assertEquals(both.rows.head.decision, BundlePlan.Decision.Insert)
          assertEquals(both.merge.effects.copies, Vector.empty)
          val file = asked
            .modify(_.answers)
            .setTo(
              Vector(
                PlanQuestions.Answer(
                  issue.id,
                  PlanQuestions.Choice(PlanQuestions.Alternative.File, Some(PlanRelabels.Label("answer.md"))),
                  Some(Diff3.Text("resolved"))
                )
              )
            )
          val resolved = accepted(service.plan(file)(using readGrant))
          assertEquals(plannedArticle(resolved).body, Article.Body("resolved"))
          assertEquals(plannedArticle(resolved).uid, local.uid)
          assertEquals(resolved.merge.effects.snapshots, Set(local.uid))
          assertEquals(resolved.merge.effects.versions.map(_.body), Vector(Diff3.Text("incoming")))
          assertEquals(resolved.merge.effects.tally.count(_ == PlanMerge.Count.ArticlesFromFile), 1)
          assertEquals(accepted(home.exchange.snapshot).articles.head.body, local.body)
          assertEquals(accepted(work.exchange.snapshot).articles.head.body, incoming.body)
        }
      }

    test(s"${twin.label}: both of a concurrent article creates a detached copy with a repeatable UID"):
      given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
      withWorld(twin) { home =>
        withWorld(Twin.Memory) { work =>
          val local = article.modify(_.body).setTo(Article.Body("local"))
          val incoming = local.modify(_.body).setTo(Article.Body("incoming"))
          accepted(home.exchange.stored(local, None))
          accepted(work.exchange.stored(incoming, None))
          val service = planner(home)
          val asked = request(work)
          val issue = accepted(service.plan(asked)(using readGrant)).issues.issues.head.issue
          assertEquals(issue.kind, PlanQuestions.Kind.ChangedBothSides)
          val answered = asked
            .modify(_.answers)
            .setTo(
              Vector(PlanQuestions.Answer(issue.id, PlanQuestions.Choice(PlanQuestions.Alternative.Both, None), None))
            )
          val first = accepted(service.plan(answered)(using readGrant))
          val second = accepted(service.plan(answered)(using readGrant))
          assertEquals(first.rows.head.decision, BundlePlan.Decision.Kept)
          assertEquals(first.merge.effects.copies.size, 1)
          assertEquals(first.merge.effects.copies, second.merge.effects.copies)
          val copy = readFromString[ResearchLine.Article](first.merge.effects.copies.head.payload.shown)
          assertEquals(copy.slug, Slug("walls-work"))
          assert(copy.uid != local.uid)
          assertEquals(copy.body, incoming.body)
          assertEquals(first.merge.folds, Vector.empty)
        }
      }

    test(s"${twin.label}: tied clocks and reverse insertion retain total record and alias pagination order"):
      given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
      withWorld(twin) { world =>
        val first = article.modify(_.uid).setTo(Id.of[Record](UUID.fromString("00000000-0000-0000-0000-000000000001")))
        val second = article
          .modify(_.slug)
          .setTo(Slug("second"))
          .modify(_.uid)
          .setTo(Id.of[Record](UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff")))
        accepted(world.exchange.stored(second, None))
        accepted(world.exchange.stored(first, None))
        assertEquals(
          world.exchange.stored(first.modify(_.uid).setTo(ids.next[Record]()), None).left.map(_.toVector),
          Left(Vector(Article.Problem.Taken(first.slug)))
        )
        val aliases = Vector(Slug("a"), Slug("a-a"), Slug("a.a"), Slug("a_a"), Slug("z"))
        aliases.reverse.foreach(alias => accepted(world.exchange.aliased(ArticleExchange.Alias(alias, first.uid, at))))
        assertEquals(rows(world, Kind.Article.entry).map(_.cursor.shown), Vector(first.uid.shown, second.uid.shown))
        assertEquals(
          rows(world, Entry.Name("entities/article-aliases.ndjson")).map(_.cursor.shown),
          aliases.map(_.shown)
        )
      }

    test(s"${twin.label}: retained owner history supplies clean and conflicting three-way decisions"):
      given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
      withWorld(twin) { world =>
        val base = article.modify(_.body).setTo(Article.Body("a\nb\nc"))
        val _ = accepted(world.articles.written(Article.Written(base, Set.empty), creator))
        val local = base
          .modify(_.body)
          .setTo(Article.Body("A\nb\nc"))
          .modify(_.updated)
          .setTo(Article.Time.of(Clock.fixed(clock.instant().plusSeconds(1L), ZoneOffset.UTC)))
        val _ = accepted(world.articles.written(Article.Written(local, Set.empty), creator))
        val incoming = article.modify(_.slug).setTo(Slug("remote-walls")).modify(_.body).setTo(Article.Body("a\nb\nC"))
        accepted(world.exchange.stored(incoming, None))
        val kept = accepted(world.exchange.snapshot).versions.find(_.articleUid == local.uid).get
        accepted(
          world.exchange.retained(
            kept
              .modify(_.articleUid)
              .setTo(incoming.uid)
              .modify(_.mark.uid)
              .setTo(ids.next[Record]())
          )
        )
        def text(body: Article.Body): ArticlePlan.Text =
          ArticlePlan.Text(body, codec.sha256(codec.bytes(Bundle.Payload.lift.carried(body))))
        def decide: ArticlePlan.Outcome =
          val snapshot = accepted(world.exchange.snapshot)
          val histories = snapshot.versions
            .filter(_.articleUid == local.uid)
            .map(value =>
              ArticlePlan.Version(value.mark.uid, value.saved.version.replaced, text(value.saved.version.body))
            )
          val offered = snapshot.versions
            .filter(_.articleUid == incoming.uid)
            .map(value => text(value.saved.version.body).digest)
            .toSet
          val current = snapshot.articles.find(_.uid == incoming.uid).get
          ArticlePlan(local = text(local.body), incoming = text(current.body), histories, offered).outcome
        assertEquals(decide, ArticlePlan.Outcome.Merged(Article.Body("A\nb\nC"), text(base.body).digest))
        val conflicting = incoming.modify(_.body).setTo(Article.Body("other\nb\nc"))
        accepted(world.exchange.stored(conflicting, Some(incoming.updated)))
        assertEquals(
          decide,
          ArticlePlan.Outcome.Conflict(
            text(base.body).digest,
            TextMerge(base = base.body, left = local.body, right = conflicting.body).result
          )
        )
      }

    test(s"${twin.label}: shared research history reproduces exports and both recorded plan rounds"):
      given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val requests = DataReplay.requests("ResearchOracleSuite")
      val moment = AtomicReference(Instant.parse("2026-01-02T03:04:05Z"))
      val replayClock = new Clock:
        def instant(): Instant = moment.get()
        def getZone(): ZoneId = ZoneOffset.UTC
        override def withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
      val offered = AtomicReference(Option.empty[UUID])
      val fallback = Ids(replayClock, Random(89))
      val replayIds = new IdSource:
        def next[E](): Id[E] = offered.getAndSet(None).fold(fallback.next[E]())(Id.of[E])
      val firstSource =
        DataOracle.field(DataOracle.json(String(DataReplay.expected(requests(0)).body.toArray, UTF_8)), "source")
      val origin = Id.of[Origin](UUID.fromString(DataOracle.text(firstSource, "origin")))
      val site = Carried.Site(replayClock, replayIds, origin)
      withWorld(twin, site) { world =>
        val author = Creator.Unattributed(Creator.Surface.Rest)
        def execute(index: Int, target: World^, writingSite: Carried.Site): Unit =
          val writing = target.writer(writingSite)
          val request = requests(index)
          val body = String(request.input.toArray, UTF_8)
          val expected = DataOracle.json(String(DataReplay.expected(request).body.toArray, UTF_8))
          if request.path.startsWith("/api/sources/") then
            val row = DataOracle.field(expected, "source")
            moment.set(TestComposition.clock.instant())
            offered.set(Some(UUID.fromString(DataOracle.text(row, "uid"))))
            val key = readFromString[WireCitekey](
              writeToString(Json.fromString(request.path.stripPrefix("/api/sources/")))
            )
            val put = accepted(WritingControllers.domain(readFromString[WireSourcePut](body)))
            val _ = accepted(
              target.sources
                .put(Citekey.lift.parsed(key).fold(problem => fail(problem.toString), identity), put, author)
            )
          else
            val name = request.path.stripPrefix("/api/articles/").takeWhile(_ != '/')
            val slug = Slug
              .parsed(
                Slug.Asked.lift
                  .carried(readFromString[WireSlug](writeToString(Json.fromString(name))))
              )
              .fold(problem => fail(problem.toString), identity)
            if request.path.endsWith("/rename") then
              val to = DataOracle.text(DataOracle.json(body), "to")
              val target = Slug
                .parsed(
                  Slug.Asked.lift
                    .carried(readFromString[WireSlug](writeToString(Json.fromString(to))))
                )
                .fold(problem => fail(problem.toString), identity)
              val _ = moment.updateAndGet(_.plusSeconds(1L))
              val _ = accepted(writing.rename(slug = slug, to = target, author))
            else
              val row = DataOracle.field(expected, "article")
              moment.set(Instant.parse(DataOracle.text(row, "updatedAt")))
              if request.method == "PUT" then
                offered.set(Some(UUID.fromString(DataOracle.text(row, "uid"))))
                val asked = accepted(PutControllers.domain(readFromString[WireArticle.Put](body)))
                val _ = accepted(writing.put(slug, asked, WritingService.Gate.Lenient, author))
              else if request.method == "PATCH" then
                val asked = accepted(PatchControllers.domain(readFromString[WireArticle.Patch](body)))
                val _ = accepted(writing.patch(slug, asked, WritingService.Gate.Lenient, author))
              else fail(s"unhandled research input: ${request.method} ${request.path}")
        def compare(index: Int, scope: Bundle.Scope, section: Option[String]): Unit =
          val expected = archive(DataReplay.expected(requests(index)).body)
          val snapshot = accepted(world.exchange.snapshot)
          val names = snapshot.articles.map(value => value.uid.shown -> s"article:${value.slug.shown}").toMap ++
            (snapshot.articles.map(_.origin.shown) ++ snapshot.versions.map(_.mark.origin.shown))
              .map(_ -> "instance:lib")
          val expectedNames = names ++ expected(Kind.Article.entry.shown)
            .map(value =>
              DataOracle.text(value, "uid") ->
                s"article:${DataOracle.text(value, "slug")}"
            )
            .toMap ++
            expected(Kind.Article.entry.shown).map(value => DataOracle.text(value, "origin") -> "instance:lib") ++
            expected(Kind.ArticleVersion.entry.shown).map(value => DataOracle.text(value, "origin") -> "instance:lib")
          world.carried.entries.filterNot(_.name == ResearchProtocol.reviews).foreach { entry =>
            val actual = rows(world, entry.name, scope)
              .map(row => DataOracle.json(accepted(codec.stamped(entry, row.payload, Bundle.File.Lines(1))).shown))
            assertEquals(
              actual.map(projection(_, names)),
              expected(entry.name.shown).map(projection(_, expectedNames)),
              entry.name.shown
            )
            section.foreach { heading =>
              val golden = ResearchOracle
                .blocks("exchange")
                .dropWhile(_.heading != heading)
                .drop(1)
                .takeWhile(!_.heading.startsWith("# "))
                .find(_.heading.startsWith(s"== ${entry.name.shown}"))
                .getOrElse(fail(s"missing golden ${entry.name.shown}"))
              val wanted = golden.body.linesIterator.filter(_.startsWith("{")).map(DataOracle.json).toVector
              assertEquals(actual.map(projection(_, names)), wanted.map(projection(_, Map.empty)), heading)
            }
          }
        (0 to 7).foreach(index => execute(index, world, site))
        compare(8, Bundle.Scope(None), None)
        val cutoff = accepted(world.carried.metadata(Bundle.Scope(None))).asOf.get
        val shared = accepted(world.exchange.snapshot)
        withWorld(twin, site, "m8_research_plan_home") { home =>
          (0 to 4).foreach(index => execute(index, home, site))
          shared.articles.foreach(row => accepted(home.exchange.stored(row, None)))
          shared.versions.foreach(row => accepted(home.exchange.retained(row)))
          shared.aliases.foreach(row => accepted(home.exchange.aliased(row)))
          accepted(ArticleExchange.Derivation(home.exchange, home.sources, home.transaction).rebuilt)
          val model = MergeOracleFixture()
          def frame(target: World^): model.Frame =
            val sources = accepted(target.sources.citekeys).map(key => accepted(target.sources.get(key)))
            val bodies = sources
              .flatMap(source => accepted(target.sources.scan(source.citekey)))
              .map(body => codec.sha256(body.shown.getBytes(UTF_8).toVector) -> Diff3.Text.lift.carried(body))
              .toMap
            val records = carried(target)
            val history = accepted(target.exchange.snapshot).versions.groupMap(_.articleUid)(value =>
              ArticlePlan.Version(
                value.mark.uid,
                value.saved.version.updated,
                ArticlePlan.Text(
                  value.saved.version.body,
                  codec.sha256(value.saved.version.body.shown.getBytes(UTF_8).toVector)
                )
              )
            )
            model.Frame(
              sources = sources.map(source =>
                SourceLine.of(
                  source,
                  accepted(target.sources.scan(source.citekey)).map(body =>
                    codec.sha256(body.shown.getBytes(UTF_8).toVector)
                  ),
                  None,
                  None,
                  Vector.empty
                )
              ),
              articles = records
                .filter(_.name == Kind.Article.entry)
                .map(row => readFromString[ResearchLine.Article](row.payload.shown)),
              versions = records
                .filter(_.name == Kind.ArticleVersion.entry)
                .map(row => readFromString[ResearchLine.Version](row.payload.shown)),
              articleAliases = records
                .filter(_.name == Entry.Name("entities/article-aliases.ndjson"))
                .map(row => readFromString[ResearchLine.Alias](row.payload.shown)),
              bodies = bodies,
              history = history
            )
          val initial = frame(home)
          val ancestry = model
            .input(model.request(initial), incoming = initial, here = initial, Map.empty)
            .runs
            .foreign
            .map(line =>
              line.foreign -> MergePlanner.LedgerEntry(line.uid, BundlePlan.Ledger(line.foreignRev, Some(line.rev)))
            )
            .toMap
          Vector(11, 14, 15, 17).foreach(index => execute(index, world, site))
          compare(19, Bundle.Scope(None), Some("# lib, whole"))
          compare(20, Bundle.Scope(Some(cutoff)), Some("# lib, since the shared history"))
          val homeRecord =
            DataOracle.field(DataOracle.json(String(DataReplay.expected(requests(24)).body.toArray, UTF_8)), "into")
          val homeOrigin = Id.of[Origin](UUID.fromString(DataOracle.text(homeRecord, "id")))
          val homeSite = site.modify(_.origin).setTo(homeOrigin)
          Vector(12, 13, 16, 18).foreach(index => execute(index, home, homeSite))
          val incoming = frame(world)
          val local = frame(home)
          val asked = model
            .request(incoming)
            .modify(_.manifest.schemaVersion)
            .setTo(Schema.Version("116"))
            .modify(_.manifest.instance)
            .setTo(Bundle.Instance(origin, None))
            .modify(_.manifest.asOf)
            .setTo(accepted(world.carried.metadata(Bundle.Scope(None))).asOf)
          val input =
            model
              .input(asked, incoming = incoming, here = local, ancestry)
              .modify(_.here)
              .setTo(Bundle.Instance(homeOrigin, None))
          val before = accepted(world.exchange.snapshot) -> accepted(home.exchange.snapshot)
          val first = accepted(MergePlanner.decide(input, Vector.empty, None))
          val originalPlan = DataOracle.json(String(DataReplay.expected(requests(24)).body.toArray, UTF_8))
          assertEquals(
            first.issues.issues.map(_.issue.id.shown),
            DataOracle.array(originalPlan, "issues").map(DataOracle.text(_, "id"))
          )
          val answers = first.issues.issues
            .filter(_.decision.isEmpty)
            .map(value =>
              PlanQuestions
                .Answer(value.issue.id, PlanQuestions.Choice(PlanQuestions.Alternative.KeepRight, None), None)
            )
          val second = accepted(MergePlanner.decide(input, answers, None))
          val names = (incoming.sources ++ local.sources)
            .map(source => source.uid.shown -> s"source:${source.citekey.shown}")
            .toMap ++
            (incoming.articles ++ local.articles)
              .map(article => article.uid.shown -> s"article:${article.slug.shown}")
              .toMap ++
            Map(origin.shown -> "instance:lib", homeOrigin.shown -> "instance:home")
          Vector(
            ("# home merges lib: the first plan", first, Vector.empty[PlanQuestions.Answer]),
            ("# home merges lib: the plan, every issue answered", second, answers)
          ).foreach { (heading, planned, resolved) =>
            val golden = ResearchOracle.blocks("exchange").find(_.heading == heading).getOrElse(fail(heading)).body
            val projected = MergeEncoding(ServerAnswers()).plan(planned, Resolution(resolved, None, None))
            val actual = DomainPlanOracle(names).wire(projected, MergeOracleView.plan(planned, resolved))
            assertEquals(
              actual,
              "200 " + golden.stripSuffix("\n"),
              heading
            )
            val block = s"$heading\n${actual.drop(4)}\n"
            assertEquals(
              DataOracle.replaySection(answer = "research/exchange.txt", heading = heading, actual = block),
              Right(block)
            )
            assertEquals(accepted(MergePlanner.decide(input, resolved, None)).hash, planned.hash)
          }
          assertEquals(accepted(world.exchange.snapshot) -> accepted(home.exchange.snapshot), before)
        }
      }

    test(s"${twin.label}: carried owner writes retain identities, versions, alias clocks and strict cutoffs"):
      given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      withWorld(twin) { world =>
        val first = article
        accepted(world.exchange.stored(first, None))
        accepted(ArticleExchange.Derivation(world.exchange, world.sources, world.transaction).rebuilt)
        assertEquals(accepted(world.articles.cites(first.slug)), Vector.empty)
        val _ = accepted(world.sources.put(Citekey("alpha1990_walls"), SourceReferralContract.written, creator))
        accepted(ArticleExchange.Derivation(world.exchange, world.sources, world.transaction).rebuilt)
        assertEquals(accepted(world.articles.cites(first.slug)), Vector(Article.Target("alpha1990_walls")))
        val saved = ArticleExchange.Version(
          Carried.Mark(ids.next[Record](), first.origin, Bundle.Time.lift.carried(at), creator),
          first.uid,
          Article.Version.Saved(
            Article.Version.Id(1L),
            Article.Version(
              first.slug,
              Article.Body("Earlier 𐎀\n"),
              None,
              updated = Article.Time.of(Clock.fixed(clock.instant().minusSeconds(1L), ZoneOffset.UTC)),
              creator = creator,
              replaced = at
            )
          )
        )
        accepted(world.exchange.retained(saved))
        accepted(world.exchange.retained(saved))
        val alias = ArticleExchange.Alias(Slug("old-walls"), first.uid, at)
        accepted(world.exchange.aliased(alias))
        accepted(world.exchange.aliased(alias))
        val whole = accepted(world.exchange.snapshot)
        assertEquals(whole.articles, Vector(first))
        assertEquals(whole.versions.map(_.mark), Vector(saved.mark))
        assertEquals(whole.versions.map(_.articleUid), Vector(first.uid))
        assertEquals(whole.versions.map(_.saved.version), Vector(saved.saved.version))
        assertEquals(whole.aliases, Vector(alias))
        val carried = rows(world, Kind.Article.entry)
        val wire = readFromString[Payload.Article](
          accepted(
            codec.stamped(
              world.carried.entries.find(_.record.contains(Kind.Article)).get,
              carried.head.payload,
              Bundle.File.Lines(1)
            )
          ).shown
        )
        assertEquals(wire.slug.shown, "walls")
        assertEquals(wire.body.shown, first.body.shown)
        val versions = rows(world, Kind.ArticleVersion.entry)
        val version = readFromString[Payload.Version](
          accepted(
            codec.stamped(
              world.carried.entries.find(_.record.contains(Kind.ArticleVersion)).get,
              versions.head.payload,
              Bundle.File.Lines(1)
            )
          ).shown
        )
        assertEquals(version.uid.shown, saved.mark.uid.shown)
        assertEquals(version.articleUid.shown, first.uid.shown)
        assertEquals(version.versionOf.shown, saved.saved.version.updated.shown)
        assertEquals(version.updatedAt.shown, saved.saved.version.replaced.shown)
        val definition = world.carried.entries.find(_.record.contains(Kind.ArticleVersion)).get
        val captured = versions.head.payload.shown.replace("2026-01-02T03:04:04Z", "2026-01-02T03:04:04.000000Z")
        val payload = readFromString[Bundle.Payload](writeToString[Json](Json.fromString(captured)))
        val incoming =
          readFromString[ResearchLine.Version](accepted(codec.stamped(definition, payload, Bundle.File.Lines(1))).shown)
        val empty = ResearchExchange.Snapshot(Vector.empty, Vector.empty, Vector.empty, Map.empty)
        val run =
          accepted(
            ResearchExchange.planned(local = empty, incoming = empty.modify(_.versions).setTo(Vector(incoming)), codec)
          )
        assertEquals(run.foreign.map(_.foreignRev), Vector(BundlePlan.Rev.lift.carried(incoming.rev.get)))
        val bytes = Vector.newBuilder[Byte]
        val blob = versions.head.blobs.head
        assertEquals(
          accepted(world.carried.blob(blob) { input =>
            var ended = false
            while !ended do
              accepted(input.next()) match
                case None        => ended = true
                case Some(chunk) =>
                  assert(Bundle.Part.content(chunk).size <= 2)
                  bytes ++= Bundle.Part.vector(chunk)
            Right(())
          }),
          Some(())
        )
        assertEquals(codec.sha256(bytes.result()), blob.sha256)
        val cutoff = Bundle.Scope(Some(Bundle.Time.lift.carried(at)))
        assertEquals(world.carried.entries.flatMap(entry => rows(world, entry.name, cutoff)), Vector.empty)
        val moved = first.modify(_.slug).setTo(Slug("new-walls"))
        accepted(world.exchange.stored(moved, Some(first.updated)))
        assertEquals(accepted(world.articles.canonical(alias.alias)), moved.slug)
        assertEquals(accepted(world.exchange.snapshot).versions.map(_.saved.version.slug), Vector(moved.slug))
        assertEquals(accepted(world.exchange.snapshot).versions.map(_.mark.uid), Vector(saved.mark.uid))
      }

    test(s"${twin.label}: ordinary owner replacements and source renames retain exported history and derived links"):
      given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      withWorld(twin) { world =>
        val source = Citekey("alpha1990_walls")
        val target = Citekey("alpha1990_fort")
        val _ = accepted(world.sources.put(source, SourceReferralContract.written, creator))
        val first = article
          .modify(_.reasons)
          .setTo(Map(Article.Target.lift.carried(source) -> Article.Rationale("A reason [[alpha1990_walls]].")))
        val _ = accepted(
          world.articles
            .written(Article.Written(first, Article.Link.of(first.slug, first.body, Map(source -> source))), creator)
        )
        val _ = accepted(world.sources.rename(citekey = source, to = target, creator = creator))
        val snapshot = accepted(world.exchange.snapshot)
        assertEquals(snapshot.versions.size, 1)
        assertEquals(snapshot.versions.head.saved.version.body, first.body)
        assertEquals(snapshot.articles.head.body, Article.Body("Old [[alpha1990_fort]].\n"))
        assertEquals(accepted(world.articles.cites(first.slug)), Vector(Article.Target.lift.carried(target)))
        assertEquals(snapshot.articles.head.reasons.keySet, Set(Article.Target.lift.carried(target)))
        assertEquals(rows(world, Kind.ArticleVersion.entry).size, 1)
      }

    test(s"${twin.label}: a carried article whose expected update is stale is refused and changes nothing"):
      given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
      withWorld(twin) { world =>
        val first = article
        accepted(world.exchange.stored(first, None))
        val later = Article.Time.of(Clock.fixed(Instant.parse("2027-01-02T03:04:05Z"), ZoneOffset.UTC))
        val second = first.modify(_.body).setTo(Article.Body("Second")).modify(_.updated).setTo(later)
        accepted(world.exchange.stored(second, Some(first.updated)))
        val held = accepted(world.exchange.snapshot)
        val third = first.modify(_.body).setTo(Article.Body("Third"))
        assertEquals(
          world.exchange.stored(third, Some(first.updated)).left.map(_.toVector),
          Left(Vector(Bundle.Refused.ConcurrentSnapshot))
        )
        assertEquals(
          world.exchange.stored(third, None).left.map(_.toVector),
          Left(Vector(Bundle.Refused.ConcurrentSnapshot))
        )
        assertEquals(accepted(world.exchange.snapshot), held)
      }

    test(s"${twin.label}: carried rows, retained history, redirects and aliases roll back in the ambient transaction"):
      given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
      given Creator = creator
      withWorld(twin) { world =>
        val first = article
        accepted(world.exchange.stored(first, None))
        val before = accepted(world.exchange.snapshot)
        val changed = first.modify(_.body).setTo(Article.Body("Changed"))
        val incoming = ids.next[Record]()
        val saved = ArticleExchange.Version(
          Carried.Mark(ids.next[Record](), first.origin, Bundle.Time.lift.carried(at), creator),
          first.uid,
          Article.Version.Saved(
            Article.Version.Id(1L),
            Article.Version(first.slug, first.body, first.summary, updated = at, creator = creator, replaced = at)
          )
        )
        val aborted = world.transaction.atomically {
          for
            _ <- world.exchange.stored(changed, Some(first.updated))
            _ <- world.exchange.retained(saved)
            _ <- world.exchange.aliased(ArticleExchange.Alias(Slug("aborted"), first.uid, at))
            _ <- world.identities.redirect(
              Alias(retired = incoming, current = first.uid, Record.Kind("article"), None, Record.Time.lift.carried(at))
            )
            _ <- Left[Problems, Unit](NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
          yield ()
        }
        assert(aborted.isLeft)
        assertEquals(accepted(world.exchange.snapshot), before)
        assertEquals(accepted(world.identities.snapshot(None)).redirects, Vector.empty)
        assert(world.exchange.stored(changed, None).isLeft)
        accepted(world.transaction.atomically {
          for
            _ <- world.exchange.retained(saved)
            _ <- world.identities.redirect(
              Alias(retired = incoming, current = first.uid, Record.Kind("article"), None, Record.Time.lift.carried(at))
            )
          yield ()
        })
        assertEquals(accepted(world.exchange.snapshot).versions.map(_.mark.uid), Vector(saved.mark.uid))
        assertEquals(
          accepted(world.identities.snapshot(None)).redirects.map(value => value.retired -> value.current),
          Vector(incoming -> first.uid)
        )
      }
  }
