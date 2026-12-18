package com.histmersion
package server

import api.data.exchange.{Bundle as WireBundle, Merge, MergeHistory as WireHistory}
import api.kernel.Markdown
import api.library.Citekey as WireCitekey
import api.library.sources.{Patch as WirePatch, Put as WirePut}
import api.research.articles.{Article as WireArticle, Slug as WireSlug}
import domain.automation.goals.{GoalService, PostgresGoalRepository, StoredGoal}
import domain.automation.subjects.Goal
import domain.automation.worklists.{MergeFollowUps, PostgresQueueRepository, QueueItem, QueueService}
import domain.catalogue.events.Event as CatalogueEvent
import domain.catalogue.evidence.Attestation
import domain.catalogue.gazetteer.{
  FindingCheckService,
  GazetteerService,
  PostgresFindingCheckRepository,
  PostgresGazetteerRepository
}
import domain.catalogue.periods.{Dataset, HistoricalPeriod}
import domain.catalogue.places.{
  Place,
  PlaceCheckService,
  PlaceExchange,
  PlaceScopeService,
  PostgresPlaceCheckRepository,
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
import domain.library.checks.{CheckService, PostgresCheckRepository}
import domain.library.citations.{Articles, CitationService, Cited, PostgresEdgeRepository}
import domain.library.findings.{Finding, FindingService, PostgresFindingRepository}
import domain.library.formatting.MarkdownParser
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
import domain.media.assets.{
  Asset,
  AssetRepo,
  AssetService,
  Bytes,
  LicenceCheck,
  Mime,
  Name,
  NewFigure,
  PostgresLicenceCheck
}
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
import util.database.{Instance, Schema, SharedMemory, TestDatabase, Writes}
import util.identity.{Ids, Origin, OriginService, PostgresOriginRepository, Record, Tombstone}
import util.jobs.{JobsControllers, JobService, MergeApplyRuns, PostgresJobRepository}
import util.runtime.{Live, Scope}
import util.settings.Access
import util.storage.{Content, Files, Key, Location, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import sttp.model.Method

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.{Locale, Random, UUID}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}

final class DataMergePlanReplaySuite extends FunSuite:
  import CatalogueContributionSuite.{fixture, Twin, World}

  private val codec = BundleEncoding.withManifests(ManifestEncoding())
  private val shortToken = "(?<![\\w-])[a-f0-9]{8}(?![\\w-])".r
  private val planToken = "(?<=plan )[a-f0-9]{8}\\b".r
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
  private def related(storm: String): String =
    storm.replaceFirst(
      "\nsuperseded_by: null\n",
      "\nsuperseded_by: null\nrelations:\n- kind: references\n  to: zzbeta2005_hittites\n- kind: references\n" +
        "  to: zzunknown1900_lost\n"
    )

  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)
  private def key(value: String): Citekey = readFromString[Citekey](writeToString(value))
  private def slug(value: String): Slug = Slug
    .parsed(Slug.Asked.lift.carried(readFromString[WireSlug](writeToString(value))))
    .fold(error => fail(error.toString), identity)

  test("the mixed data apply matches master through owner writes and a persistent job"):
    replay(inject = false)

  test("the mixed data apply refuses an unexpected referrer edit and retries atomically"):
    replay(inject = true)

  private def replay(inject: Boolean): Unit =
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
    given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Internal))
    val replayIds = AtomicReference(Map.empty[String, UUID])
    def replayId(name: String): UUID =
      replayIds.get().getOrElse(name, UUID.nameUUIDFromBytes(name.getBytes(UTF_8)))
    def uid[E](name: String): Id[E] = Id.of[E](replayId(name))
    val moment = AtomicReference(Instant.parse("2026-01-02T03:04:05Z"))
    val clock = new Clock:
      def instant(): Instant = moment.get()
      def getZone(): ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
    val offered = AtomicReference(Vector.empty[UUID])
    val unexpected = AtomicBoolean(false)
    val ids = new IdSource:
      def next[E](): Id[E] = Id.of[E](offered.getAndUpdate(_.drop(1)).headOption.getOrElse(fail("missing replay id")))
    def offer(names: Vector[String]): Unit =
      offered.set(names.map(replayId))
    val fixtureSite = Samples.site.modify(_.clock).setTo(clock).modify(_.ids).setTo(ids)
    fixture(Twin.Postgres, fixtureSite, "m8_data_plan_work") { work =>
      fixture(Twin.Postgres, fixtureSite, "m8_data_plan_home") { home =>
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
        def sources(world: World^): SourceService = SourceService(
          transactor(world),
          PostgresSourceRepository(),
          site,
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
        val requests = DataReplay.requests("DataOracleSuite")
        val identities = Vector(0, 2).flatMap { index =>
          accepted(workBundles.read(Input(DataReplay.expected(requests(index)).body)) { opened =>
            Right(opened.entries.flatMap { entry =>
              val fields = Map(
                "entities/sources.ndjson" -> ("source:", "citekey"),
                "entities/findings.ndjson" -> ("finding:", "id"),
                "entities/articles.ndjson" -> ("article:", "slug"),
                "entities/goals.ndjson" -> ("goal:", "slug"),
                "entities/places.ndjson" -> ("place:", "id"),
                "entities/periods.ndjson" -> ("period:", "id"),
                "entities/events.ndjson" -> ("event:", "id"),
                "entities/assets.ndjson" -> ("asset:", "name"),
                "entities/attestations.ndjson" -> ("attestation:", "targetId"),
                "entities/queue.ndjson" -> ("queue:", "text")
              )
              val value = DataOracle.json(entry.payload.shown)
              if entry.name.shown == "entities/aliases.ndjson" then
                Some(
                  ("source:" + DataOracle.text(value, "alias")) -> UUID.fromString(DataOracle.text(value, "sourceUid"))
                )
              else
                fields.get(entry.name.shown).map { (prefix, field) =>
                  val label = DataOracle.text(value, field).replace('#', ':')
                  (prefix + label) -> UUID.fromString(DataOracle.text(value, "uid"))
                }
            })
          })
        }
        replayIds.set(identities.toMap)
        val versionIds = accepted(workBundles.read(Input(DataReplay.expected(requests(2)).body)) { opened =>
          Right(
            opened.entries
              .filter(_.name == Kind.ArticleVersion.entry)
              .map { entry =>
                UUID.fromString(DataOracle.text(DataOracle.json(entry.payload.shown), "uid")).toString
              }
              .sorted
          )
        })
        assertEquals(versionIds.size, 4)
        val literals = versionIds.map(id => s"'$id'").mkString(",")
        TestDatabase.scripted(
          suite = "m8_data_plan_work",
          script = s"""CREATE FUNCTION public.m8_article_version_uid() RETURNS uuid LANGUAGE SQL VOLATILE AS
                      $$$$ SELECT (ARRAY[$literals]::uuid[])[(SELECT count(*)::int + 1 FROM article_versions)] $$$$;
                      ALTER TABLE article_versions ALTER COLUMN uid SET DEFAULT public.m8_article_version_uid();"""
        )
        craft(work)
        val baseline = exported(workBundles)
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
        val importing = ImportWiring.database(
          transactor(home),
          home.transaction,
          Composition.dataRegistry,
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
        val storm = noteSteps.zip(noteSteps.drop(1)).collectFirst {
          case (step, following) if step.id == "data/notes.txt:1" => DataOracle.block(step, Some(following))
        }
        val inserted = storm.fold(0)(block => related(block).linesIterator.size - block.linesIterator.size)
        assertEquals(inserted, 5)
        def placed(line: Int): Int = if line > 1 then line + inserted else line
        noteSteps.zip(noteSteps.drop(1).map(Some(_)) :+ None).filter(_._1.status == "same").foreach {
          (step, following) =>
            val section = noted.linesIterator.toVector
              .slice(placed(step.line) - 1, following.fold(Int.MaxValue)(next => placed(next.line) - 1))
              .mkString("", "\n", "\n")
            if step.id == "data/notes.txt:1" then
              assertEquals(section, related(DataOracle.block(step, following)), step.id)
            else assertEquals(DataOracle.replay(step)(section).map(_ => ()), Right(()), step.id)
        }
        if !inject then
          val workSettings = work.database.getOrElse(fail("database replay"))
          val exchanges = TestDatabase.opened(workSettings, Instance.Holder("m8-data-work-http")) { database =>
            accepted(Files.temporary(Location.Scratch) {
              val directory = summon[Files]
              val _ = accepted(
                directory.write(Key("cache/histmersion/gazetteer/extract.ndjson"), Content.utf8("{}\n"))
              )
              val layout = DataWorkHarness.Layout(directory.path(Key.Root))
              val library = sources(work)
              val settings = LibraryOracleServer.settings
              val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
              val bundles = BundleWiring.live(
                Live.fixed(bundleSettings.modify(_.directory).setTo(layout.bundles)),
                Live.fixed(decisions),
                Composition.dataRegistry,
                bindings(work),
                origin(work),
                transactor(work),
                work.transaction,
                Schema.Version("116"),
                Permit(),
                clock,
                library,
                AssessmentService(transactor(work), PostgresAssessmentRepository(), clock),
                Files.inMemory(Location.IngestOriginals),
                Body.Length(4096),
                Bytes.Limit(10485760),
                GazetteerService.ToleranceKm(10d),
                Carried.Site(clock, ids, from)
              )
              val citations = CitationService(
                transactor(work),
                PostgresEdgeRepository(),
                CitationService.Site(library, Articles.none, Cited.Graph.Depth(1), Cited.Graph.Depth(3))
              )
              val composition = TestComposition(
                LibraryOracleServer.bundled,
                Vector(loopback),
                TestComposition.owner,
                articles = articles(work),
                jobService = Some(JobService(transactor(work), PostgresJobRepository(), clock, Ids(clock, Random(5)))),
                dataRoots = DataWorkHarness.stores(layout),
                physicalStats = database.maintenance,
                backupWiring = Some(DataWorkHarness.backups(layout, workSettings, clock)),
                bundleWiring = Some(bundles),
                discovery = DataWorkHarness.discovery(layout)
              ).serving(
                sources = library,
                findings = FindingService(transactor(work), PostgresFindingRepository(), library),
                citations = citations,
                storedSourceChecks = Some(
                  CheckService(
                    transactor(work),
                    PostgresCheckRepository(),
                    CheckService.Site(
                      library,
                      LibraryOracleServer.checks.suggestions,
                      settings.reindexChars,
                      MarkdownParser.tables
                    )
                  )
                ),
                storedLicences = Some(LicenceCheck(transactor(work), PostgresLicenceCheck())),
                storedFindingChecks = Some(
                  FindingCheckService(
                    transactor(work),
                    PostgresFindingCheckRepository(),
                    PostgresGazetteerRepository(),
                    TestComposition.findingCheckSettings,
                    clock
                  )
                ),
                storedPlaceChecks = Some(
                  PlaceCheckService(
                    transactor(work),
                    PostgresPlaceCheckRepository(),
                    TestComposition.placeCheckSettings,
                    clock
                  )
                ),
                places = work.places,
                periods = work.periods,
                gazetteer = work.gazetteer,
                events = work.events,
                placeScope = work.scope,
                attestations = work.attestations,
                eventLinks = work.links,
                log = DataWorkHarness.log(layout, database, clock)
              )
              DataWorkHarness.sent(
                composition,
                Vector(
                  Method.POST -> "/api/bundle",
                  Method.POST -> "/api/bundle?since=2026-01-02T03:04:05Z",
                  Method.GET -> "/api/lint"
                ) ++ Vector("zzalpha2001_storm", "zzbeta2005_hittites", "zzgamma1903_prolegomena", "zzdelta2020_new")
                  .map(name => Method.GET -> s"/api/sources/$name/export") ++
                  Vector("zz_storm", "zz_kingdom").map(name => Method.GET -> s"/api/articles/$name/export") :+
                  (Method.GET -> "/api/about")
              )
            })
          }
          assertEquals(exchanges.map(_.status), Vector.fill(10)(200), exchanges.map(_.text).mkString("\n"))
          val lintStep = DataOracle.steps.filter(_.answer == "data/lint.txt")
          val lintBlock = s"# every rule\n${recorded(exchanges(2).text, Map.empty)}\n"
          assertNoDiff(lintBlock, DataOracle.block(lintStep(0), lintStep.lift(1)))
          assertEquals(
            DataOracle.replaySection(answer = "data/lint.txt", heading = "# every rule", actual = lintBlock),
            Right(lintBlock)
          )
          val about = DataOracle.json(exchanges(9).text)
          val storage = DataOracle.field(about, "storage")
          val entries = DataOracle.array(storage, "entries")
          def entry(key: String, field: String): String = entries
            .find(value => DataOracle.text(value, "key") == key)
            .map(value => DataOracle.text(value, field))
            .getOrElse(fail(s"no storage entry $key"))
          val temporary = entry(key = "backups", field = "path").stripSuffix("/work-backups")
          val volume = DataOracle.array(storage, "volumes").headOption.map(DataOracle.text(_, "id"))
          val kept = writeToString[Json](
            Json.Obj(
              JsonObject(
                Vector("counts", "jobs", "storage").map(name => name -> DataOracle.field(about, name))
              )
            )
          ).replace(temporary, "TMP")
            .replace("\"" + volume.getOrElse(fail("no volume measured")) + "\"", "\"VOLUME\"")
            .replace(entry(key = "database", field = "detail"), "histmersion_s6o_work_test")
          val storageStep = DataOracle.steps.filter(_.answer == "data/storage.txt")
          val logRowsLarger = DataOracle
            .block(storageStep(0), None)
            .replace("\"name\" : \"articles\"", "\"name\" : \"ARTICLES\"")
            .replace("\"name\" : \"log_events\"", "\"name\" : \"articles\"")
            .replace("\"name\" : \"ARTICLES\"", "\"name\" : \"log_events\"")
          assertNoDiff(
            recorded(kept, Map.empty) + "\n",
            logRowsLarger,
            writeToString(DataOracle.field(storage, "tables"))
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
          Composition.dataRegistry,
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
          TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition.authorizer,
          Writes.open,
          ServerAnswers(),
          clock,
          JobsControllers.info
        )
        val database = home.database.getOrElse(fail("database row replay"))
        def mapChanges: Vector[(Int, String)] = TestDatabase
          .contents(database, Set("spatial_ref_sys"))
          .getOrElse("map_changes", Vector.empty)
          .map(DataOracle.json)
          .map(row =>
            DataOracle.field(row, "id").asNumber.flatMap(_.toInt).getOrElse(fail("map change id")) ->
              DataOracle.text(row, "grp")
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
        val expectedApply = lines.drop(lines.indexOf("# applied") + 1).takeWhile(!_.startsWith("# ")).mkString("\n")
        val goldenApply = DataOracle.field(DataOracle.json(expectedApply), "result")
        assertEquals(
          OracleAnswer(names ++ questions)
            .of(200, writeToString(applied).replace(applied.planHash.shown, "DIGEST"))
            .drop(4)
            .replace("histmersion-20260102T030405Z.dump", "histmersion-STAMP.dump"),
          OracleAnswer.laidOut(OracleAnswer.sorted(goldenApply)),
          writeToString(applied)
        )
        val jobFields = DataOracle.json(writeToString(job)).asObject.getOrElse(fail("apply job object"))
        val timed: Json = Json.Obj(JsonObject(jobFields.fields.map {
          case ("elapsedMs", _) => "elapsedMs" -> Json.fromString("N")
          case other            => other
        }))
        val exact = OracleAnswer(names ++ questions + (uploaded.sha256.shown -> "BUNDLE-WHOLE"))
          .of(
            200,
            writeToString(DomainPlanOracle.optionals(actual = timed, expected = DataOracle.json(expectedApply)))
              .replace(job.planHash.shown, "DIGEST")
          )
          .drop(4)
          .replace("histmersion-20260102T030405Z.dump", "histmersion-STAMP.dump")
        assertEquals(exact, expectedApply.stripSuffix("\n"))
        val appliedBlock = s"# applied\n$exact\n"
        assertEquals(
          DataOracle.replaySection(answer = "data/merge.txt", heading = "# applied", actual = appliedBlock),
          Right(appliedBlock)
        )
        val history = HistoryControllers(
          History(transactor(home), PostgresHistoryRepository(), home.historical.names),
          Live.fixed(
            History
              .Settings(listLimit = Bundle.PageSize(100), ledgerLimit = Bundle.PageSize(1000), History.Characters(80))
          ),
          ServerAnswers()
        )
        val historicalNames = identities.map { (name, id) =>
          val label =
            if name.startsWith("finding:") then name.reverse.replaceFirst(":", "#").reverse
            else if name.startsWith("asset:") then "asset:zzalpha2001_storm/" + name.stripPrefix("asset:")
            else if name.startsWith("attestation:") then
              "attestation:zzalpha2001_storm:" + name.stripPrefix("attestation:")
            else if name.startsWith("queue:") then
              val list = name match
                case "queue:crafted the oracle"                              => "log"
                case "queue:Doe, The Lost Book (1900)"                       => "acquire"
                case "queue:check the storm god" | "queue:a task work added" => "tasks"
                case _                                                       => fail(name)
              s"queue:$list:${name.stripPrefix("queue:")}"
            else name
          id.toString -> label
        }.toMap ++ names ++ questions ++ core.tombstones.map(row =>
          row.record.shown -> s"tombstone:${row.kind.shown}"
        ) ++ Map(
          uploaded.sha256.shown -> "BUNDLE-WHOLE",
          initialImport.digest.shown -> "BUNDLE-FIRST"
        )
        def compared(heading: String, body: String): Unit =
          val golden =
            lines.drop(lines.indexOf(heading) + 1).takeWhile(!_.startsWith("# ")).mkString("\n").stripSuffix("\n")
          val completed = DomainPlanOracle.optionals(actual = DataOracle.json(body), expected = DataOracle.json(golden))
          val actual = recorded(writeToString(completed), historicalNames)
          assertEquals(actual, golden, heading)
          val block = s"$heading\n$actual\n"
          assertEquals(
            DataOracle.replaySection(answer = "data/merge.txt", heading = heading, actual = block),
            Right(block)
          )
        compared(
          heading = "# merges",
          body = writeToString(accepted(history.list(None)))(using WireHistory.Info.listingJson)
        )
        val reference =
          readFromString[WireHistory.Reference](writeToString(applied.mergeId.getOrElse(fail("merge id"))))
        compared(heading = "# the merge", body = writeToString(accepted(history.show(reference))))
        compared(
          heading = "# the ledger",
          body = writeToString(accepted(history.ledger(WireHistory.Query(uid = None, merge = None, limit = None))))
        )
        val stored = BundleImportRows.spatialRows(database, TestDatabase.contents(database, Set.empty)) ++
          Map("spatial_ref_sys" -> BundleImportRows.referenceRows(database))
        val rowNames = historicalNames ++ stored.getOrElse("queue_items", Vector.empty).map(DataOracle.json).map { row =>
          DataOracle.text(row, "uid") -> s"queue:${DataOracle.text(row, "list")}:${DataOracle.text(row, "text")}"
        }
        val steps = DataOracle.steps.filter(_.answer == "data/merge.txt")
        def tableOf(step: DataOracle.Step): String = step.heading.stripPrefix("## ").takeWhile(_ != ' ')
        def section(step: DataOracle.Step, expected: String, rows: Vector[String]): String =
          val header = s"## ${tableOf(step)} ${rows.size} rows"
          if step.heading.contains(", ") then s"$header, ${DataOracle.digest(rows.mkString("\n")).take(16)}\n"
          else if expected.linesIterator.size == 1 then s"$header\n"
          else header + "\n" + rows.mkString("", "\n", if rows.isEmpty then "" else "\n")
        def actualRows(table: String): Vector[Json] =
          stored
            .getOrElse(table, Vector.empty)
            .map(row => OracleAnswer.sorted(DataOracle.json(recorded(row, rowNames))))
        def expectedRows(expected: String): Vector[Json] =
          expected.linesIterator.drop(1).map(DataOracle.json).toVector
        val tables = steps.zipWithIndex.filter(_._1.kind == "table").map { (step, index) =>
          (step, DataOracle.block(step, steps.lift(index + 1)))
        }
        val mismatches =
          tables.filterNot((step, _) => DataMergePlanReplaySuite.proposed(tableOf(step))).flatMap { (step, expected) =>
            val table = tableOf(step)
            val actual = section(step, expected, actualRows(table).map(BundleImportRows.compact).sorted)
            Option
              .when(!stored.contains(table) || actual != expected)(
                s"$table (present: ${stored.contains(table)})\nexpected: $expected\nactual: $actual"
              )
              .orElse(DataOracle.replay(step)(actual).left.toOption)
              .toVector
          }
        if !inject then
          assert(mismatches.isEmpty, mismatches.mkString("\n\n"))
          val proposed = tables.filter((step, _) => DataMergePlanReplaySuite.proposed(tableOf(step))).toMap.map {
            (step, expected) => tableOf(step) -> expected
          }
          val history = actualRows("flyway_schema_history").map(row => DataOracle.text(row, "version"))
          assertEquals(
            section(
              tables.find((step, _) => tableOf(step) == "flyway_schema_history").fold(fail("history"))(_._1),
              proposed("flyway_schema_history"),
              history.filter(_.toInt <= 116)
            ),
            proposed("flyway_schema_history")
          )
          assertEquals(history.filter(_.toInt > 116), Vector("117"))
          assertEquals(
            actualRows("jobs").map(BundleImportRows.compact).sorted,
            expectedRows(proposed("jobs"))
              .map(row => OracleAnswer.sorted(CatalogueOracle.currentJobShape(row)))
              .map(BundleImportRows.compact)
              .sorted
          )
          val merges = actualRows("merges").map(row => DataOracle.text(row, "bundle_sha256") -> row).toMap
          assertEquals(
            expectedRows(proposed("merges"))
              .map(row =>
                DomainPlanOracle.optionals(
                  actual = merges.getOrElse(DataOracle.text(row, "bundle_sha256"), fail("merge row")),
                  expected = row
                )
              )
              .map(BundleImportRows.compact)
              .sorted,
            expectedRows(proposed("merges")).map(BundleImportRows.compact).sorted
          )
          assertEquals(merges.size, 2)
          val bumped = mapChanges.filter(_._1 > changedBefore).map(_._2)
          val changed = DataOracle
            .array(DataOracle.json(writeToString(applied)), "counts")
            .filter(count =>
              Vector("inserted", "updated", "deleted")
                .exists(name => DataOracle.field(count, name).asNumber.flatMap(_.toInt).exists(_ > 0))
            )
            .flatMap(count => DataMergePlanReplaySuite.mapGroups.get(DataOracle.text(count, "kind")))
            .toSet
          assertEquals(bumped.distinct, bumped)
          assert(changed.subsetOf(bumped.toSet), s"changed ${changed.mkString(",")}, bumped ${bumped.mkString(",")}")
          assert(
            bumped.toSet.subsetOf(expectedRows(proposed("map_changes")).map(DataOracle.text(_, "grp")).toSet),
            bumped.mkString(",")
          )
      }
    }

  private def recorded(body: String, names: Map[String, String]): String =
    val measured = Set(
      "bytes",
      "files",
      "durationMs",
      "elapsedMs",
      "tookMillis",
      "ageSeconds",
      "totalBytes",
      "freeBytes",
      "lastBackupAgeSeconds"
    )
    def fields(value: Json): Json = value match
      case Json.Obj(objectValue) =>
        Json.Obj(JsonObject(objectValue.fields.map { (name, value) =>
          val digest = name.toLowerCase(Locale.ROOT).matches(".*(rev|hash)(_?(after|before))?")
          name -> (
            if measured(name) && value.asNumber.nonEmpty then Json.fromString("N")
            else if digest && value.asString.nonEmpty then Json.fromString("DIGEST")
            else fields(value)
          )
        }))
      case Json.Arr(values) => Json.fromValues(values.map(fields))
      case other            => other
    val normal = OracleAnswer(names)
      .of(200, writeToString(fields(DataOracle.json(body))))
      .drop(4)
      .replace("histmersion-20260102T030405Z.dump", "histmersion-STAMP.dump")
    shortToken.replaceAllIn(planToken.replaceAllIn(normal, "PLAN"), "SHORT")

  test("apply normalization preserves array order and nonvolatile fields"):
    val actual = recorded("""{"elapsedMs":7,"planHash":"changing","values":[2,1],"text":"retained"}""", Map.empty)
    val expected = """{"elapsedMs":"N","planHash":"DIGEST","values":[2,1],"text":"retained"}"""
    assertEquals(OracleAnswer.sorted(DataOracle.json(actual)), OracleAnswer.sorted(DataOracle.json(expected)))
    val tokens = recorded("""{"tokens":["abcd1234","S-abcd1234","abcd1234-rest","plan abcd1234"]}""", Map.empty)
    val masked = """{"tokens":["SHORT","S-abcd1234","abcd1234-rest","plan PLAN"]}"""
    assertEquals(OracleAnswer.sorted(DataOracle.json(tokens)), OracleAnswer.sorted(DataOracle.json(masked)))

  final private class Input(bytes: Vector[Byte]) extends Bundle.Input:
    private val pending = AtomicReference(bytes)
    def next(): Either[Problems, Option[Vector[Byte]]] =
      val before = pending.get()
      if before.isEmpty then Right(None)
      else
        val part = before.take(128)
        pending.set(before.drop(part.size))
        Right(Some(part))

object DataMergePlanReplaySuite:
  def proposed: Set[String] = Set("flyway_schema_history", "jobs", "map_changes", "merges")
  def mapGroups: Map[String, String] = Map(
    "source" -> "corpus",
    "finding" -> "corpus",
    "asset" -> "media",
    "attestation" -> "events",
    "event" -> "events",
    "place" -> "places"
  )
