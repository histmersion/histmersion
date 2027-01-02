package com.histmersion
package server

import api.data.exchange.{Bundle as WireBundle, Merge, MergeHistory as WireHistory}
import api.kernel.Markdown
import api.library.Citekey as WireCitekey
import api.library.sources.{Patch as WirePatch, Put as WirePut}
import api.research.articles.{Article as WireArticle, Slug as WireSlug}
import config.data.MergeConfig
import domain.automation.goals.{GoalService, PostgresGoalRepository, StoredGoal}
import domain.automation.subjects.Goal
import domain.automation.worklists.{MergeFollowUps, PostgresQueueRepository, QueueItem, QueueService}
import domain.catalogue.events.Event as CatalogueEvent
import domain.catalogue.evidence.Attestation
import domain.catalogue.gazetteer.GazetteerService
import domain.catalogue.periods.{Dataset, HistoricalPeriod}
import domain.catalogue.places.{
  Place,
  PlaceExchange,
  PlaceScopeService,
  PostgresPlaceExchange,
  PostgresPlaceScopeRepository
}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import domain.library.{Citekey, LibraryControllers, WritingControllers}
import domain.library.acquisition.{AssessmentService, PostgresAssessmentRepository}
import domain.library.citations.{Articles, CitationService, Cited, PostgresEdgeRepository}
import domain.library.findings.{Finding, FindingService, PostgresFindingRepository}
import domain.library.notes.stored.NoteYaml
import domain.library.search.{PostgresSearchRepository, Search, SearchService}
import domain.library.sources.{
  Body,
  Deletion,
  PostgresSourceFacts,
  PostgresSourceRepository,
  Rename,
  Samples,
  Source,
  SourceService
}
import domain.library.sources.exchange.SourceExchange
import domain.media.assets.{Asset, AssetRepo, AssetService, Bytes, Mime, Name, NewFigure}
import domain.research.articles.{
  Article,
  ArticleService,
  CoverageService,
  ExportControllers,
  PostgresArticleExchange,
  PostgresArticleRepository,
  PutControllers,
  ResearchReferrer,
  ResearchState,
  Slug
}
import domain.research.articles.stored.Yaml as ArticleYaml
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import server.data.IdentityContribution
import util.data.backup.Backup
import util.data.exchange.{
  Bundle,
  BundleEncoding,
  BundleService,
  Carried,
  History,
  HistoryControllers,
  Kind,
  ManifestEncoding,
  MergeApply,
  MergeApplyJobs,
  MergeControllers,
  MergeEncoding,
  MergeHistory,
  MergePlanner,
  MergePlans,
  MergeRule,
  MergeSettings,
  PlanQuestions,
  PostgresHistoryRepository,
  Report,
  Resolution,
  Session,
  StoredApplyJournal,
  StoredBundles,
  StoredPlans,
  YamlResolution
}
import util.data.maintenance.Permit
import util.database.{Schema, SharedMemory, TestDatabase, Writes}
import util.identity.{Ids, Origin, OriginService, PostgresOriginRepository, Record, Tombstone}
import util.jobs.{JobsControllers, JobService, MergeApplyRuns, PostgresJobRepository}
import util.runtime.{Live, Scope}
import util.storage.{Content, Files, Key, Location, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import org.ekrich.config.ConfigFactory
import sttp.model.Method

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.{Random, UUID}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicLong, AtomicReference}

import scala.concurrent.duration.Duration as ScalaDuration

final class DataMergeLawSuite extends FunSuite:
  import CatalogueContributionSuite.{fixture, Twin, World}

  override val munitTimeout: ScalaDuration = ScalaDuration(5, "min")

  private val codec = BundleEncoding.withManifests(ManifestEncoding())
  private def decisions: MergeSettings = MergeConfig
    .read(
      ConfigFactory
        .parseResources("reference.conf")
        .getConfig("histmersion.merge")
        .resolve()
        .atPath("histmersion.merge")
    )
    .fold(problem => fail(problem.toString), identity)
  private def bundleSettings: Bundle.Settings = Bundle.Settings(
    Root("bundles"),
    Duration.ofDays(1),
    Bundle.PageSize(2),
    Bundle.Chunk(4096),
    Bundle.Bytes(10485760L),
    Bundle.Bytes(1048576L),
    Bundle.Bytes(1048576L)
  )
  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)
  private def key(value: String): Citekey = readFromString[Citekey](writeToString(value))
  private def slug(value: String): Slug = Slug
    .parsed(Slug.Asked.lift.carried(readFromString[WireSlug](writeToString(value))))
    .fold(error => fail(error.toString), identity)

  test("a mixed-data merge plans purely, applies through a persistent job, records its history and replans to zero"):
    merged(inject = false)

  test("a mixed-data merge refuses an unexpected referrer edit without writing and then applies"):
    merged(inject = true)

  private def merged(inject: Boolean): Unit =
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
    given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Internal))
    def named(name: String): UUID = UUID.nameUUIDFromBytes(name.getBytes(UTF_8))
    def uid[E](name: String): Id[E] = Id.of[E](named(name))
    val moment = AtomicReference(Instant.parse("2026-01-02T03:04:05Z"))
    val clock = new Clock:
      def instant(): Instant = moment.get()
      def getZone(): ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
    val offered = AtomicReference(Vector.empty[UUID])
    val unexpected = AtomicBoolean(false)
    val generated = AtomicLong(0L)
    val ids = new IdSource:
      def next[E](): Id[E] = Id.of[E](
        offered
          .getAndUpdate(_.drop(1))
          .headOption
          .getOrElse(named(s"data-merge-law-${generated.incrementAndGet().toString}"))
      )
    def offer(names: Vector[String]): Unit =
      offered.set(names.map(named))
    val fixtureSite = Samples.site.modify(_.clock).setTo(clock).modify(_.ids).setTo(ids)
    val authorizer =
      TestComposition(TestComposition.bundled, Vector.empty, TestComposition.owner).composition.authorizer
    fixture(Twin.Postgres, fixtureSite, "data_merge_law_work") { (work: World^) =>
      fixture(Twin.Postgres, fixtureSite, "data_merge_law_home") { (home: World^) =>
        def transactor(world: World^): Transactor = world.postgres.getOrElse(fail("database replay"))
        def origin(world: World^): OriginService = OriginService(transactor(world), PostgresOriginRepository())
        val from = accepted(origin(work).label(expected = None, label = Some(Origin.Label("work")))).id
        val into = accepted(origin(home).here()).id
        val site = fixtureSite.modify(_.origin).setTo(from)
        def articles(world: World^): ArticleService = ArticleService(transactor(world), PostgresArticleRepository())
        def referrer: Source.Referrer =
          val actual = ResearchReferrer(PostgresArticleRepository(), clock)
          new Source.Referrer:
            def renamed(rename: Rename, shorts: Set[Citekey], creator: Creator)(using
                WriteTx
            ): Either[Problems, Source.Referrer.Renamed] =
              val _ = moment.updateAndGet(_.plusSeconds(1L))
              for
                changed <- actual.renamed(rename, shorts, creator)
                _ <-
                  if unexpected.getAndSet(false) then
                    val repository = PostgresArticleExchange()
                    repository.snapshot.flatMap { state =>
                      state.articles.find(_.slug == Slug("zz_kingdom")).fold[Either[Problems, Unit]](Right(())) {
                        article =>
                          repository.store(
                            article.modify(_.title).setTo(Article.Title("an unexpected edit")),
                            Some(article.updated)
                          )
                      }
                    }
                  else Right(())
              yield changed
            def report(source: Source, keys: Vector[Citekey], shorts: Set[Citekey])(using
                ReadTx
            ): Either[Problems, Deletion.Report] =
              actual.report(source, keys, shorts)
            def deleting(source: Source, keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit] =
              actual.deleting(source, keys)
            def recorded(deletion: Deletion)(using WriteTx): Either[Problems, Option[Deletion.LogEntry]] =
              actual.recorded(deletion)
        def sources(world: World^, at: SourceService.Site = site): SourceService = SourceService(
          transactor(world),
          PostgresSourceRepository(),
          at,
          Source.Referrer.Registry(Vector(referrer))
        )
        def goals(world: World^): GoalService = GoalService(transactor(world), PostgresGoalRepository())
        def queue(world: World^): QueueService =
          QueueService(
            transactor(world),
            PostgresQueueRepository(),
            Carried.Site(clock, ids, accepted(origin(world).here()).id)
          )
        def notes(world: World^): String =
          val library = sources(world)
          val reads = articles(world)
          val citations = CitationService(
            transactor(world),
            PostgresEdgeRepository(),
            CitationService.Site(library, Articles.none, Cited.Graph.Depth(1), Cited.Graph.Depth(3))
          )
          val search = SearchService(
            transactor(world),
            PostgresSearchRepository(),
            SearchService.Site(
              places = PlaceScopeService(transactor(world), PostgresPlaceScopeRepository()),
              snippet = TestComposition.searching.snippet.words,
              goals = _ => Right(Vector.empty)
            )
          )
          val sourceNotes = LibraryControllers(
            library,
            FindingService(transactor(world), PostgresFindingRepository(), library),
            citations,
            NoteYaml(),
            new LibraryControllers.Images:
              def absolute(citekey: WireCitekey, markdown: Markdown): Markdown = markdown
          )
          val articleRows = Vector("zz_storm", "zz_kingdom").map { name =>
            val stored = accepted(reads.load(slug(name))).getOrElse(fail(s"no article $name"))
            stored.slug -> stored.modify(_.summary).setTo(None)
          }
          val storedRows = ArticleService.InMemory(
            SharedMemory().cell(ResearchState.empty.modify(_.articles).setTo(articleRows.toMap))
          )
          val articleNotes = ExportControllers(
            storedRows,
            CoverageService(
              CoverageService.Site(storedRows, library, search, citations, Search.Selection.Most(1000))
            ),
            ArticleYaml()
          )
          val rendered =
            Vector("zzalpha2001_storm", "zzbeta2005_hittites", "zzgamma1903_prolegomena", "zzdelta2020_new").map {
              name =>
                s"== source $name\n${accepted(sourceNotes.exported(readFromString[WireCitekey](writeToString(name)))).shown}"
            } ++ Vector("zz_storm", "zz_kingdom").map { name =>
              s"== article $name\n${accepted(articleNotes.exported(readFromString[WireSlug](writeToString(name)))).shown}"
            }
          rendered.mkString("\n")
        def bindings(
            world: World^,
            carried: Carried.Site = Carried.Site(clock, ids, from),
            at: SourceService.Site = site
        ) = Vector(
          BundleWiring.automation(
            transactor(world),
            world.transaction,
            sources(world, at),
            articles(world),
            carried
          ),
          world.carried,
          BundleWiring.media(
            transactor(world),
            world.transaction,
            sources(world, at),
            articles(world),
            bundleSettings
          ),
          world.library,
          BundleWiring.research(transactor(world), world.transaction, Bundle.Chunk(128)),
          BundleWiring.personal(transactor(world), world.transaction),
          IdentityContribution(world.identities, codec)
        )
        def archives(world: World^, instance: Bundle.Instance): StoredBundles^ =
          val origins = OriginService.InMemory(
            Some(Origin(instance.id, instance.label, Record.Time.lift.carried(Bundle.Time.now(clock))))
          )
          StoredBundles(
            Files.inMemory(Location.Bundles),
            BundleWiring
              .source(
                DataComposition.dataRegistry,
                bindings(world),
                origins,
                Schema.Version("116"),
                Bundle.PageSize(2)
              ),
            bundleSettings,
            Schema.Version("116"),
            codec,
            clock
          )
        def exported(reader: StoredBundles^): Vector[Byte] =
          val bytes = Vector.newBuilder[Byte]
          val output = new Bundle.Output:
            def write(part: Bundle.Part): Either[Problems, Unit] =
              bytes ++= Bundle.Part.vector(part)
              Right(())
          val _ = accepted(reader.write(Bundle.Scope(None), output))
          bytes.result()
        def advance(): Unit =
          val _ = moment.updateAndGet(_.plusSeconds(1L))
        def source(
            world: World^,
            name: String,
            title: String,
            year: Int,
            claims: Vector[String],
            summary: Option[String],
            body: Boolean = false,
            status: String = "current"
        ): Unit =
          advance()
          val previous = accepted(sources(world).citekeys)
            .flatMap(key => accepted(sources(world).findings(key)))
            .map(finding => finding.uid -> finding)
            .toMap
          offer(Vector(s"source:$name"))
          val fields = Vector(
            "title" -> Json.fromString(title),
            "authors" -> Json.arr(Json.fromString("Doe, Jane")),
            "year" -> Json.fromInt(year),
            "status" -> Json.fromString(status),
            "topics" -> Json.arr(Json.fromString("bronze age")),
            "regions" -> Json.arr(Json.fromString("Anatolia")),
            "tags" -> Json.arr(Json.fromString("zz-oracle")),
            "summary" -> summary.fold[Json](Json.Null)(Json.fromString),
            "body" -> (if body then Json.fromString("Alpha body. Tarhunna rules the storm. " * 20) else Json.Null),
            "findings" -> Json.fromValues(claims.zipWithIndex.map { (claim, index) =>
              Json.obj(
                "claim" -> Json.fromString(claim),
                "region" -> Json.fromString("Anatolia"),
                "lon" -> Json.fromDouble(34.6d + index).get,
                "lat" -> Json.fromDouble(40d).get,
                "periodStart" -> Json.fromInt(-1400),
                "periodEnd" -> Json.fromInt(-1200),
                "periodName" -> Json.fromString("LBA"),
                "tags" -> Json.arr(Json.fromString("oracle")),
                "confidence" -> Json.fromString("high")
              )
            })
          )
          val edges =
            if name == "zzalpha2001_storm" then Vector("zzbeta2005_kingdom", "zzunknown1900_lost") else Vector.empty
          val input: Json = Json.Obj(
            JsonObject(
              fields :+ ("edges" -> Json.fromValues(
                edges.map(target => Json.obj("dst" -> Json.fromString(target), "kind" -> Json.fromString("references")))
              ))
            )
          )
          val asked = accepted(WritingControllers.domain(readFromString[WirePut](writeToString(input))))
          val _ = accepted(
            sources(world).put(
              key(name),
              asked.modify(_.findings).setTo(Vector.empty),
              summon[Creator]
            )
          )
          asked.findings.zipWithIndex.foreach { (input, index) =>
            val id = uid[Record](s"finding:$name:${index + 1}")
            val numbered = Finding.Numbered(readFromString[Finding.Id](writeToString(s"$name#${index + 1}")), input)
            val finding = previous
              .get(id)
              .fold(
                numbered.fresh(
                  key(name),
                  id,
                  Finding.Made(summon[Creator], Finding.Time.lift.carried(Bundle.Time.now(clock)), from)
                )
              )(numbered.over(_, Finding.Time.lift.carried(Bundle.Time.now(clock))))
            accepted(
              transactor(world).write(sources(world).carried(SourceExchange.Import.Found(finding), summon[Creator]))
            )
            accepted(world.identities.revive(id))
          }
        def article(world: World^, name: String, title: String, kind: String, body: String): Unit =
          advance()
          offer(Vector(s"article:$name"))
          val input = Json.obj(
            "title" -> Json.fromString(title),
            "kind" -> Json.fromString(kind),
            "body" -> Json.fromString(body)
          )
          val asked = accepted(PutControllers.domain(readFromString[WireArticle.Put](writeToString(input))))
          val typed = accepted(Article.Put.of(asked, Article.Rationale.Chars(500)))
          val made = Article.Made(ids.next[Record](), from, summon[Creator], Article.Time.of(clock))
          val written = typed.written(slug(name), Map.empty, made).modify(_.article.summary).setTo(None)
          val _ = accepted(articles(world).written(written, summon[Creator]))
        def addGoal(world: World^, name: String, title: String): Unit =
          advance()
          val mark = Carried.Mark(uid[Record](s"goal:$name"), from, Bundle.Time.now(clock), summon[Creator])
          val row = StoredGoal(
            Goal(
              readFromString[Goal.Slug](writeToString(name)),
              readFromString[Goal.Title](writeToString(title)),
              Goal.Status.Planned
            ),
            mark,
            mark.updated,
            None,
            Vector.empty,
            Vector.empty,
            None,
            None,
            None,
            None,
            None,
            Vector.empty,
            Vector.empty
          )
          accepted(goals(world).put(row, None))
        def addQueue(world: World^, list: QueueItem.List, text: String): Unit =
          advance()
          offer(Vector(s"queue:$text"))
          val _ = accepted(
            queue(world).add(
              QueueItem.Add(
                list,
                readFromString[QueueItem.Text](writeToString(text)),
                Some(QueueItem.Topic("oracle")),
                None
              )
            )(using Creator.Manual(Creator.Part.Known(Creator.Surface.Rest)))
          )
        def craft(world: World^): Unit =
          moment.set(Instant.parse("2026-01-02T03:04:05Z"))
          source(
            world,
            name = "zzalpha2001_storm",
            title = "The Storm God",
            2001,
            Vector("the storm god of Hatti is Tarhunna", "Hattusa burned around 1180 BC"),
            Some("as written at work"),
            body = true
          )
          source(
            world,
            name = "zzbeta2005_kingdom",
            title = "The Kingdom",
            2005,
            Vector("a kingdom in central Anatolia"),
            None,
            status = "contested"
          )
          source(world, name = "zzgamma1903_old", title = "An Old Book", 1903, Vector.empty, None)
          val _ =
            accepted(
              sources(world)
                .rename(citekey = key("zzgamma1903_old"), to = key("zzgamma1903_prolegomena"), summon[Creator])
            )
          article(
            world,
            name = "zz_storm",
            title = "Storm gods",
            kind = "concept",
            body = "Intro [[zzalpha2001_storm]].\n\nMiddle.\n\nEnd."
          )
          article(
            world,
            name = "zz_storm",
            title = "Storm gods",
            kind = "concept",
            body = "Intro [[zzalpha2001_storm]].\n\nMiddle part.\n\nEnd."
          )
          article(
            world,
            name = "zz_kingdom",
            title = "Kingdoms",
            kind = "culture",
            body = "One [[zzbeta2005_kingdom]].\n\nTwo."
          )
          addGoal(world, name = "zz_goal", title = "Know the storm gods")
          addGoal(world, name = "zz_goal_gone", title = "A goal deleted later")
          advance()
          offer(Vector("place:zz_site"))
          val places = PlaceExchange(PostgresPlaceExchange())
          val bounds = Place.Period(start = Some(Year(-1650L)), end = Some(Year(-1180L)))
          val place = Place(
            Place.Id("zz_site"),
            Place.Label("Storm hill"),
            Place.Kind("site"),
            Some(Place.Geometry("""{"type":"Point","coordinates":[34.6,40]}""")),
            bounds
          )
          val named = Place.Name(
            place.id,
            Place.Name.Value("Storm hill"),
            None,
            Place.Period(start = None, end = None),
            readFromString[Place.Name.Manual]("false"),
            Place.Name.ImportSource(""),
            Place.Name.ImportRef(""),
            None,
            None
          )
          val recordedPlace = PlaceExchange.Recorded(
            place,
            Some(bounds),
            Vector(named),
            Vector.empty,
            Vector.empty,
            Vector.empty,
            Carried.Mark(uid[Record]("place:zz_site"), from, Bundle.Time.now(clock), summon[Creator])
          )
          val _ = accepted(transactor(world).write(places.imported(Vector(recordedPlace), Bundle.Time.now(clock))))
          offer(Vector("period:zz_period"))
          val _ = accepted(
            world.rebinding
              .at(site)
              .periods
              .write(
                Vector(
                  HistoricalPeriod(
                    HistoricalPeriod.Id("zz_period"),
                    HistoricalPeriod.Label("Storm period"),
                    Some(HistoricalPeriod.Authority("oracle")),
                    accepted(Period.from(Year(-1400L), Year(-1200L))),
                    None,
                    None,
                    None
                  )
                ),
                Dataset.Local
              )
          )
          Vector(("zz_event", "A storm at the hill", -1300), ("zz_event_gone", "An event deleted later", -1250))
            .foreach { (name, label, year) =>
              advance()
              offer(Vector(s"event:$name"))
              val input = CatalogueEvent.Put(
                readFromString[CatalogueEvent.Label](writeToString(label)),
                CatalogueEvent.Kind("battle"),
                CatalogueEvent.TimeSpan(
                  notBefore = Some(readFromString[Year](year.toString)),
                  beginBy = None,
                  endFrom = None,
                  notAfter = Option.when(name == "zz_event")(Year(-1290L))
                ),
                CatalogueEvent.Historicity.Attested,
                geometry = None,
                placeId = Option.when(name == "zz_event")(place.id),
                parentId = None,
                description = None,
                citekey = None,
                scale = None,
                datings = Vector.empty,
                edges = Vector.empty,
                participants = Vector.empty
              )
              val _ = accepted(
                world.rebinding.at(site).events.put(readFromString[CatalogueEvent.Id](writeToString(name)), input)
              )
            }
          advance()
          offer(Vector("asset:fig1.png", "asset:fig2.png"))
          val assets = AssetService(
            transactor(world),
            AssetRepo(),
            PostgresSourceFacts(PostgresSourceRepository()),
            AssetService.Site(clock, ids, from)
          )
          val figures = Vector(1, 2).map(index =>
            NewFigure(
              readFromString[Name](writeToString(s"fig$index.png")),
              Mime("image/png"),
              Bytes.from(Vector[Byte](0x89.toByte, 80, 78, 71, 13, 10, 26, 10) ++ Vector.fill(3)(index.toByte)),
              None,
              None
            )
          )
          val _ = accepted(assets.addFigures(Asset.Source("zzalpha2001_storm"), figures, summon[Creator]))
          offer(Vector("attestation:zz_site"))
          val _ = accepted(
            world.rebinding
              .at(site)
              .attestations
              .add(
                Attestation.Add(
                  CatalogueEvent.Citekey("zzalpha2001_storm"),
                  Attestation.TargetType.Place,
                  Attestation.TargetId("zz_site"),
                  quote = Some(Attestation.Quote("Alpha body")),
                  charStart = Some(Attestation.CharStart(0)),
                  charEnd = Some(Attestation.CharEnd(10))
                )
              )
          )
          addQueue(world, QueueItem.List.Tasks, "check the storm god")
          addQueue(world, QueueItem.List.Log, "crafted the oracle")
          addQueue(world, QueueItem.List.Acquire, "Doe, The Lost Book (1900)")
        val workBundles = archives(work, Bundle.Instance(from, Some(Origin.Label("work"))))
        val homeBundles = archives(home, Bundle.Instance(into, None))
        craft(work)
        val baseline = exported(workBundles)
        val baselineRules = accepted(
          MergeRule.Set.of(
            DataComposition.dataRegistry,
            bindings(home),
            new MergeRule.Set.Foundation:
              def detached: Either[Problems, MergeRule.Set.Base] = Right(
                MergeRule.Set.Base(
                  Bundle.Instance(into, None),
                  Map.empty,
                  Map.empty,
                  Set.empty,
                  Set.empty,
                  Map.empty,
                  Vector.empty
                )
              )
          )
        )
        val importing = ImportWiring.database(
          transactor(home),
          home.transaction,
          DataComposition.dataRegistry,
          baselineRules,
          workBundles,
          sources(home),
          AssessmentService(transactor(home), PostgresAssessmentRepository(), clock),
          Files.inMemory(Location.IngestOriginals),
          Body.Length(4096),
          Bytes.Limit(10485760),
          GazetteerService.ToleranceKm(10d),
          Live.fixed(bundleSettings),
          Carried.Site(clock, ids, into),
          Permit()
        )
        offer(Vector("merge:initial"))
        val initialImport = accepted(
          importing.importFile(
            Input(baseline),
            MergePlans.Resolutions(Vector.empty, None),
            decisions,
            Report.Preview.Apply,
            summon[Creator]
          )
        )
        val ledger = accepted(MergeHistory(transactor(home), StoredPlans()).snapshot).ledger
        assert(initialImport.mergeId.nonEmpty)
        val shared = moment.get().plusMillis(500L)
        source(
          work,
          name = "zzalpha2001_storm",
          title = "The Storm God",
          2001,
          Vector(
            "the storm god of Hatti is Tarhunna of Arinna",
            "Hattusa burned around 1180 BC",
            "a third claim, work's"
          ),
          Some("edited at work"),
          body = true
        )
        val _ = accepted(
          sources(home).patch(
            key("zzalpha2001_storm"),
            accepted(
              WritingControllers.domain(readFromString[WirePatch]("""{"summary":"edited at home"}"""))
            ),
            summon[Creator]
          )
        )
        val _ = accepted(
          sources(work).rename(citekey = key("zzbeta2005_kingdom"), to = key("zzbeta2005_hittites"), summon[Creator])
        )
        article(
          work,
          name = "zz_storm",
          title = "Storm gods",
          kind = "concept",
          body = "Intro [[zzalpha2001_storm]].\n\nMiddle part, at work.\n\nEnd."
        )
        article(
          home,
          name = "zz_storm",
          title = "Storm gods",
          kind = "concept",
          body = "Intro [[zzalpha2001_storm]].\n\nMiddle part, at home.\n\nEnd."
        )
        article(
          work,
          name = "zz_kingdom",
          title = "Kingdoms",
          kind = "culture",
          body = "One (work) [[zzbeta2005_kingdom]].\n\nTwo."
        )
        article(
          home,
          name = "zz_kingdom",
          title = "Kingdoms",
          kind = "culture",
          body = "One [[zzbeta2005_kingdom]].\n\nTwo (home)."
        )
        val _ = accepted(work.events.delete(CatalogueEvent.Id("zz_event_gone")))
        accepted(
          work.identities.bury(
            Tombstone(
              uid[Record]("event:zz_event_gone"),
              Kind.Event.record,
              from,
              Record.Time.lift.carried(Bundle.Time.now(clock))
            )
          )
        )
        val gone = accepted(goals(work).snapshot).goals.find(_.goal.slug.shown == "zz_goal_gone").get
        accepted(goals(work).delete(gone.mark.uid, gone.mark.updated))
        accepted(
          work.identities.bury(
            Tombstone(gone.mark.uid, Kind.Goal.record, from, Record.Time.lift.carried(Bundle.Time.now(clock)))
          )
        )
        source(work, name = "zzdelta2020_new", title = "A New Book", 2020, Vector("new at work"), None)
        addQueue(work, QueueItem.List.Tasks, "a task work added")
        val noted = notes(work)
        val stormNote = noted.split("\n== ").find(_.contains("source zzalpha2001_storm")).getOrElse(fail(noted))
        assert(stormNote.contains("to: zzbeta2005_hittites"), stormNote)
        assert(stormNote.contains("to: zzunknown1900_lost"), stormNote)
        assert(!stormNote.contains("to: zzbeta2005_kingdom"), stormNote)
        Vector("zzalpha2001_storm", "zzbeta2005_hittites", "zzgamma1903_prolegomena", "zzdelta2020_new").foreach {
          name => assert(noted.contains(s"citekey: $name"), noted)
        }
        if !inject then
          val workSettings = work.database.getOrElse(fail("database replay"))
          def served(files: Files^, world: World^, at: DataWorkHarness.Served)(
              calls: Vector[DataWorkHarness.Call]
          ): Vector[DataWorkHarness.Exchange] =
            val worldSettings = world.database.getOrElse(fail("database replay"))
            val answered = Vector.newBuilder[DataWorkHarness.Exchange]
            val exit = DataWorkHarness.production(
              DataWorkHarness.configured(files, at, worldSettings, Vector("backups.keep = 2"), clock),
              send =>
                calls.foreach { call =>
                  advance()
                  answered += send(call)
                }
            )
            assertEquals(exit, ServerExit.Stopped)
            answered.result()
          val replayed =
            accepted(Files.temporary(Location.Scratch) {
              val directory = summon[Files]
              val _ = accepted(
                directory.write(Key("cache/histmersion/gazetteer/extract.ndjson"), Content.utf8("{}\n"))
              )
              val layout = DataWorkHarness.Layout(directory.path(Key.Root))
              def at(key: Key): DataWorkHarness.Served =
                DataWorkHarness.Served(key, layout = DataWorkHarness.Layout(directory.path(key)), system = layout)
              val workAt = DataWorkHarness.Served(Key("work"), layout = layout, system = layout)
              val exported = served(directory, work, workAt)(
                Vector(
                  DataWorkHarness.Call.plain(Method.POST, "/api/bundle/stage"),
                  DataWorkHarness.Call.plain(Method.POST, s"/api/bundle/stage?since=${shared.toString}")
                )
              )
              val digests =
                exported.map(answer => DataMergeLawSuite.text(DataMergeLawSuite.json(answer.text), "sha256"))
              val worked = exported ++ served(directory, work, workAt)(
                (Vector(Method.GET -> "/api/lint") ++
                  Vector("zzalpha2001_storm", "zzbeta2005_hittites", "zzgamma1903_prolegomena", "zzdelta2020_new")
                    .map(name => Method.GET -> s"/api/sources/$name/export") ++
                  Vector("zz_storm", "zz_kingdom").map(name => Method.GET -> s"/api/articles/$name/export") ++
                  Vector(
                    Method.GET -> "/api/about",
                    Method.POST -> "/api/backup",
                    Method.POST -> "/api/backup",
                    Method.POST -> "/api/backup",
                    Method.GET -> "/api/backups"
                  ) ++ digests.map(digest => Method.GET -> s"/api/bundles/$digest"))
                  .map((method, path) => DataWorkHarness.Call.plain(method, path))
              )
              assertEquals(worked.map(_.status), Vector.fill(16)(200), worked.map(_.text).mkString("\n"))
              val dump = DataMergeLawSuite.text(DataMergeLawSuite.json(worked(12).text), "file")
              def keyOf(path: String): Key = readFromString[Key](writeToString(path))
              assert(
                directory.exists(keyOf(s"work-backups/$dump")),
                worked.slice(10, 14).map(_.text).mkString("\n") + accepted(directory.list(Key("work-backups")))
              )
              val _ = accepted(
                directory
                  .read(keyOf(s"work-backups/$dump"))
                  .flatMap(directory.write(keyOf(s"restored/work-backups/$dump"), _))
              )
              val leftOut = DataComposition.dataRegistry.backups.flatMap(_._2.rowsLeftOut).map(_.shown).toSet
              val restoredIds = Ids(clock, Random(31L))
              val restoring =
                fixture(Twin.Postgres, fixtureSite.modify(_.ids).setTo(restoredIds), "data_merge_law_restored") {
                  restored =>
                    val restoredSettings = restored.database.getOrElse(fail("database replay"))
                    val answered = served(directory, restored, at(Key("restored")))(
                      Vector(
                        DataWorkHarness.Call.json(Method.POST, path = "/api/restore", body = s"""{"file":"$dump"}""")
                      )
                    )
                    answered -> (TestDatabase.contents(restoredSettings, leftOut) ==
                      TestDatabase.contents(workSettings, leftOut))
                }
              def copied(
                  name: String,
                  seed: Int,
                  after: Vector[DataWorkHarness.Call],
                  bundles: Vector[Vector[Byte]] = Vector(worked(14).body)
              ) =
                val copyIds = Ids(clock, Random(seed.toLong))
                fixture(Twin.Postgres, fixtureSite.modify(_.ids).setTo(copyIds), s"data_merge_law_$name") { copy =>
                  val here = accepted(origin(copy).here()).id
                  val copySettings = copy.database.getOrElse(fail("database replay"))
                  val answered = served(directory, copy, at(keyOf(name)))(
                    bundles.map(bundle =>
                      DataWorkHarness.Call.bytes(Method.POST, "/api/bundle/import", bundle)
                    ) ++ after
                  )
                  val rows =
                    BundleImportRows.spatialRows(copySettings, TestDatabase.contents(copySettings, Set.empty)) +
                      ("spatial_ref_sys" -> BundleImportRows.referenceRows(copySettings))
                  (answered, here.shown, rows)
                }
              val copying = moment.get()
              val (copyAnswers, _, copyRows) = copied(name = "copy", seed = 23, after = Vector.empty)
              moment.set(copying)
              val (sinceAnswers, _, sinceRows) = copied(
                name = "since",
                seed = 23,
                after = Vector.empty,
                bundles = Vector(worked(14).body, worked(15).body)
              )
              val (fixedAnswers, _, _) = copied(
                name = "fixed",
                seed = 29,
                after = Vector(DataWorkHarness.Call.plain(Method.POST, "/api/lint/fix"))
              )
              (worked, restoring, copyAnswers ++ sinceAnswers ++ fixedAnswers, copyRows, sinceRows)
            })
          val (_, (restoredAnswer, sameAsWork), imported, wholeRows, sinceRows) = replayed
          assertEquals(imported.map(_.status), Vector.fill(5)(200), imported.map(_.text).mkString("\n"))
          assertEquals(restoredAnswer.map(_.status), Vector(200), restoredAnswer.map(_.text).mkString("\n"))
          assert(sameAsWork, "a restored backup holds every row of the database it was taken from")
          val bookkeeping = Set(
            "merges",
            "map_changes",
            "log_writes",
            "log_events",
            "jobs",
            "job_events",
            "flyway_schema_history",
            "instance",
            "site_undated_build"
          )
          val entities = (wholeRows.keySet ++ sinceRows.keySet).filterNot(table =>
            bookkeeping(table) || table.startsWith("sequence:") || table.startsWith("merge")
          )
          assertEquals(
            entities.toVector.sorted.filter(table => wholeRows.get(table) != sinceRows.get(table)),
            Vector.empty,
            "importing the whole bundle and then its since-bundle leaves the entities of the whole bundle alone"
          )
        val historyReader = MergeHistory(transactor(home), StoredPlans())
        val foundation = new MergeRule.Set.Foundation:
          def detached: Either[Problems, MergeRule.Set.Base] =
            for
              state <- home.identities.snapshot(None)
              history <- historyReader.snapshot
            yield MergeRule.Set.Base(
              Bundle.Instance(into, None),
              Map.empty,
              ledger ++ history.ledger,
              state.tombstones.map(_.record).toSet,
              Set.empty,
              history.remembered,
              Vector.empty
            )
        val snapshots = accepted(MergeRule.Set.of(DataComposition.dataRegistry, bindings(home), foundation))
        val plans = MergePlans(MergePlanner(home.transaction, snapshots), snapshots, workBundles)
        val permit = Permit()
        val kept = BundleService(workBundles, permit)
        val bundle = exported(workBundles)
        val uploaded = accepted(kept.upload(Input(bundle)))
        val sessions = Session.Service.InMemory(SharedMemory().cell(Map.empty), clock, permit)
        val controller =
          MergeControllers(kept, plans, sessions, YamlResolution(), Live.fixed(decisions), ServerAnswers())
        def planned(resolutions: Option[Merge.Resolution]): Merge.Plan = accepted(
          controller.plan(
            Merge.Plan.Request(WireBundle.Digest.lift.carried(uploaded.sha256), resolutions, None, None, None, None)
          )
        )
        val before = exported(workBundles) -> exported(homeBundles)
        val open = planned(None)
        val answered = open.issues
          .filter(_.decision.isEmpty)
          .map(issue =>
            PlanQuestions.Answer(
              PlanQuestions.Id.lift.carried(issue.id),
              PlanQuestions.Choice(PlanQuestions.Alternative.KeepRight, None),
              None
            )
          )
        val resolution = MergeEncoding(ServerAnswers()).resolution(Resolution(answered, None, None))
        val result = planned(Some(resolution))
        val core = accepted(plans.planFile(Input(bundle), MergePlans.Resolutions(answered, None), decisions))
        assertEquals(result.planHash.shown, core.hash.shown)
        assertEquals(result.ok, WireBundle.Ok.passed)
        assert(result.template.shown.contains("resolve:"))
        assert(answered.nonEmpty, "the diverged worlds raise questions")
        assertEquals(result.resolved.shown, answered.size.toString)
        assert(result.issues.forall(_.decision.nonEmpty), writeToString(result))
        assert(result.changes.shown != "0", writeToString(result))
        assertEquals(planned(None).planHash, open.planHash)
        assertEquals(planned(Some(resolution)).planHash, result.planHash)
        assertNotEquals(open.planHash, result.planHash)
        assertEquals(exported(workBundles) -> exported(homeBundles), before)
        val appliedSite = Carried.Site(clock, ids, into)
        val captured = AtomicReference(Vector.empty[MergePlanner.Detached])
        val checkedSnapshots = new MergePlanner.Snapshots:
          override def texts(request: MergePlanner.Request): Either[Problems, Set[Bundle.Digest]] =
            snapshots.texts(request)
          def detached(request: MergePlanner.Request): Either[Problems, MergePlanner.Detached] =
            snapshots.detached(request).map { value =>
              val previous = captured.getAndUpdate(_ :+ value)
              if previous.nonEmpty && previous.size < 3 then assertEquals(value, previous.head)
              value
            }
          def materialized(
              request: MergePlanner.Request,
              detached: MergePlanner.Detached
          ): Either[Problems, MergePlanner.Input] =
            snapshots.materialized(request, detached)
        val application = ImportWiring.applying(
          transactor(home),
          home.transaction,
          DataComposition.dataRegistry,
          checkedSnapshots,
          workBundles,
          sources(home),
          AssessmentService(transactor(home), PostgresAssessmentRepository(), clock),
          Files.inMemory(Location.IngestOriginals),
          Body.Length(4096),
          Bytes.Limit(10485760),
          GazetteerService.ToleranceKm(10d),
          Live.fixed(bundleSettings),
          appliedSite,
          permit,
          new MergeApply.Backups:
            def create(creator: Creator)(using Granted.SettingsWrite): Either[Problems, Backup.File] =
              val _ = creator
              Right(Backup.File("histmersion-20260102T030405Z.dump"))
          ,
          StoredApplyJournal(appliedSite),
          MergeWiring.FollowUps(MergeFollowUps(queue(home), home.transaction), home.identities, appliedSite)
        )
        val issued = Vector(
          "incoming:zz_kingdom",
          "snapshot:zz_kingdom",
          "merge:applied",
          "review:zz_kingdom",
          "review:zz_storm",
          "log:merge"
        )
        if inject then
          offer(issued)
          unexpected.set(true)
          assertEquals(
            application
              .applyFile(
                Input(bundle),
                uploaded.sha256,
                core.hash,
                Resolution(answered, None, None),
                decisions,
                summon[Creator]
              )
              .left
              .map(_.toVector),
            Left(Vector(Bundle.Refused.ConcurrentSnapshot))
          )
          assertEquals(exported(workBundles) -> exported(homeBundles), before)
          captured.set(Vector.empty)
        offer(issued)
        val runs = MergeApplyRuns(
          JobService(transactor(home), PostgresJobRepository(), clock, Ids(clock, Random(87))),
          home.transaction
        )
        val applyJobs = MergeApplyJobs(
          runs,
          application,
          kept,
          controller,
          Live.fixed(decisions),
          Live.fixed(Duration.ofSeconds(30)),
          authorizer,
          Writes.open,
          ServerAnswers(),
          clock,
          JobsControllers.info
        )
        val database = home.database.getOrElse(fail("database row replay"))
        def mapChanges: Vector[(Int, String)] = TestDatabase
          .contents(database, Set("spatial_ref_sys"))
          .getOrElse("map_changes", Vector.empty)
          .map(DataMergeLawSuite.json)
          .map(row =>
            DataMergeLawSuite.field(row, "id").asNumber.flatMap(_.toInt).getOrElse(fail("map change id")) ->
              DataMergeLawSuite.text(row, "grp")
          )
        val changedBefore = mapChanges.map(_._1).maxOption.getOrElse(0)
        val job = Scope.supervisedWith(applyJobs) {
          given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
          given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
          val _ = Scope.fork(applyJobs.run())
          accepted(
            applyJobs.start(
              Merge.Apply.Request(
                WireBundle.Digest.lift.carried(uploaded.sha256),
                Merge.Hash.lift.carried(core.hash),
                Some(resolution),
                None,
                None,
                None
              ),
              Creator.Unattributed(Creator.Surface.Rest)
            )
          )
        }
        assertEquals(job.state, Merge.Apply.State.Done, writeToString(job))
        assertEquals(applyJobs.status(job.job), Right(job))
        val applied = job.result.getOrElse(fail("the apply job has no result"))
        assertEquals(applied.planHash.shown, core.hash.shown)
        assertEquals(applied.applied, WireBundle.Ok.passed)
        assert(applied.replanChanges.forall(_.shown == "0"), writeToString(applied))
        val counts = DataMergeLawSuite.array(DataMergeLawSuite.json(writeToString(applied)), "counts")
        val changedKinds = counts
          .filter(count =>
            Vector("inserted", "updated", "deleted").exists(name =>
              DataMergeLawSuite.field(count, name).asNumber.flatMap(_.toInt).exists(_ > 0)
            )
          )
          .map(DataMergeLawSuite.text(_, "kind"))
          .toSet
        assert(Set("source", "article", "event").subsetOf(changedKinds), changedKinds.mkString(","))
        given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
        assertEquals(accepted(home.events.get(CatalogueEvent.Id("zz_event_gone"))), None)
        assert(accepted(home.events.get(CatalogueEvent.Id("zz_event"))).nonEmpty)
        val replanned = planned(None)
        assertEquals(replanned.changes.shown, "0", writeToString(replanned))
        assertEquals(exported(workBundles), before._1)
        val history = HistoryControllers(
          History(transactor(home), PostgresHistoryRepository(), home.historical.names),
          Live.fixed(
            History
              .Settings(listLimit = Bundle.PageSize(100), ledgerLimit = Bundle.PageSize(1000), History.Characters(80))
          ),
          ServerAnswers()
        )
        val mergeId = writeToString(applied.mergeId.getOrElse(fail("merge id")))
        val listing = writeToString(accepted(history.list(None)))(using WireHistory.Info.listingJson)
        assert(listing.contains(mergeId), listing)
        assert(listing.contains(writeToString(initialImport.mergeId.getOrElse(fail("first merge id")))), listing)
        val detail = accepted(history.show(readFromString[WireHistory.Reference](mergeId)))
        assertEquals(detail.applied.map(_.counts), Some(applied.counts))
        assertEquals(detail.applied.map(_.planHash), Some(applied.planHash))
        val ledgerRows =
          writeToString(accepted(history.ledger(WireHistory.Query(uid = None, merge = None, limit = None))))
        assert(ledgerRows.contains(mergeId.stripPrefix("\"").stripSuffix("\"")), ledgerRows)
        val stored = TestDatabase.contents(database, Set("spatial_ref_sys"))
        def rows(table: String): Vector[Json] = stored.getOrElse(table, Vector.empty).map(DataMergeLawSuite.json)
        val versions = rows("flyway_schema_history").map(DataMergeLawSuite.text(_, "version"))
        assertEquals(versions.filter(_.toInt > 116), Vector("117", "118", "119", "120", "121", "122", "123"))
        val merges = rows("merges").map(DataMergeLawSuite.text(_, "bundle_sha256"))
        assertEquals(merges.sorted, Vector(initialImport.digest.shown, uploaded.sha256.shown).sorted)
        val bumped = mapChanges.filter(_._1 > changedBefore).map(_._2)
        val changedGroups = changedKinds.flatMap(DataMergeLawSuite.mapGroups.get)
        assertEquals(bumped.distinct, bumped)
        assert(
          changedGroups.subsetOf(bumped.toSet),
          s"changed ${changedGroups.mkString(",")}, bumped ${bumped.mkString(",")}"
        )
        assert(bumped.toSet.subsetOf(DataMergeLawSuite.mapGroups.values.toSet), bumped.mkString(","))
      }
    }

  final private class Input(bytes: Vector[Byte]) extends Bundle.Input:
    private val pending = AtomicReference(bytes)
    def next(): Either[Problems, Option[Bundle.Part]] =
      val before = pending.get()
      if before.isEmpty then Right(None)
      else
        val part = before.take(128)
        pending.set(before.drop(part.size))
        Right(Some(Bundle.Part.from(part)))

object DataMergeLawSuite:
  def json(text: String): Json = readFromString(text)(using jsonValueCodec)
  def field(record: Json, name: String): Json =
    record.asObject.flatMap(_(name)).getOrElse(throw AssertionError(s"no field $name"))
  def text(record: Json, name: String): String =
    field(record, name).asString.getOrElse(throw AssertionError(s"field $name is not text"))
  def array(record: Json, name: String): Vector[Json] =
    field(record, name).asArray.map(_.toVector).getOrElse(throw AssertionError(s"field $name is not an array"))
  def mapGroups: Map[String, String] = Map(
    "source" -> "corpus",
    "finding" -> "corpus",
    "asset" -> "media",
    "attestation" -> "events",
    "event" -> "events",
    "place" -> "places"
  )
