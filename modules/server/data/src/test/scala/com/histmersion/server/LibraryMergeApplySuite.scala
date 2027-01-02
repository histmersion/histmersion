package com.histmersion
package server

import api.data.exchange.{Bundle as WireBundle, Merge, MergeHistory as WireHistory}
import api.library.Citekey as WireCitekey
import api.library.sources.{Patch as WirePatch, Put as WirePut, Rename as WireRename}
import domain.automation.worklists.{MergeFollowUps, PostgresQueueRepository, QueueItem, QueueService}
import domain.catalogue.gazetteer.GazetteerService
import domain.kernel.creator.Creator
import domain.kernel.database.{Transactor, WriteTx}
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.{Citekey, WritingControllers}
import domain.library.acquisition.{AssessmentService, PostgresAssessmentRepository}
import domain.library.sources.{Body, Deletion, PostgresSourceRepository, Samples, Source, SourceService}
import domain.media.assets.Bytes
import domain.research.articles.{ArticleService, PostgresArticleRepository, ResearchReferrer}
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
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
  PlanRelabels,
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
import util.database.{DatabaseSettings, Schema, SharedMemory, Writes}
import util.database.Sql.written
import util.identity.{Ids, Origin, OriginService, PostgresOriginRepository, Record, Tombstone}
import util.jobs.{JobsControllers, JobService, MergeApplyRuns, PostgresJobRepository}
import util.runtime.{Live, Scope}
import util.storage.{Files, Location, Root}

import com.augustnagro.magnum.sql
import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.optics.syntax.*
import munit.{Assertions, FunSuite}

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.{Random, UUID}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

import scala.concurrent.duration.FiniteDuration

final class LibraryMergeApplySuite extends FunSuite:
  import CatalogueContributionSuite.{fixture, Twin, World}

  override val munitTimeout: FiniteDuration = FiniteDuration(3, "min")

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

  test("a diverged library merges through a persistent job, keeping both sides as answered"):
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    given Creator = Creator.Unattributed(Creator.Surface.Rest)
    val requests = DataReplay.requests("LibraryOracleSuite")
    def response(index: Int): Json = DataOracle.json(ByteFixture.text(DataReplay.expected(requests(index)).body))
    val moment = AtomicReference(Instant.parse("2026-01-02T03:04:05Z"))
    val clock = new Clock:
      def instant(): Instant = moment.get()
      def getZone(): ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
    val offered = AtomicReference(Vector.empty[UUID])
    val drawn = AtomicInteger(0)
    val ids = new IdSource:
      def next[E](): Id[E] =
        Id.of[E](
          offered
            .getAndUpdate(_.drop(1))
            .headOption
            .getOrElse(UUID.nameUUIDFromBytes(s"library-apply-${drawn.incrementAndGet()}".getBytes(UTF_8)))
        )
    val fixtureSite = Samples.site.modify(_.clock).setTo(clock).modify(_.ids).setTo(ids)
    fixture(Twin.Postgres, fixtureSite, "m8_library_apply_lib") { lib =>
      fixture(Twin.Postgres, fixtureSite, "m8_library_apply_home") { home =>
        def transactor(world: World^): Transactor = world.postgres.getOrElse(fail("database replay"))
        def settings(world: World^): DatabaseSettings = world.database.getOrElse(fail("database replay"))
        def origin(world: World^): OriginService = OriginService(transactor(world), PostgresOriginRepository())
        def rows(world: World^, statement: String): Vector[Vector[String]] =
          BundleImportRows.query(settings(world), statement).map { row =>
            DataOracle.json(row).asArray.getOrElse(fail(row)).map(_.asString.getOrElse(fail(row))).toVector
          }
        def edgesOf(world: World^, table: String): Set[LibraryMergeApplySuite.Edge] =
          rows(world, s"SELECT json_build_array(src, dst, kind)::text FROM $table")
            .map(row => LibraryMergeApplySuite.Edge(src = row(0), dst = row(1), kind = row(2)))
            .toSet
        def uids(world: World^, statement: String): Set[String] = rows(world, statement).map(_(0)).toSet
        def tombstonesOf(world: World^): Set[String] =
          uids(world, "SELECT json_build_array(uid::text)::text FROM tombstones")
        def uidAliasesOf(world: World^): Map[String, String] =
          rows(world, "SELECT json_build_array(alias_uid::text, uid::text)::text FROM uid_aliases")
            .map(row => row(0) -> row(1))
            .toMap
        def snapshot(world: World^): LibraryMergeApplySuite.Snapshot = LibraryMergeApplySuite.Snapshot(
          sources = rows(
            world,
            "SELECT json_build_array(uid::text, citekey, title, array_to_string(authors, '|'), coalesce(summary, ''), " +
              "coalesce(notes, ''), array_to_string(tags, '|'), status, coalesce(ocr_markdown, ''), " +
              "coalesce(doi, ''))::text FROM sources"
          ).map(row =>
            row(0) -> LibraryMergeApplySuite.Source(
              citekey = row(1),
              title = row(2),
              authors = row(3),
              summary = row(4),
              notes = row(5),
              tags = row(6),
              status = row(7),
              body = row(8),
              doi = row(9)
            )
          ).toMap,
          findings = rows(world, "SELECT json_build_array(uid::text, citekey, id, claim)::text FROM findings")
            .map(row => row(0) -> LibraryMergeApplySuite.Finding(citekey = row(1), id = row(2), claim = row(3)))
            .toMap,
          edges = edgesOf(world, "edges") ++ edgesOf(world, "unresolved_edges"),
          aliases = rows(world, "SELECT json_build_array(alias, citekey)::text FROM source_aliases")
            .map(row => row(0) -> row(1))
            .toSet,
          queue = uids(world, "SELECT json_build_array(uid::text)::text FROM queue_items")
        )
        def uidOf(sources: Map[String, LibraryMergeApplySuite.Source], citekey: String): String =
          sources.collectFirst { case (uid, source) if source.citekey == citekey => uid }.getOrElse(fail(citekey))
        val from = accepted(origin(lib).label(expected = None, label = Some(Origin.Label("zxlib")))).id
        val into = accepted(origin(home).here()).id
        val site = fixtureSite.modify(_.origin).setTo(from)
        val homeSite = fixtureSite.modify(_.origin).setTo(into)
        def sources(world: World^, active: SourceService.Site): SourceService = SourceService(
          transactor(world),
          PostgresSourceRepository(),
          active,
          Source.Referrer.Registry(Vector(ResearchReferrer(PostgresArticleRepository(), clock)))
        )
        def articles(world: World^): ArticleService = ArticleService(transactor(world), PostgresArticleRepository())
        def queue(world: World^, at: Id[Origin]): QueueService =
          QueueService(transactor(world), PostgresQueueRepository(), Carried.Site(clock, ids, at))
        def bindings(world: World^, active: SourceService.Site) = Vector(
          BundleWiring.automation(
            transactor(world),
            world.transaction,
            sources(world, active),
            articles(world),
            Carried.Site(clock, ids, from)
          ),
          world.carried,
          BundleWiring.media(
            transactor(world),
            world.transaction,
            sources(world, active),
            articles(world),
            bundleSettings
          ),
          world.library,
          BundleWiring.research(transactor(world), world.transaction, Bundle.Chunk(128)),
          BundleWiring.personal(transactor(world), world.transaction),
          IdentityContribution(world.identities, codec)
        )
        def archives(world: World^, active: SourceService.Site, instance: Bundle.Instance): StoredBundles^ =
          val origins = OriginService.InMemory(
            Some(Origin(instance.id, instance.label, Record.Time.lift.carried(Bundle.Time.now(clock))))
          )
          StoredBundles(
            Files.inMemory(Location.Bundles),
            BundleWiring.source(
              DataComposition.dataRegistry,
              bindings(world, active),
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
        def execute(index: Int, world: World^, active: SourceService.Site, here: Id[Origin]): Unit =
          val source = sources(world, active)
          val request = requests(index)
          val key = Citekey.lift
            .parsed(
              readFromString[WireCitekey]("\"" + request.path.stripPrefix("/api/sources/").takeWhile(_ != '/') + "\"")
            )
            .fold(problem => fail(problem.toString), identity)
          val body = ByteFixture.text(request.input)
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
              queue(world, here).add(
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
        Vector(1, 2, 3, 4).foreach(index => execute(index, lib, site, from))
        val libBundles = archives(lib, site, Bundle.Instance(from, Some(Origin.Label("zxlib"))))
        val first = exported(libBundles)
        val empty = accepted(
          MergeRule.Set.of(
            DataComposition.dataRegistry,
            bindings(home, homeSite),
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
        val permit = Permit()
        val homeOriginals = Files.inMemory(Location.IngestOriginals)
        val homeSites = Carried.Site(clock, ids, into)
        def assessments(world: World^): AssessmentService =
          AssessmentService(transactor(world), PostgresAssessmentRepository(), clock)
        val initial = accepted(
          ImportWiring
            .database(
              transactor(home),
              home.transaction,
              DataComposition.dataRegistry,
              empty,
              libBundles,
              sources(home, homeSite),
              assessments(home),
              homeOriginals,
              Body.Length(4096),
              Bytes.Limit(10485760),
              GazetteerService.ToleranceKm(10d),
              Live.fixed(bundleSettings),
              homeSites,
              permit
            )
            .importFile(
              LibraryMergeApplySuite.Input(first),
              MergePlans.Resolutions(Vector.empty, None),
              decisions,
              Report.Preview.Apply,
              summon[Creator]
            )
        )
        assert(initial.mergeId.nonEmpty)
        val base = snapshot(home)
        assertEquals(base.sources.keySet, snapshot(lib).sources.keySet, "the first import carries every source")
        val firstLedger = accepted(MergeHistory(transactor(home), StoredPlans()).snapshot).ledger
        Vector(8, 10, 12, 14, 16, 18).zip(Vector(9, 11, 13, 15, 17).map(Some(_)) :+ None).foreach { (atLib, atHome) =>
          execute(atLib, lib, site, from)
          atHome.foreach(index => execute(index, home, homeSite, into))
        }
        val there = snapshot(lib)
        val here = snapshot(home)
        accepted(transactor(lib).write(Right(LibraryMergeApplySuite.marked("zxdoi2010_lib"))))
        val bundle = exported(libBundles)
        val historyReader = MergeHistory(transactor(home), StoredPlans())
        val foundation = new MergeRule.Set.Foundation:
          def detached: Either[Problems, MergeRule.Set.Base] =
            for
              state <- home.identities.snapshot(None)
              history <- historyReader.snapshot
            yield MergeRule.Set.Base(
              Bundle.Instance(into, None),
              Map.empty,
              firstLedger ++ history.ledger,
              state.tombstones.map(_.record).toSet,
              Set.empty,
              history.remembered,
              Vector.empty
            )
        val snapshots = accepted(MergeRule.Set.of(DataComposition.dataRegistry, bindings(home, homeSite), foundation))
        val plans = MergePlans(MergePlanner(home.transaction, snapshots), snapshots, libBundles)
        val kept = BundleService(libBundles, permit)
        val uploaded = accepted(kept.upload(LibraryMergeApplySuite.Input(bundle)))
        assertEquals(uploaded.problems, Vector.empty)
        val sessions = Session.Service.InMemory(SharedMemory().cell(Map.empty), clock, permit)
        val controller =
          MergeControllers(kept, plans, sessions, YamlResolution(), Live.fixed(decisions), ResearchAnswers())
        def publicPlan(resolution: Option[Merge.Resolution]): Merge.Plan = accepted(
          controller.plan(
            Merge.Plan.Request(WireBundle.Digest.lift.carried(uploaded.sha256), resolution, None, None, None, None)
          )
        )
        val open = accepted(
          plans.planFile(
            LibraryMergeApplySuite.Input(bundle),
            MergePlans.Resolutions(Vector.empty, None),
            decisions
          )
        )
        val answers = open.issues.issues
          .filter(_.decision.isEmpty)
          .map(value =>
            val choice = if value.issue.kind == PlanQuestions.Kind.CitekeyCollision then
              PlanQuestions.Choice(PlanQuestions.Alternative.RenameRight, Some(PlanRelabels.Label("zxtaken2020_xlib")))
            else PlanQuestions.Choice(PlanQuestions.Alternative.KeepRight, None)
            PlanQuestions.Answer(value.issue.id, choice, None)
          )
        val resolution = MergeEncoding(ResearchAnswers()).resolution(Resolution(answers, None, None))
        val firstPlan = publicPlan(None)
        val answeredPlan = DataOracle.json(writeToString(publicPlan(Some(resolution))))
        assert(
          DataOracle
            .array(answeredPlan, "issues")
            .forall(_.asObject.flatMap(_("decision")).flatMap(_.asString).nonEmpty),
          "the resolution answers every question"
        )
        val core = accepted(
          plans.planFile(LibraryMergeApplySuite.Input(bundle), MergePlans.Resolutions(answers, None), decisions)
        )
        val appliedSite = Carried.Site(clock, ids, into)
        val application = ImportWiring.applying(
          transactor(home),
          home.transaction,
          DataComposition.dataRegistry,
          snapshots,
          libBundles,
          sources(home, homeSite),
          assessments(home),
          homeOriginals,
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
          MergeWiring.FollowUps(MergeFollowUps(queue(home, into), home.transaction), home.identities, appliedSite)
        )
        val applyJobs = MergeApplyJobs(
          MergeApplyRuns(
            JobService(transactor(home), PostgresJobRepository(), clock, Ids(clock, Random(89))),
            home.transaction
          ),
          application,
          kept,
          controller,
          Live.fixed(decisions),
          Live.fixed(Duration.ofSeconds(30)),
          Authorizer(new Authorizer.Policy:
            def permits(principal: Principal): Set[Grant.Name] = Grant.all.map(_.name).toSet),
          Writes.open,
          ResearchAnswers(),
          clock,
          JobsControllers.info
        )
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
        val applied = job.result.getOrElse(fail("the apply job has no result"))
        assertEquals(applied.applied, WireBundle.Ok.passed)
        assertEquals(applied.replanChanges.map(_.shown), Some("0"), writeToString(applied))
        val after = snapshot(home)
        val merged = after.sources
        val mergedFindings = after.findings
        val libSources = there.sources
        val homeSources = here.sources
        val libFindings = there.findings
        val homeFindings = here.findings
        val baseFindings = base.findings
        val aliased = uidAliasesOf(home)
        val buried = tombstonesOf(lib)
        def atHome(uid: String): String = aliased.getOrElse(uid, uid)
        def citekeyAtHome(uid: String): String = merged.getOrElse(atHome(uid), fail(s"source $uid at home")).citekey
        assert(buried.intersect(homeSources.keySet).nonEmpty, "lib deleted a source home holds")
        assert(buried.subsetOf(tombstonesOf(home)), "lib's tombstones travel")
        assertEquals(
          aliased,
          Vector("zxdoi2010", "zxfp1950")
            .map(stem => uidOf(libSources, s"${stem}_lib") -> uidOf(homeSources, s"${stem}_home"))
            .toMap,
          "the works found by DOI and by fingerprint fold into home's"
        )
        assertEquals(merged.keySet, (homeSources.keySet ++ libSources.keySet.map(atHome)).diff(buried))
        val foldedHome = Vector("zxdoi2010_home", uidOf(homeSources, "zxdoi2010_home"))
        assertEquals(
          Vector("notes", "bookmarks", "read_marks").flatMap(table =>
            rows(home, s"SELECT json_build_array(target_id, target_uid::text)::text FROM $table")
          ),
          Vector.fill(3)(foldedHome),
          "a note, a bookmark and a read mark of a folded work follow it to home's"
        )
        val issues = DataOracle.array(DataOracle.json(writeToString(firstPlan)), "issues")
        def issueText(issue: Json, field: String): Option[String] = issue.asObject.flatMap(_(field)).flatMap(_.asString)
        def side(issue: Json, which: String): String = DataOracle.text(DataOracle.field(issue, which), "uid")
        val sourceIssues = issues.filter(issue => issueText(issue, "entity").contains("source"))
        val answeredKinds = sourceIssues.filter(issueText(_, "decision").isEmpty).flatMap(issueText(_, "kind")).toSet
        assertEquals(
          answeredKinds,
          Set("summary-differs", "notes-differs", "changed-both-sides", "citekey-collision"),
          "the scenario asks every kind of question it answers"
        )
        val renamedUids = sourceIssues.flatMap { issue =>
          val left = side(issue, "left")
          val right = side(issue, "right")
          val chosen = issueText(issue, "decision")
          val kind = issueText(issue, "kind").getOrElse(fail("an issue without a kind"))
          (kind, chosen) match
            case ("citekey-collision", None) =>
              val arrived = merged.getOrElse(right, fail(s"the colliding source $right"))
              assertEquals(arrived.citekey, "zxtaken2020_xlib", "the colliding source is renamed as answered")
              assertEquals(arrived.modify(_.citekey).setTo(libSources(right).citekey), libSources(right))
              assertEquals(merged.get(left), homeSources.get(left), "home's source of that citekey stays")
              Vector(right)
            case ("changed-both-sides", None) =>
              assertEquals(merged.get(left), libSources.get(right), s"the bundle's side of $left wins")
              Vector.empty
            case (_, None) =>
              val field = LibraryMergeApplySuite.field(kind)
              assertEquals(field(merged(left)), field(libSources(right)), s"$kind: the bundle's side wins")
              Vector.empty
            case (_, Some("keep-left")) =>
              val field = LibraryMergeApplySuite.field(kind)
              assertEquals(field(merged(left)), field(homeSources(left)), s"$kind: home's side stays by default")
              Vector.empty
            case (_, Some(other)) => fail(s"an unexpected default $other for $kind")
        }
        assertEquals(renamedUids.size, 1)
        assertEquals(merged.values.map(_.citekey).toSet.size, merged.size, "citekeys stay unique")
        val keptRight = sourceIssues
          .filter(issue => issueText(issue, "kind").contains("changed-both-sides"))
          .map(side(_, "left"))
          .toSet
        mergedFindings.foreach { (uid, finding) =>
          val sides = (baseFindings.get(uid), libFindings.get(uid), homeFindings.get(uid))
          val expected = sides match
            case (_, Some(there), None)                                             => there.claim
            case (_, None, Some(here))                                              => here.claim
            case (Some(base), Some(there), Some(here)) if there.claim == base.claim => here.claim
            case (Some(base), Some(there), Some(here)) if here.claim == base.claim  => there.claim
            case (_, Some(there), Some(_))                                          => there.claim
            case (_, None, None) => fail(s"finding $uid came from nowhere")
          assertEquals(finding.claim, expected, s"finding $uid")
          val owner = libFindings
            .get(uid)
            .map(at => uidOf(libSources, at.citekey))
            .orElse(homeFindings.get(uid).map(at => uidOf(homeSources, at.citekey)))
            .getOrElse(fail(s"finding $uid"))
          assertEquals(finding.citekey, citekeyAtHome(owner), s"finding $uid follows its source")
        }
        val findingOwners = (libFindings.view.mapValues(at => uidOf(libSources, at.citekey)) ++
          homeFindings.view.mapValues(at => uidOf(homeSources, at.citekey))).toMap
        assertEquals(
          mergedFindings.keySet,
          findingOwners.collect { case (uid, owner) if !buried(atHome(owner)) => uid }.toSet,
          "both sides' findings are kept"
        )
        homeFindings.foreach { (uid, finding) =>
          if !libFindings.contains(uid) then
            assertEquals(mergedFindings.get(uid).map(_.id), Some(finding.id), s"home's own finding $uid keeps its id")
        }
        assertEquals(
          mergedFindings.values.map(finding => finding.citekey -> finding.id).toSet.size,
          mergedFindings.size,
          "finding ids stay unique"
        )
        def outgoing(world: LibraryMergeApplySuite.Snapshot): Set[LibraryMergeApplySuite.Edge] =
          val citekeys = world.sources.map((uid, source) => source.citekey -> uid)
          world.edges.map { edge =>
            val target = citekeys.get(edge.dst).filterNot(buried).map(citekeyAtHome).getOrElse(edge.dst)
            LibraryMergeApplySuite.Edge(
              src = citekeyAtHome(citekeys.getOrElse(edge.src, fail(s"edge from ${edge.src}"))),
              dst = target,
              kind = edge.kind
            )
          }
        val libOutgoing = outgoing(there)
        val homeOutgoing = outgoing(here)
        val expectedEdges = merged.keySet.flatMap { uid =>
          val citekey = merged(uid).citekey
          val fromLib = libOutgoing.filter(_.src == citekey)
          val fromHome = homeOutgoing.filter(_.src == citekey)
          if keptRight(uid) then fromLib else fromLib ++ fromHome
        }
        val resolved = edgesOf(home, "edges")
        val unresolved = edgesOf(home, "unresolved_edges")
        assertEquals(resolved ++ unresolved, expectedEdges, "each source's references come from its winning side")
        val citekeys = merged.values.map(_.citekey).toSet
        assert(resolved.forall(edge => citekeys(edge.dst)), "a resolved edge names a source home holds")
        assert(unresolved.forall(edge => !citekeys(edge.dst)), "an edge to a missing source is parked")
        assert(
          unresolved.exists(edge => buried.exists(uid => homeSources.get(uid).exists(_.citekey == edge.dst))),
          "an edge into the deleted source is parked"
        )
        assert(
          resolved.exists(edge =>
            homeOutgoing.exists(_.dst == edge.dst) && !homeSources.values.exists(_.citekey == edge.dst)
          ),
          "an edge follows the source's rename"
        )
        val sourceAliases = after.aliases
        assert(sourceAliases.forall((_, target) => citekeys(target)), "every alias names a source home holds")
        aliased.keySet.foreach { uid =>
          assert(sourceAliases((libSources(uid).citekey, citekeyAtHome(uid))), s"the folded ${libSources(uid).citekey}")
        }
        there.aliases.foreach { (alias, target) =>
          val uid = uidOf(libSources, target)
          assert(sourceAliases((alias, citekeyAtHome(uid))), s"lib's alias $alias")
        }
        assert(there.queue.subsetOf(after.queue), "lib's work list items arrive")
        def count(kind: String, field: String): Option[Int] = DataOracle
          .array(DataOracle.json(writeToString(applied)), "counts")
          .find(count => issueText(count, "kind").contains(kind))
          .flatMap(_.asObject)
          .flatMap(_(field))
          .flatMap(_.asNumber)
          .flatMap(_.toInt)
        assertEquals(count(kind = "source", field = "inserted"), Some(merged.keySet.diff(homeSources.keySet).size))
        assertEquals(count(kind = "source", field = "deleted"), Some(homeSources.keySet.intersect(buried).size))
        assertEquals(
          count(kind = "finding", field = "inserted"),
          Some(mergedFindings.keySet.diff(homeFindings.keySet).size)
        )
        assertEquals(count(kind = "queue-item", field = "inserted"), Some(there.queue.diff(here.queue).size))
        val history = HistoryControllers(
          History(transactor(home), PostgresHistoryRepository(), home.historical.names),
          Live.fixed(
            History
              .Settings(listLimit = Bundle.PageSize(100), ledgerLimit = Bundle.PageSize(1000), History.Characters(80))
          ),
          ResearchAnswers()
        )
        val mergeId = writeToString(applied.mergeId.getOrElse(fail("merge id")))
        assert(
          writeToString(accepted(history.list(None)))(using WireHistory.Info.listingJson).contains(mergeId),
          "the merge is in the history"
        )
        val reference = readFromString[WireHistory.Reference](mergeId)
        val _ = accepted(history.show(reference))
        val ledger = writeToString(
          accepted(history.ledger(WireHistory.Query(uid = None, merge = None, limit = None)))
        )
        aliased.foreach { (from, into) =>
          assert(ledger.contains(from) && ledger.contains(into), s"the ledger records $from folded into $into")
        }
      }
    }

object LibraryMergeApplySuite:
  final private[server] class Input(bytes: Vector[Byte]) extends Bundle.Input:
    private val pending: AtomicReference[Vector[Byte]] = AtomicReference(bytes)
    def next(): Either[Problems, Option[Bundle.Part]] =
      val before = pending.get()
      if before.isEmpty then Right(None)
      else
        val part = before.take(4096)
        pending.set(before.drop(part.size))
        Right(Some(Bundle.Part.from(part)))

  final case class Source(
      citekey: String,
      title: String,
      authors: String,
      summary: String,
      notes: String,
      tags: String,
      status: String,
      body: String,
      doi: String
  )
  final case class Finding(citekey: String, id: String, claim: String)
  final case class Edge(src: String, dst: String, kind: String)
  final case class Snapshot(
      sources: Map[String, Source],
      findings: Map[String, Finding],
      edges: Set[Edge],
      aliases: Set[(String, String)],
      queue: Set[String]
  )

  def marked(citekey: String)(using WriteTx): Unit =
    val creator = """{"kind": "manual", "surface": "internal"}"""
    val _ = sql"""INSERT INTO notes (id, user_id, target_kind, target_id, target_uid, target_label, body, origin,
                    created_at, updated_at, creator)
                  SELECT '01900000-0000-7000-8000-000000000111', 'local', 'source', citekey, uid, title,
                    'the gate is older than the walls', histmersion_instance_id(), '2026-01-03T00:00:00Z',
                    '2026-01-03T00:00:00Z', $creator::jsonb
                  FROM sources WHERE citekey = $citekey""".update.written
    val _ = sql"""INSERT INTO bookmarks (id, user_id, target_kind, target_id, target_uid, label, origin, created_at,
                    updated_at, creator)
                  SELECT '01900000-0000-7000-8000-000000000121', 'local', 'source', citekey, uid, 'the gate',
                    histmersion_instance_id(), '2026-01-03T00:00:00Z', '2026-01-03T00:00:00Z', $creator::jsonb
                  FROM sources WHERE citekey = $citekey""".update.written
    val _ = sql"""INSERT INTO read_marks (id, user_id, target_kind, target_id, target_uid, read_at, opened_at, origin,
                    created_at, updated_at)
                  SELECT '01900000-0000-7000-8000-000000000131', 'local', 'source', citekey, uid,
                    '2026-01-03T00:00:00Z', '2026-01-03T00:00:00Z', histmersion_instance_id(), '2026-01-03T00:00:00Z',
                    '2026-01-03T00:00:00Z'
                  FROM sources WHERE citekey = $citekey""".update.written

  def field(kind: String): Source => String = kind match
    case "summary-differs" => _.summary
    case "notes-differs"   => _.notes
    case "body-differs"    => _.body
    case "title-differs"   => _.title
    case "authors-differs" => _.authors
    case "status-differs"  => _.status
    case "doi-differs"     => _.doi
    case other             => Assertions.fail(s"no field for $other")
