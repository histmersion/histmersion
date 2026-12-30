package com.histmersion
package server

import api.data.exchange.{Bundle as WireBundle, Merge as WireMerge}
import api.library.Citekey as WireCitekey
import api.library.sources.{Patch as WirePatch, Put as WirePut, Rename as WireRename}
import domain.automation.data.{AutomationExchange, AutomationProtocol}
import domain.automation.goals.GoalService
import domain.automation.worklists.{PostgresQueueRepository, QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryState, WritingControllers}
import domain.library.acquisition.{AssessmentService, PostgresAssessmentRepository}
import domain.library.citations.exchange.{CitationExchange, PostgresCitationExchange}
import domain.library.data.LibraryProtocol
import domain.library.exchange.LibraryExchange
import domain.library.findings.exchange.{FindingExchange, PostgresFindingExchange}
import domain.library.sources.{Deletion, PostgresSourceRepository, Samples, Source, SourceService}
import domain.library.sources.exchange.{PostgresSourceExchange, SourceExchange}
import domain.research.articles.{ArticleService, PostgresArticleRepository, ResearchState}
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import server.data.{IdentityContribution, IdentityProtocol}
import util.data.exchange.{
  Bundle,
  BundleEncoding,
  BundlePlan,
  BundleService,
  Carried,
  ContributedBundles,
  Kind,
  ManifestEncoding,
  MergeControllers,
  MergeEncoding,
  MergePlanner,
  MergePlans,
  MergeRule,
  PlanQuestions,
  PlanRelabels,
  Resolution,
  Session,
  StoredBundles,
  YamlResolution
}
import util.data.maintenance.Permit
import util.data.registry.Registry
import util.database.{Instance, Schema, SharedMemory, TestDatabase}
import util.identity.{IdentityExchange, Origin, OriginService, PostgresIdentityExchange, Record, Tombstone}
import util.runtime.Live
import util.storage.{Files, Location, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.UUID
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

import scala.caps.SharedCapability

final class LibraryMergePlanSuite extends FunSuite:
  private enum Twin(val label: String):
    case Memory extends Twin("memory")
    case Database extends Twin("postgres")

  private val codec = BundleEncoding.withManifests(ManifestEncoding())
  private val registry = Registry
    .from(Vector(LibraryProtocol.contribution, IdentityProtocol.contribution, AutomationProtocol.contribution))
    .fold(problem => fail(problem.toString), identity)
  private val decisions = MergeOracleFixture().settings
  private def readGrant: Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)

  private trait World extends SharedCapability:
    def sources(site: SourceService.Site): SourceService
    val exchange: LibraryExchange
    val identities: IdentityExchange
    val automation: AutomationExchange
    val queue: QueueService
    def planner(snapshots: MergePlanner.Snapshots): MergePlanner

  private def fixture[A](twin: Twin, name: String, site: SourceService.Site)(use: World => A): A = twin match
    case Twin.Memory =>
      val memory = SharedMemory()
      val state = memory.cell(LibraryState.empty)
      val plans = memory.cell(())
      val source = SourceService.InMemory(state, site)
      val contribution = LibraryExchange.inMemory(
        state,
        AssessmentService.InMemory(memory.cell(AssessmentService.State.empty), source, site.clock),
        Files.inMemory(Location.IngestOriginals),
        codec,
        Bundle.PageSize(2),
        Bundle.Chunk(4096),
        site.chunk
      )
      val identity = IdentityExchange.InMemory(memory.cell(IdentityExchange.State.empty))
      val queueSite = Carried.Site(TestComposition.clock, site.ids, site.origin)
      val worklist = QueueService.InMemory(memory.cell(Vector.empty), queueSite)
      val automated = AutomationExchange(
        GoalService.InMemory(memory.cell(GoalService.State.empty), identity, queueSite),
        worklist,
        BundleWiring.automationReferences(source, ArticleService.InMemory(memory.cell(ResearchState.empty)), worklist),
        memory,
        codec
      )
      use(new World:
        def sources(site: SourceService.Site): SourceService = SourceService.InMemory(state, site)
        val exchange: LibraryExchange = contribution
        val identities: IdentityExchange = identity
        val automation: AutomationExchange = automated
        val queue: QueueService = worklist
        def planner(snapshots: MergePlanner.Snapshots): MergePlanner = MergePlanner.InMemory(plans, snapshots))
    case Twin.Database =>
      TestDatabase.scratch(name) { settings =>
        TestDatabase.opened(settings, Instance.Holder("library-domain-plan")) { database =>
          val _ = accepted(database.migrate())
          val contribution = LibraryExchange(
            database.transactor,
            SourceExchange(PostgresSourceExchange()),
            FindingExchange(PostgresFindingExchange()),
            CitationExchange(PostgresCitationExchange()),
            AssessmentService(database.transactor, PostgresAssessmentRepository(), site.clock),
            Files.inMemory(Location.IngestOriginals),
            codec,
            Bundle.PageSize(2),
            Bundle.Chunk(4096),
            site.chunk
          )
          val identity = IdentityExchange(database.transactor, PostgresIdentityExchange())
          val queueSite = Carried.Site(TestComposition.clock, site.ids, site.origin)
          val worklist = QueueService(database.transactor, PostgresQueueRepository(), queueSite)
          val automated = BundleWiring.automation(
            database.transactor,
            database.transactor,
            SourceService(database.transactor, PostgresSourceRepository(), site, Source.Referrer.Registry.none),
            ArticleService(database.transactor, PostgresArticleRepository()),
            queueSite
          )
          use(new World:
            def sources(site: SourceService.Site): SourceService =
              SourceService(database.transactor, PostgresSourceRepository(), site, Source.Referrer.Registry.none)
            val exchange: LibraryExchange = contribution
            val identities: IdentityExchange = identity
            val automation: AutomationExchange = automated
            val queue: QueueService = worklist
            def planner(snapshots: MergePlanner.Snapshots): MergePlanner = MergePlanner(database.transactor, snapshots))
        }
      }

  final private class Input(bytes: Vector[Byte]) extends Bundle.Input:
    private val at = AtomicInteger(0)
    def next(): Either[Problems, Option[Bundle.Part]] =
      val offset = at.getAndAdd(4096)
      Right(Option.when(offset < bytes.size)(Bundle.Part.from(bytes.slice(offset, offset + 4096))))

  private def archives(world: World, instance: Bundle.Instance, clock: Clock): StoredBundles =
    val source = ContributedBundles(
      registry,
      Vector(world.exchange, IdentityContribution(world.identities, codec), world.automation),
      OriginService.InMemory(
        Some(Origin(instance.id, instance.label, Record.Time.lift.carried(Source.Time.of(clock))))
      ),
      Schema.Version("116"),
      codec,
      Bundle.PageSize(2)
    )
    StoredBundles(
      Files.inMemory(Location.Bundles),
      source,
      Bundle.Settings(
        Root("bundles"),
        Duration.ofDays(1),
        Bundle.PageSize(2),
        Bundle.Chunk(4096),
        upload = Bundle.Bytes(10485760L),
        record = Bundle.Bytes(1048576L),
        manifest = Bundle.Bytes(1048576L)
      ),
      Schema.Version("116"),
      codec,
      clock
    )

  private def exported(archives: StoredBundles): Vector[Byte] =
    val bytes = Vector.newBuilder[Byte]
    val output = new Bundle.Output:
      def write(part: Bundle.Part): Either[Problems, Unit] =
        bytes ++= Bundle.Part.vector(part)
        Right(())
    val _ = accepted(archives.write(Bundle.Scope(None), output))
    bytes.result()

  private def request(archives: StoredBundles, bytes: Vector[Byte]): MergePlanner.Request = accepted(
    archives.read(Input(bytes)) { opened =>
      Right(
        MergePlanner.Request(opened.manifest, opened.entries, Vector.empty, None, decisions, problems = opened.problems)
      )
    }
  )

  test("both twins plan the diverged library alike, asking and deciding as answered, without writing") {
    val plans = Twin.values.toVector.map(twin => twin -> planned(twin))
    plans.drop(1).foreach { (twin, rounds) =>
      assertEquals(rounds, plans.head._2, s"${twin.label} plans as ${plans.head._1.label} does")
    }
  }

  private def planned(twin: Twin): Vector[String] = {
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    given Creator = Creator.Unattributed(Creator.Surface.Rest)
    val requests = DataReplay.requests("LibraryOracleSuite")
    def response(index: Int): Json = DataOracle.json(String(DataReplay.expected(requests(index)).body.toArray, UTF_8))
    val from = Id.of[Origin](UUID.fromString(DataOracle.text(DataOracle.field(response(1), "source"), "origin")))
    val into = Id.of[Origin](UUID.fromString(DataOracle.text(DataOracle.field(response(24), "into"), "id")))
    val moment = AtomicReference(Instant.parse("2026-01-02T03:04:05Z"))
    val clock = new Clock:
      def instant(): Instant = moment.get()
      def getZone(): ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
    val offered = AtomicReference(Vector.empty[UUID])
    val ids = new IdSource:
      def next[E](): Id[E] =
        Id.of[E](offered.getAndUpdate(_.drop(1)).headOption.getOrElse(fail("no source identity input")))
    val site = Samples.site.modify(_.clock).setTo(clock).modify(_.ids).setTo(ids).modify(_.origin).setTo(from)
    val homeSite = site.modify(_.origin).setTo(into)
    fixture(twin, "m8_s6_library_work", site) { work =>
      fixture(twin, "m8_s6_library_home", site) { home =>
        def execute(index: Int, world: World, active: SourceService.Site): Unit =
          val source = world.sources(active)
          val request = requests(index)
          val key = Citekey.lift
            .parsed(
              readFromString[WireCitekey]("\"" + request.path.stripPrefix("/api/sources/").takeWhile(_ != '/') + "\"")
            )
            .fold(problem => fail(problem.toString), identity)
          val body = String(request.input.toArray, UTF_8)
          val _ = moment.updateAndGet(_.plusSeconds(1L))
          if request.method == "PUT" then
            val row = DataOracle.field(response(index), "source")
            val existing =
              accepted(source.citekeys).flatMap(key => accepted(source.findings(key))).map(_.uid.shown).toSet
            offered.set(
              Vector(UUID.fromString(DataOracle.text(row, "uid"))) ++
                DataOracle
                  .array(response(index), "findings")
                  .map(row => DataOracle.text(row, "uid"))
                  .filterNot(existing)
                  .map(UUID.fromString)
            )
            val _ = accepted(
              source.put(key, accepted(WritingControllers.domain(readFromString[WirePut](body))), summon[Creator])
            )
            assertEquals(offered.get(), Vector.empty)
          else if request.method == "PATCH" then
            val _ = accepted(
              source.patch(key, accepted(WritingControllers.domain(readFromString[WirePatch](body))), summon[Creator])
            )
          else if request.path.endsWith("/rename") then
            val to = Citekey.lift
              .parsed(readFromString[WireRename](body).newCitekey)
              .fold(problem => fail(problem.toString), identity)
            val _ = accepted(source.rename(citekey = key, to = to, summon[Creator]))
          else if request.path.endsWith("/delete") then
            val before = accepted(source.get(key))
            val done = accepted(source.delete(key, Deletion.Mode.Apply, summon[Creator]))
            accepted(
              world.identities.bury(
                Tombstone(
                  before.uid,
                  Kind.Source.record,
                  before.origin,
                  Record.Time.lift.carried(Source.Time.of(clock))
                )
              )
            )
            offered.set(Vector(UUID.nameUUIDFromBytes("library-deletion-log".getBytes(UTF_8))))
            val _ = accepted(
              world.queue.add(
                QueueItem.Add(
                  QueueItem.List.Log,
                  readFromString[QueueItem.Text](
                    writeToString(
                      s"deleted ${before.citekey.shown} (${before.title.shown}): ${done.edgesIn.size} edges in (parked), ${done.aliases.size} aliases"
                    )
                  ),
                  Some(QueueItem.Topic("2026-01-02")),
                  None
                )
              )(using Creator.Manual(Creator.Part.Known(Creator.Surface.Internal)))
            )
            assertEquals(offered.get(), Vector.empty)
          else fail(s"unsupported library setup request $index")
        Vector(1, 2, 3, 4).foreach(index => execute(index, work, site))
        val reader = archives(work, Bundle.Instance(from, Some(Origin.Label("zxlib"))), clock)
        val initial = request(reader, exported(reader))
        val firstRun = accepted(
          LibraryExchange.planned(
            initial,
            LibraryExchange.Snapshot(Vector.empty, Vector.empty, Vector.empty, Map.empty),
            codec,
            site.chunk,
            LibraryExchange.Bodies.none
          )
        )
        val ledger = firstRun.foreign
          .map(line =>
            line.foreign -> MergePlanner.LedgerEntry(line.uid, BundlePlan.Ledger(line.foreignRev, Some(line.rev)))
          )
          .toMap
        Vector(1, 2, 3, 4).foreach(index => execute(index, home, site))
        Vector(8, 10, 12, 14, 16, 18).foreach(index => execute(index, work, site))
        Vector(9, 11, 13, 15, 17).foreach(index => execute(index, home, homeSite))
        val bundle = exported(reader)
        val foundation = new MergeRule.Set.Foundation:
          def detached: Either[Problems, MergeRule.Set.Base] = home.identities
            .snapshot(None)
            .map(state =>
              MergeRule.Set.Base(
                Bundle.Instance(into, None),
                state.redirects.map(row => row.retired -> row.current).toMap,
                ledger,
                state.tombstones.map(_.record).toSet,
                Set.empty,
                Map.empty,
                Vector.empty
              )
            )
        val snapshots = accepted(
          MergeRule.Set.of(
            registry,
            Vector(home.exchange, IdentityContribution(home.identities, codec), home.automation),
            foundation
          )
        )
        val plans = twin match
          case Twin.Memory   => MergePlans.InMemory(home.planner(snapshots), snapshots, reader)
          case Twin.Database => MergePlans(home.planner(snapshots), snapshots, reader)
        val permit = Permit()
        val kept = BundleService(reader, permit)
        val uploaded = accepted(kept.upload(Input(bundle))(using Granted.SettingsWrite(Principal.Local)))
        assertEquals(uploaded.problems, Vector.empty)
        val memory = SharedMemory()
        val controller = MergeControllers(
          kept,
          plans,
          Session.Service.InMemory(memory.cell(Map.empty), clock, permit),
          YamlResolution(),
          Live.fixed(decisions),
          ServerAnswers()
        )
        def publicPlan(answers: Vector[PlanQuestions.Answer]): WireMerge.Plan = accepted(
          controller.plan(
            WireMerge.Plan.Request(
              WireBundle.Digest.lift.carried(uploaded.sha256),
              Some(MergeEncoding(ServerAnswers()).resolution(Resolution(answers, None, None))),
              resolutionFile = None,
              resolve = None,
              editions = None,
              all = None
            )
          )(using readGrant)
        )
        def plan(answers: Vector[PlanQuestions.Answer]): MergePlanner.Result =
          accepted(plans.planFile(Input(bundle), MergePlans.Resolutions(answers, None), decisions)(using readGrant))
        val before = exported(reader) -> exported(archives(home, Bundle.Instance(into, None), clock))
        val first = plan(Vector.empty)
        val answers = first.issues.issues
          .filter(_.decision.isEmpty)
          .map(value =>
            val choice = if value.issue.kind == PlanQuestions.Kind.CitekeyCollision then
              PlanQuestions
                .Choice(PlanQuestions.Alternative.RenameRight, Some(PlanRelabels.Label("zxtaken2020_xlib")))
            else PlanQuestions.Choice(PlanQuestions.Alternative.KeepRight, None)
            PlanQuestions.Answer(value.issue.id, choice, None)
          )
        val second = plan(answers)
        val firstWire = DataOracle.json(writeToString(publicPlan(Vector.empty)))
        val completed = publicPlan(answers)
        val secondWire = DataOracle.json(writeToString(completed))
        def questions(plan: Json): Set[(String, String, String, String)] =
          DataOracle
            .array(plan, "issues")
            .map { issue =>
              def label(side: String): String = DataOracle.text(DataOracle.field(issue, side), "label")
              (
                DataOracle.text(issue, "kind"),
                issue.asObject.flatMap(_("decision")).flatMap(_.asString).getOrElse("open"),
                label("left"),
                label("right")
              )
            }
            .toSet
        assertEquals(
          questions(firstWire),
          Set(
            ("body-differs", "keep-left", "zxfp1950_home", "zxfp1950_lib"),
            ("summary-differs", "open", "zxdoi2010_home", "zxdoi2010_lib"),
            ("summary-differs", "open", "zxfp1950_home", "zxfp1950_lib"),
            ("notes-differs", "open", "zxfp1950_home", "zxfp1950_lib"),
            ("changed-both-sides", "open", "zxone2001_storm", "zxone2001_storm"),
            ("changed-both-sides", "open", "zxtwo2005_hittites", "zxtwo2005_hittites"),
            ("citekey-collision", "open", "zxtaken2020_x", "zxtaken2020_x")
          ),
          "the works found by DOI and fingerprint, the edits on both sides and the taken citekey are asked"
        )
        assertEquals(
          questions(secondWire),
          questions(firstWire).map((kind, decision, left, right) =>
            val chosen =
              if decision != "open" then decision
              else if kind == "citekey-collision" then "rename-right:zxtaken2020_xlib"
              else "keep-right"
            (kind, chosen, left, right)
          ),
          "every answer is the plan's decision"
        )
        assertEquals(first.issues.issues.size, answers.size + 1)
        assertEquals(second.issues.issues.map(_.issue.id), first.issues.issues.map(_.issue.id))
        val parsed = accepted(controller.parse(completed.template)(using readGrant))
        val readBack = DataOracle.json(
          writeToString(
            accepted(
              controller.plan(
                WireMerge.Plan.Request(
                  WireBundle.Digest.lift.carried(uploaded.sha256),
                  Some(parsed),
                  resolutionFile = None,
                  resolve = None,
                  editions = None,
                  all = None
                )
              )(using readGrant)
            )
          )
        )
        assertEquals(questions(readBack), questions(secondWire), "the resolution file reads back as answered")
        Vector(first -> Vector.empty[PlanQuestions.Answer], second -> answers).foreach { (result, chosen) =>
          assertEquals(plan(chosen).hash, result.hash, "planning again gives the same plan")
        }
        assertNotEquals(second.hash, first.hash)
        assertEquals(
          exported(reader) -> exported(archives(home, Bundle.Instance(into, None), clock)),
          before,
          "planning writes nothing"
        )
        Vector(writeToString(publicPlan(Vector.empty)), writeToString(completed))
      }
    }
  }
