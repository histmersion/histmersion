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
import sttp.model.Method

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.{Locale, Random, UUID}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}

import scala.concurrent.duration.Duration as ScalaDuration

final class DataMergePlanReplaySuite extends FunSuite:
  import CatalogueContributionSuite.{fixture, Twin, World}

  override val munitTimeout: ScalaDuration = ScalaDuration(5, "min")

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
        TestDatabase.scripted(
          suite = "m8_data_plan_work",
          script = s"UPDATE places SET updated_at = '${moment.get().toString}' WHERE id = 'zz_site';"
        )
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
                  DataWorkHarness.Call.plain(Method.POST, "/api/bundle"),
                  DataWorkHarness.Call.plain(Method.POST, s"/api/bundle?since=${shared.toString}")
                )
              )
              val digests = exported.map(answer => DataOracle.text(DataOracle.json(answer.text), "sha256"))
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
              val dump = DataOracle.text(DataOracle.json(worked(12).text), "file")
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
              val leftOut = Composition.dataRegistry.backups.flatMap(_._2.rowsLeftOut).map(_.shown).toSet
              val restoredIds = Ids(clock, Random(31L))
              val restoring =
                fixture(Twin.Postgres, fixtureSite.modify(_.ids).setTo(restoredIds), "m8_data_plan_restored") {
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
                fixture(Twin.Postgres, fixtureSite.modify(_.ids).setTo(copyIds), s"m8_data_plan_$name") { copy =>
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
              val (copyAnswers, copyHere, copyRows) = copied(name = "copy", seed = 23, after = Vector.empty)
              val (fixedAnswers, _, _) = copied(
                name = "fixed",
                seed = 29,
                after = Vector(DataWorkHarness.Call.plain(Method.POST, "/api/lint/fix"))
              )
              val masters = DataReplay.requests("DataOracleSuite")
              val masterWhole = DataReplay.expected(masters(2)).body
              val masterSince = DataReplay.expected(masters(3)).body
              moment.set(copying)
              val fromMaster = copied(name = "master", seed = 23, after = Vector.empty, bundles = Vector(masterWhole))
              val sinceStart = moment.get()
              val nextSince = copied(
                name = "next_since",
                seed = 37,
                after = Vector.empty,
                bundles = Vector(worked(14).body, worked(15).body)
              )
              moment.set(sinceStart)
              val masterSinceCopy = copied(
                name = "master_since",
                seed = 37,
                after = Vector.empty,
                bundles = Vector(masterWhole, masterSince)
              )
              val crossRead = (masterWhole, fromMaster, nextSince, masterSinceCopy)
              (worked, restoring, copyAnswers, copyHere, copyRows, fixedAnswers, crossRead)
            })
          val (exchanges, (restoredAnswer, sameAsWork), copyAnswers, copyHere, copyRows, fixedAnswers, crossRead) =
            replayed
          val bundleAnswer = DataOracle.resource("data/bundle.txt")
          val sinceHeading = "# work, since the shared history\n"
          val bundleNames = BundleListing.names(exchanges(14).body, "work")
          val compared = Vector.newBuilder[(String, String, String)]
          def compare(name: String, actual: String, expected: String): Unit =
            val _ = compared.addOne((name, actual, expected))
          compare(
            name = "bundle",
            actual = "# work, whole\n" + BundleListing.listed(exchanges(14).body, bundleNames) + sinceHeading +
              BundleListing.listed(exchanges(15).body, bundleNames),
            expected = bundleAnswer
          )
          val dumpDigest = "\"sha256\" : \"[0-9a-f]{64}\"".r
          val dumpName = "histmersion-\\d{8}T\\d{6}Z\\.dump".r
          val backupBlock = exchanges
            .slice(10, 14)
            .map(exchange =>
              dumpName.replaceAllIn(
                dumpDigest.replaceAllIn(recorded(exchange.text, Map.empty), "\"sha256\" : \"DIGEST\""),
                "histmersion-STAMP.dump"
              )
            )
            .mkString("# backups\n", "\n", "\n")
          val backupSteps = DataOracle.steps.filter(_.answer == "data/backup.txt")
          compare(
            name = "backups",
            actual = backupBlock,
            expected = DataOracle.block(backupSteps(0), backupSteps.lift(1))
          )
          val restoredBlock =
            dumpName.replaceAllIn(
              s"# restored\n${recorded(restoredAnswer(0).text, Map.empty)}\n",
              "histmersion-STAMP.dump"
            )
          compare(
            name = "restored",
            actual = restoredBlock,
            expected = DataOracle.block(backupSteps(1), backupSteps.lift(2))
          )
          compare(
            name = "restored rows",
            actual = s"# every row of the restored database is work's: $sameAsWork\n",
            expected = DataOracle.block(backupSteps(2), None)
          )
          compare(
            name = "import result",
            actual = s"# the result\n${recorded(copyAnswers(0).text, bundleNames)}\n",
            expected = DataOracle.block(
              DataOracle.steps.filter(_.answer == "data/import.txt")(0),
              DataOracle.steps.filter(_.answer == "data/import.txt").lift(1)
            )
          )
          val importNames = bundleNames ++ Map(
            copyHere -> "instance:copy",
            DataOracle.digest(exchanges(14).body.toArray) -> "BUNDLE-WHOLE"
          )
          val importSteps = DataOracle.steps.filter(_.answer == "data/import.txt")
          importSteps.filter(_.kind == "table").foreach { step =>
            val table = step.heading.stripPrefix("## ").takeWhile(_ != ' ')
            compare(
              name = step.id,
              actual = BundleImportRows.section(table, copyRows.getOrElse(table, Vector.empty), importNames),
              expected = DataOracle.block(step, importSteps.lift(importSteps.indexOf(step) + 1))
            )
          }
          val lintSteps = DataOracle.steps.filter(_.answer == "data/lint.txt")
          compare(
            name = "safe fixes",
            actual =
              s"# the safe fixes on a copy\n${fixedAnswers.lift(1).fold("missing")(answer => recorded(answer.text, Map.empty))}\n",
            expected = DataOracle.block(lintSteps(1), None)
          )
          val results = compared.result()
          val differing = results.filter((_, actual, expected) => actual != expected)
          assertEquals(
            differing.map(_._1),
            DataMergePlanReplaySuite.harnessDifferences,
            differing.map((name, actual, _) => s"== $name\n$actual").mkString("\n")
          )
          def differs(name: String): (String, String) =
            differing.find(_._1 == name).map((_, actual, expected) => actual -> expected).getOrElse(fail(name))
          val (restoredActual, restoredExpected) = differs("restored")
          assertEquals(
            restoredActual.replace("\"schemaVersion\" : \"117\"", "\"schemaVersion\" : \"116\""),
            restoredExpected
          )
          val (undatedActual, undatedExpected) = differs("data/import.txt:293")
          assertEquals(undatedExpected, "## site_undated_build 0 rows\n")
          assert(undatedActual.startsWith("## site_undated_build 1 rows\n"), undatedActual)
          val (resultActual, resultExpected) = differs("import result")
          assertEquals(resultActual.replace("  \"ok\" : true,\n", ""), resultExpected)
          val (historyActual, historyExpected) = differs("data/import.txt:204")
          assertEquals(historyActual.replace(" 8 rows", " 7 rows"), historyExpected)
          val (mergeActual, mergeExpected) = differs("data/import.txt:263")
          assert(!mergeActual.contains("\"mergeId\""), mergeActual)
          assert(mergeExpected.contains("\"mergeId\" : null"), mergeExpected)
          val actualMerge = DataOracle.json(mergeActual.linesIterator.drop(1).next())
          val expectedMerge = DataOracle.json(mergeExpected.linesIterator.drop(1).next())
          val importedMerge = Json.Obj(JsonObject(actualMerge.asObject.getOrElse(fail("merge row")).fields.map {
            case ("report", Json.Obj(fields)) =>
              "report" -> Json.Obj(JsonObject(fields.fields :+ ("mergeId" -> Json.Null)))
            case field => field
          }))
          assertEquals(OracleAnswer.sorted(importedMerge), OracleAnswer.sorted(expectedMerge))
          def weights(block: String): Map[String, Int] = block.linesIterator
            .drop(1)
            .map(DataOracle.json)
            .toVector
            .groupMapReduce(row => DataOracle.text(row, "grp"))(row =>
              DataOracle.field(row, "weight").asNumber.flatMap(_.toInt).getOrElse(fail("map weight"))
            )(_ + _)
          val (mapActual, mapExpected) = differs("data/import.txt:220")
          assertEquals(weights(mapActual), weights(mapExpected).map((group, weight) => group -> (weight - 1)))
          val (masterWhole, (masterAnswers, masterHere, masterRows), nextSince, masterSince) = crossRead
          val (nextSinceAnswers, nextSinceHere, nextSinceRows) = nextSince
          val (masterSinceAnswers, masterSinceHere, masterSinceRows) = masterSince
          assertEquals(
            (masterAnswers ++ nextSinceAnswers ++ masterSinceAnswers).map(_.status),
            Vector.fill(5)(200),
            (masterAnswers ++ nextSinceAnswers ++ masterSinceAnswers).map(_.text).mkString("\n")
          )
          val masterDigests = BundleListing.names(masterWhole, "work").filter(_._2 == "instance:work") ++ Map(
            masterHere -> "instance:copy",
            masterSinceHere -> "instance:copy",
            DataOracle.digest(masterWhole.toArray) -> "BUNDLE-WHOLE",
            DataOracle.digest(exchanges(15).body.toArray) -> "BUNDLE-SINCE",
            DataOracle.digest(DataReplay.expected(DataReplay.requests("DataOracleSuite")(3)).body.toArray) ->
              "BUNDLE-SINCE"
          )
          val sinceNames = importNames ++ masterDigests ++ Map(nextSinceHere -> "instance:copy")
          def readAlike(
              left: Map[String, Vector[String]],
              right: Map[String, Vector[String]],
              names: Map[String, String]
          ): Vector[String] =
            val listed = importSteps.filter(_.kind == "table").map(_.heading.stripPrefix("## ").takeWhile(_ != ' '))
            val logged = Composition.dataRegistry.backups.flatMap(_._2.rowsLeftOut).map(_.shown).toSet
            (left.keySet ++ right.keySet).toVector.sorted
              .filterNot(logged)
              .filter(table =>
                if listed.contains(table) then
                  BundleImportRows.section(table, left.getOrElse(table, Vector.empty), names) !=
                    BundleImportRows.section(table, right.getOrElse(table, Vector.empty), names)
                else left.get(table) != right.get(table)
              )
          assertEquals(
            recorded(masterAnswers(0).text, importNames ++ masterDigests),
            recorded(copyAnswers(0).text, importNames ++ masterDigests)
          )
          assertEquals(
            readAlike(left = masterRows, right = copyRows, names = importNames ++ masterDigests),
            Vector.empty
          )
          assertEquals(
            masterSinceAnswers.map(answer => recorded(answer.text, sinceNames)),
            nextSinceAnswers.map(answer => recorded(answer.text, sinceNames))
          )
          assertEquals(readAlike(left = masterSinceRows, right = nextSinceRows, names = sinceNames), Vector.empty)
          val credited =
            DataOracle.steps.filter(step => DataMergePlanReplaySuite.harnessCredited(step) && step.status == "same")
          credited.foreach { step =>
            val block = step.answer match
              case "data/bundle.txt" =>
                val lines = results.find(_._1 == "bundle").fold("")(_._2).linesIterator.toVector
                val steps = DataOracle.steps.filter(_.answer == step.answer)
                val end = steps.lift(steps.indexOf(step) + 1).fold(lines.size)(_.line - 1)
                lines.slice(step.line - 1, end).mkString("", "\n", "\n")
              case "data/backup.txt" if step.line == 1 => results.find(_._1 == "backups").fold("")(_._2)
              case "data/backup.txt"                   => results.find(_._1 == "restored rows").fold("")(_._2)
              case "data/lint.txt"                     => results.find(_._1 == "safe fixes").fold("")(_._2)
              case _ if step.kind == "table"           => results.find(_._1 == step.id).fold("")(_._2)
              case _                                   => "# the rows\n"
            assertEquals(DataOracle.replay(step)(block), Right(block), step.id)
          }
          assertEquals(credited.size, 157)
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
          def unmade(value: Json): Json = value.asObject.fold(value) { found =>
            val empty = found("files").flatMap(_.asNumber).flatMap(_.toInt).contains(0) &&
              found("exists").flatMap(_.asBoolean).contains(true)
            if !empty then value
            else
              Json.Obj(JsonObject(found.fields.map {
                case ("exists", _)                  => "exists" -> Json.fromBoolean(false)
                case (key @ ("files" | "bytes"), _) => key -> Json.Null
                case field                          => field
              }))
          }
          val unmadeEntries = entries.map(unmade)
          val emptyMade = entries.zip(unmadeEntries).count((made, left) => writeToString(made) != writeToString(left))
          assertEquals(emptyMade, 5)
          val asMaster = Json.Obj(JsonObject(storage.asObject.getOrElse(fail("no storage")).fields.map {
            case ("entries", _) => "entries" -> Json.fromValues(unmadeEntries)
            case field          => field
          }))
          val kept = writeToString[Json](
            Json.Obj(
              JsonObject(
                Vector("counts" -> DataOracle.field(about, "counts"), "jobs" -> DataOracle.field(about, "jobs"))
                  :+ ("storage" -> asMaster)
              )
            )
          ).replace(temporary, "TMP")
            .replace("\"" + volume.getOrElse(fail("no volume measured")) + "\"", "\"VOLUME\"")
            .replace(entry(key = "database", field = "detail"), "histmersion_s6o_work_test")
          val storageStep = DataOracle.steps.filter(_.answer == "data/storage.txt")
          assertNoDiff(
            tablesByName(recorded(kept, Map.empty)),
            tablesByName(DataOracle.block(storageStep(0), None)),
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

  private def tablesByName(answer: String): String =
    val report = DataOracle.json(answer)
    val storage = DataOracle.field(report, "storage")
    val byName = DataOracle.array(storage, "tables").sortBy(DataOracle.text(_, "name"))
    def replaced(record: Json, name: String, value: Json): Json =
      Json.Obj(JsonObject(record.asObject.fold(Vector.empty)(_.fields.toVector).map {
        case (`name`, _) => name -> value
        case field       => field
      }))
    val normal = replaced(
      record = report,
      name = "storage",
      value = replaced(record = storage, name = "tables", value = Json.fromValues(byName))
    )
    OracleAnswer.laidOut(OracleAnswer.sorted(normal)) + "\n"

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
  def harnessDifferences: Vector[String] = Vector(
    "restored",
    "import result",
    "data/import.txt:204",
    "data/import.txt:220",
    "data/import.txt:263",
    "data/import.txt:293"
  )
  def harnessCredited(step: DataOracle.Step): Boolean = step.answer match
    case "data/bundle.txt" => true
    case "data/backup.txt" => step.line == 1 || step.line == 55
    case "data/import.txt" => step.line != 1 && !harnessDifferences.contains(step.id)
    case "data/lint.txt"   => step.line == 330
    case _                 => false
  def proposed: Set[String] = Set("flyway_schema_history", "jobs", "map_changes", "merges")
  def mapGroups: Map[String, String] = Map(
    "source" -> "corpus",
    "finding" -> "corpus",
    "asset" -> "media",
    "attestation" -> "events",
    "event" -> "events",
    "place" -> "places"
  )
