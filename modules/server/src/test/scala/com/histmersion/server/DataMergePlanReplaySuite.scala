package com.histmersion
package server

import api.catalogue.events.Event as WireEvent
import api.catalogue.evidence.Attestation as WireAttestation
import api.catalogue.places.Place as WirePlace
import api.data.exchange.{Bundle as WireBundle, Merge}
import api.kernel.Markdown
import api.library.Citekey as WireCitekey
import api.library.sources.{Patch as WirePatch, Put as WirePut}
import api.research.articles.{Article as WireArticle, Slug as WireSlug}
import domain.automation.goals.{GoalService, PostgresGoalRepository, StoredGoal}
import domain.automation.subjects.Goal
import domain.automation.worklists.{PostgresQueueRepository, QueueItem, QueueService}
import domain.catalogue.events.{Event as CatalogueEvent, EventsControllers, GeometryCodec}
import domain.catalogue.evidence.EvidenceControllers
import domain.catalogue.periods.{Dataset, HistoricalPeriod}
import domain.catalogue.places.{PlacesControllers, PlaceScopeService, PostgresPlaceScopeRepository}
import domain.kernel.creator.Creator
import domain.kernel.database.Transactor
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import domain.library.{Citekey, LibraryControllers, WritingControllers}
import domain.library.citations.{Articles, CitationService, Cited, PostgresEdgeRepository}
import domain.library.findings.{FindingService, PostgresFindingRepository}
import domain.library.formatting.MarkdownParser
import domain.library.notes.stored.NoteYaml
import domain.library.search.{PostgresSearchRepository, Search, SearchService}
import domain.library.sources.{PostgresSourceFacts, PostgresSourceRepository, Samples, Source, SourceService}
import domain.media.assets.{Asset, AssetRepo, AssetService, Bytes, Mime, Name, NewFigure}
import domain.research.articles.{
  Article,
  ArticleExchange,
  ArticleService,
  CoverageService,
  ExportControllers,
  FormattingService,
  PostgresArticleExchange,
  PostgresArticleRepository,
  PutControllers,
  ResearchReferrer,
  Slug,
  WritingService
}
import domain.research.articles.stored.Yaml as ArticleYaml
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import server.data.IdentityContribution
import util.data.exchange.{
  Bundle,
  BundleEncoding,
  BundlePlan,
  BundleService,
  Carried,
  Kind,
  ManifestEncoding,
  MergeControllers,
  MergeEncoding,
  MergePlanner,
  MergePlans,
  MergeRule,
  PlanQuestions,
  Resolution,
  Session,
  StoredBundles,
  YamlResolution
}
import util.data.maintenance.Permit
import util.database.{Schema, SharedMemory}
import util.identity.{Origin, OriginService, Record, Tombstone}
import util.runtime.Live
import util.storage.{Files, Location, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

final class DataMergePlanReplaySuite extends FunSuite:
  import CatalogueContributionSuite.{fixture, Twin, World}

  private val codec = BundleEncoding.withManifests(ManifestEncoding())
  private val decisions = MergeOracleFixture().settings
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
  private def uid[E](name: String): Id[E] = Id.of[E](UUID.nameUUIDFromBytes(name.getBytes(UTF_8)))
  private def key(value: String): Citekey = readFromString[Citekey](writeToString(value))
  private def slug(value: String): Slug = Slug
    .parsed(Slug.Asked.lift.carried(readFromString[WireSlug](writeToString(value))))
    .fold(error => fail(error.toString), identity)

  test("the mixed data plan executes with every production owner binding and kept native bundles"):
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
    given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Internal))
    val moment = AtomicReference(Instant.parse("2026-01-02T03:04:05Z"))
    val clock = new Clock:
      def instant(): Instant = moment.get()
      def getZone(): ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
    val offered = AtomicReference(Vector.empty[UUID])
    val ids = new IdSource:
      def next[E](): Id[E] = Id.of[E](offered.getAndUpdate(_.drop(1)).headOption.getOrElse(fail("missing replay id")))
    def offer(names: Vector[String]): Unit =
      offered.set(names.map(name => UUID.nameUUIDFromBytes(name.getBytes(UTF_8))))
    val from = uid[Origin]("mixed-data-work")
    val into = uid[Origin]("mixed-data-home")
    val site = Samples.site.modify(_.clock).setTo(clock).modify(_.ids).setTo(ids).modify(_.origin).setTo(from)
    fixture(Twin.Postgres, site, "m8_data_plan_work") { work =>
      fixture(Twin.Postgres, site, "m8_data_plan_home") { home =>
        def transactor(world: World^): Transactor = world.postgres.getOrElse(fail("database replay"))
        def articles(world: World^): ArticleService = ArticleService(transactor(world), PostgresArticleRepository())
        def sources(world: World^): SourceService = SourceService(
          transactor(world),
          PostgresSourceRepository(),
          site,
          Source.Referrer.Registry(Vector(ResearchReferrer(PostgresArticleRepository(), clock)))
        )
        def writing(world: World^): WritingService =
          val reads = articles(world)
          val library = sources(world)
          WritingService(
            WritingService.Site(
              reads,
              library,
              CitationService(
                transactor(world),
                PostgresEdgeRepository(),
                CitationService.Site(
                  library,
                  Articles.none,
                  Cited.Graph.Depth(1),
                  Cited.Graph.Depth(3)
                )
              ),
              FormattingService(FormattingService.Site(reads, library, MarkdownParser.tables, clock)),
              Article.Rationale.Chars(500),
              ids,
              from,
              clock
            )
          )
        def goals(world: World^): GoalService = GoalService(transactor(world), PostgresGoalRepository())
        def queue(world: World^): QueueService =
          QueueService(transactor(world), PostgresQueueRepository(), Carried.Site(clock, ids, from))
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
              PlaceScopeService(transactor(world), PostgresPlaceScopeRepository()),
              TestComposition.searching.snippet.words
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
          val articleNotes = ExportControllers(
            reads,
            CoverageService(CoverageService.Site(reads, library, search, citations, Search.Selection.Most(1000))),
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
        def bindings(world: World^) = Vector(
          BundleWiring.automation(
            transactor(world),
            world.transaction,
            sources(world),
            articles(world),
            Carried.Site(clock, ids, from)
          ),
          world.carried,
          BundleWiring.media(transactor(world), world.transaction, sources(world), articles(world), bundleSettings),
          world.library,
          BundleWiring.research(transactor(world), world.transaction, Bundle.Chunk(128)),
          IdentityContribution(world.identities, codec)
        )
        def archives(world: World^, instance: Bundle.Instance): StoredBundles^ =
          val origins = OriginService.InMemory(
            Some(Origin(instance.id, instance.label, Record.Time.lift.carried(Bundle.Time.now(clock))))
          )
          StoredBundles(
            Files.inMemory(Location.Bundles),
            BundleWiring
              .source(Composition.dataRegistry, bindings(world), origins, Schema.Version("116"), Bundle.PageSize(2)),
            bundleSettings,
            Schema.Version("116"),
            codec,
            clock
          )
        def exported(reader: StoredBundles^): Vector[Byte] =
          val bytes = Vector.newBuilder[Byte]
          val output = new Bundle.Output:
            def write(part: Vector[Byte]): Either[Problems, Unit] =
              bytes ++= part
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
          val existing = accepted(sources(world).citekeys)
            .flatMap(key => accepted(sources(world).findings(key)))
            .map(_.uid)
            .toSet
          val fresh =
            claims.indices.map(index => s"finding:$name:${index + 1}").filterNot(name => existing(uid[Record](name)))
          offer(Vector(s"source:$name") ++ fresh)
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
          val _ = accepted(
            sources(world).put(
              key(name),
              accepted(WritingControllers.domain(readFromString[WirePut](writeToString(input)))),
              summon[Creator]
            )
          )
        def article(world: World^, name: String, title: String, kind: String, body: String): Unit =
          advance()
          offer(Vector(s"article:$name"))
          val input = Json.obj(
            "title" -> Json.fromString(title),
            "kind" -> Json.fromString(kind),
            "body" -> Json.fromString(body)
          )
          val _ = accepted(
            writing(world).put(
              slug(name),
              accepted(PutControllers.domain(readFromString[WireArticle.Put](writeToString(input)))),
              WritingService.Gate.Lenient,
              summon[Creator]
            )
          )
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
        def craft(world: World^, shared: Option[ArticleExchange.Snapshot] = None): Unit =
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
          shared match
            case None =>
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
            case Some(history) =>
              advance()
              advance()
              advance()
              val exchange = ArticleExchange(transactor(world), PostgresArticleExchange())
              history.articles.foreach(row => accepted(exchange.stored(row, None)))
              history.versions.foreach(row => accepted(exchange.retained(row)))
              history.aliases.foreach(row => accepted(exchange.aliased(row)))
              accepted(ArticleExchange.Derivation(exchange, sources(world), world.transaction).rebuilt)
          addGoal(world, name = "zz_goal", title = "Know the storm gods")
          addGoal(world, name = "zz_goal_gone", title = "A goal deleted later")
          advance()
          offer(Vector("place:zz_site"))
          val places = PlacesControllers(world.places, TestComposition.placesLimits)
          val _ = accepted(
            places.addPlace(
              readFromString[WirePlace.AddBody](
                """{"id":"zz_site","label":"Storm hill","kind":"site","lon":34.6,"lat":40,"source":"oracle","names":["Storm hill"],"periodStart":-1650,"periodEnd":-1180}"""
              )
            )
          )
          offer(Vector("period:zz_period"))
          val _ = accepted(
            world.periods.write(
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
          val events = EventsControllers(world.events, world.scope, TestComposition.eventsLimits, GeometryCodec())
          Vector(("zz_event", "A storm at the hill", -1300), ("zz_event_gone", "An event deleted later", -1250))
            .foreach { (name, label, year) =>
              advance()
              offer(Vector(s"event:$name"))
              val input = Json.obj(
                "label" -> Json.fromString(label),
                "kind" -> Json.fromString("battle"),
                "timeSpan" -> Json.obj(
                  "notBefore" -> Json.fromInt(year),
                  "notAfter" -> (if name == "zz_event" then Json.fromInt(-1290) else Json.Null)
                ),
                "placeId" -> (if name == "zz_event" then Json.fromString("zz_site") else Json.Null)
              )
              val _ = accepted(
                events.put(
                  readFromString[WireEvent.Id](writeToString(name)) -> readFromString[WireEvent.Put](
                    writeToString(input)
                  )
                )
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
          val evidence =
            EvidenceControllers(world.attestations, world.links, Live.fixed(events), TestComposition.eventsLimits)
          val _ = accepted(
            evidence.put(
              readFromString[WireAttestation.Add](
                """{"citekey":"zzalpha2001_storm","targetType":"place","targetId":"zz_site","quote":"Alpha body","charStart":0,"charEnd":10}"""
              )
            )
          )
          addQueue(world, QueueItem.List.Tasks, "check the storm god")
          addQueue(world, QueueItem.List.Log, "crafted the oracle")
          addQueue(world, QueueItem.List.Acquire, "Doe, The Lost Book (1900)")
        craft(work)
        val shared = accepted(ArticleExchange(transactor(work), PostgresArticleExchange()).snapshot)
        craft(home, Some(shared))
        val workBundles = archives(work, Bundle.Instance(from, Some(Origin.Label("work"))))
        val homeBundles = archives(home, Bundle.Instance(into, None))
        val baseline = exported(workBundles)
        val initial = accepted(workBundles.read(Input(baseline)) { open =>
          Right(MergePlanner.Request(open.manifest, open.entries, Vector.empty, None, decisions))
        })
        val baselineRules = accepted(
          MergeRule.Set.of(
            Composition.dataRegistry,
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
        val initialRun = accepted(baselineRules.materialized(initial, accepted(baselineRules.detached(initial))))
        val ledger = initialRun.runs.runs
          .flatMap(_.foreign)
          .map(row =>
            row.foreign -> MergePlanner.LedgerEntry(row.uid, BundlePlan.Ledger(row.foreignRev, Some(row.rev)))
          )
          .toMap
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
        val noteSteps = DataOracle.steps.filter(_.answer == "data/notes.txt")
        noteSteps.zip(noteSteps.drop(1).map(Some(_)) :+ None).filter(_._1.status == "same").foreach {
          (step, following) =>
            val section = noted.linesIterator.toVector
              .slice(step.line - 1, following.fold(Int.MaxValue)(_.line - 1))
              .mkString("", "\n", "\n")
            assertEquals(DataOracle.replay(step)(section).map(_ => ()), Right(()), step.id)
        }
        val foundation = new MergeRule.Set.Foundation:
          def detached: Either[Problems, MergeRule.Set.Base] = home.identities
            .snapshot(None)
            .map(state =>
              MergeRule.Set.Base(
                Bundle.Instance(into, None),
                Map.empty,
                ledger,
                state.tombstones.map(_.record).toSet,
                Set.empty,
                Map.empty,
                Vector.empty
              )
            )
        val snapshots = accepted(MergeRule.Set.of(Composition.dataRegistry, bindings(home), foundation))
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
        val names = Vector(home, work)
          .flatMap(world => accepted(sources(world).citekeys).map(key => accepted(sources(world).get(key))))
          .map(row => row.uid.shown -> s"source:${row.citekey.shown}")
          .toMap ++ Vector(home, work)
          .flatMap(world => accepted(articles(world).every))
          .map(row => row.uid.shown -> s"article:${row.slug.shown}")
          .toMap ++ Map(from.shown -> "instance:work", into.shown -> "instance:home")
        val heading = "# the plan"
        val lines = DataOracle.resource("data/merge.txt").linesIterator.toVector
        val golden = lines.drop(lines.indexOf(heading) + 1).takeWhile(!_.startsWith("# ")).mkString("\n")
        assertEquals(result.ok, WireBundle.Ok.passed)
        assert(result.template.shown.contains("resolve:"))
        val fields = DataOracle.json(writeToString(result)).asObject.getOrElse(fail("wire plan object"))
        val projected: Json =
          Json.Obj(JsonObject(fields.fields.filterNot((name, _) => Set("template", "ok")(name)).map {
            case ("planHash", _) => "planHash" -> Json.fromString("DIGEST")
            case other           => other
          }))
        val expected = DataOracle.json(golden)
        assertEquals(DataOracle.array(projected, "info"), DataOracle.array(expected, "info"), writeToString(projected))
        val complete = DomainPlanOracle.optionals(actual = projected, expected = expected)
        val questions = result.issues.map { issue =>
          val label = issue.right.orElse(issue.left).map(_.label.shown).getOrElse(fail("unlabelled data issue"))
          issue.id.shown -> s"${issue.id.shown.take(1)}-issue:$label"
        }.toMap
        val actual = OracleAnswer(names ++ questions).of(200, writeToString(complete)).drop(4)
        assertEquals(actual, golden.stripSuffix("\n"), heading + "\n" + MergeOracleView.rows(core).mkString("\n"))
        val block = s"$heading\n$actual\n"
        assertEquals(
          DataOracle.replaySection(answer = "data/merge.txt", heading = heading, actual = block),
          Right(block)
        )
        assertEquals(planned(Some(resolution)).planHash, result.planHash)
        assertEquals(exported(workBundles) -> exported(homeBundles), before)
      }
    }

  final private class Input(bytes: Vector[Byte]) extends Bundle.Input:
    private val pending = AtomicReference(bytes)
    def next(): Either[Problems, Option[Vector[Byte]]] =
      val before = pending.get()
      if before.isEmpty then Right(None)
      else
        val part = before.take(128)
        pending.set(before.drop(part.size))
        Right(Some(part))
