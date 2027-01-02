package com.histmersion
package server

import config.data.MergeConfig
import domain.automation.worklists.{MergeFollowUps, PostgresQueueRepository, QueueService}
import domain.catalogue.events.Event
import domain.catalogue.evidence.Attestation
import domain.catalogue.gazetteer.GazetteerService
import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.database.Transactor
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.acquisition.{AssessmentService, PostgresAssessmentRepository}
import domain.library.sources.{Body, Put, Samples, Source}
import domain.media.assets.Bytes
import domain.research.articles.{ArticleService, PostgresArticleRepository}
import kernel.boundary.text.Show.shown
import server.data.IdentityContribution
import util.data.backup.Backup
import util.data.exchange.{
  Bundle,
  BundleEncoding,
  BundleService,
  Carried,
  Kind,
  ManifestEncoding,
  MergeApply,
  MergeHistory,
  MergePlanner,
  MergePlans,
  MergeRule,
  MergeSettings,
  PlanMerge,
  PlanQuestions,
  Report,
  Resolution,
  StoredApplyJournal,
  StoredBundles,
  StoredPlans
}
import util.data.maintenance.Permit
import util.database.{DatabaseSettings, Schema, SharedTransactor}
import util.identity.{Origin, OriginService, PostgresOriginRepository, Record}
import util.runtime.Live
import util.storage.{Files, Location, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.scalaland.chimney.dsl.*
import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.UUID
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

final class CatalogueMergeApplySuite extends FunSuite:
  import CatalogueContributionSuite.{fixture, Twin, World}
  import CatalogueMergeApplySuite.*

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

  private def put(body: Body.Text, doi: Source.Doi): Put = Samples.bare
    .into[Put]
    .withFieldComputed(_.status, value => Some(value.status))
    .withFieldConst(_.doi, Some(doi))
    .withFieldConst(_.body, Some(body))
    .withFieldConst(_.findings, Vector.empty)
    .withFieldConst(_.edges, Vector.empty)
    .transform

  private def place(id: Place.Id, label: Place.Label, lon: Place.Lon): Place.Add = Place.Add(
    id,
    label,
    Place.Kind("site"),
    Place.Point(lat = Place.Lat(40d), lon = lon),
    Place.Source("fixture"),
    Vector.empty,
    None,
    None
  )

  private def event(label: Event.Label, at: Place.Id): Event.Put = Event.Put(
    label,
    Event.Kind("siege"),
    Event.TimeSpan(notBefore = Some(Year(-1300L)), beginBy = None, endFrom = None, notAfter = Some(Year(-1290L))),
    Event.Historicity.Attested,
    geometry = None,
    placeId = Some(at),
    parentId = None,
    description = None,
    citekey = None,
    scale = None,
    Vector.empty,
    Vector.empty,
    Vector.empty
  )

  private def attested(key: Citekey, target: Place.Id, quote: Attestation.Quote): Attestation.Add = Attestation.Add(
    Event.Citekey.lift.carried(key),
    Attestation.TargetType.Place,
    Attestation.TargetId.lift.carried(target),
    quote = Some(quote)
  )

  test("a diverged catalogue merge keeps both sides' records, re-anchors kept evidence and buries what it drops"):
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    given Creator = Creator.Unattributed(Creator.Surface.Rest)
    val moment = AtomicReference(Instant.parse("2026-01-02T03:04:05Z"))
    val clock = new Clock:
      def instant(): Instant = moment.get()
      def getZone(): ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
    val drawn = AtomicInteger(0)
    val ids = new IdSource:
      def next[E](): Id[E] =
        Id.of[E](UUID.nameUUIDFromBytes(s"catalogue-apply-${drawn.incrementAndGet()}".getBytes(UTF_8)))
    def tick(): Unit =
      val _ = moment.updateAndGet(_.plusSeconds(1L))
    val fixtureSite = Samples.site.modify(_.clock).setTo(clock).modify(_.ids).setTo(ids)
    def transactor(world: World^): Transactor & SharedTransactor = world.postgres.getOrElse(fail("database replay"))
    def settings(world: World^): DatabaseSettings = world.database.getOrElse(fail("database replay"))
    def origin(world: World^): Id[Origin] =
      accepted(OriginService(transactor(world), PostgresOriginRepository()).here()).id
    def writers(world: World^, here: Id[Origin]) = world.rebinding.at(fixtureSite.modify(_.origin).setTo(here))
    def articles(world: World^): ArticleService = ArticleService(transactor(world), PostgresArticleRepository())
    def bindings(world: World^, here: Id[Origin]) = Vector(
      BundleWiring.automation(
        transactor(world),
        world.transaction,
        writers(world, here).sources,
        articles(world),
        Carried.Site(clock, ids, here)
      ),
      world.carried,
      BundleWiring.media(
        transactor(world),
        world.transaction,
        writers(world, here).sources,
        articles(world),
        bundleSettings
      ),
      world.library,
      BundleWiring.research(transactor(world), world.transaction, Bundle.Chunk(128)),
      BundleWiring.personal(transactor(world), world.transaction),
      IdentityContribution(world.identities, codec)
    )
    def archives(world: World^, here: Id[Origin]): StoredBundles^ =
      val origins = OriginService.InMemory(Some(Origin(here, None, Record.Time.lift.carried(Bundle.Time.now(clock)))))
      StoredBundles(
        Files.inMemory(Location.Bundles),
        BundleWiring.source(
          DataComposition.dataRegistry,
          bindings(world, here),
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
    def snapshots(world: World^, here: Id[Origin]): MergePlanner.Snapshots^ =
      val historyReader = MergeHistory(transactor(world), StoredPlans())
      accepted(
        MergeRule.Set.of(
          DataComposition.dataRegistry,
          bindings(world, here),
          new MergeRule.Set.Foundation:
            def detached: Either[Problems, MergeRule.Set.Base] =
              for
                state <- world.identities.snapshot(None)
                history <- historyReader.snapshot
              yield MergeRule.Set.Base(
                Bundle.Instance(here, None),
                Map.empty,
                history.ledger,
                state.tombstones.map(_.record).toSet,
                Set.empty,
                history.remembered,
                Vector.empty
              )
        )
      )
    val permit = Permit()
    def assessments(world: World^): AssessmentService =
      AssessmentService(transactor(world), PostgresAssessmentRepository(), clock)
    def rows(world: World^, statement: String): Vector[Vector[String]] =
      BundleImportRows.query(settings(world), statement).map { row =>
        readFromString[Json](row)(using jsonValueCodec).asArray
          .getOrElse(fail(row))
          .map(_.asString.getOrElse(fail(row)))
          .toVector
      }
    def attestations(world: World^): Map[String, Evidence] = rows(
      world,
      "SELECT json_build_array(uid::text, citekey, coalesce(quote, ''), coalesce(char_start::text, ''), " +
        "coalesce(char_end::text, ''))::text FROM attestations"
    ).map(row => row(0) -> Evidence(citekey = row(1), quote = row(2), start = row(3), end = row(4))).toMap
    def places(world: World^): Map[String, String] =
      rows(world, "SELECT json_build_array(uid::text, id)::text FROM places WHERE dataset = 'local'")
        .map(row => row(0) -> row(1))
        .toMap
    def events(world: World^): Map[String, String] =
      rows(world, "SELECT json_build_array(uid::text, id)::text FROM events").map(row => row(0) -> row(1)).toMap
    def buried(world: World^): Map[String, String] =
      rows(world, "SELECT json_build_array(uid::text, kind)::text FROM tombstones").map(row => row(0) -> row(1)).toMap
    def bodies(world: World^): Map[String, String] =
      rows(world, "SELECT json_build_array(citekey, coalesce(ocr_markdown, ''))::text FROM sources")
        .map(row => row(0) -> row(1))
        .toMap
    val baseKey = Citekey("zzbase2000_wall")
    val workA = Citekey("zzpaira2000_work")
    val homeA = Citekey("zzpaira2000_home")
    val workB = Citekey("zzpairb2000_work")
    val homeB = Citekey("zzpairb2000_home")
    val keptQuote = Attestation.Quote("The gate opened at dawn")
    val workOnly = Attestation.Quote("Smoke rose above the mound")
    val homeOnly = Attestation.Quote("A tower guarded the road")
    val workBody = Body.Text("Smoke rose above the mound as soldiers left the valley. The gate opened at dawn.")
    val homeBody = Body.Text("A tower guarded the road while merchants crossed the river. The gate opened at dawn.")
    fixture(Twin.Postgres, fixtureSite, "m12_catalogue_apply_work") { work =>
      fixture(Twin.Postgres, fixtureSite, "m12_catalogue_apply_home") { home =>
        val from = origin(work)
        val into = origin(home)
        val atWork = writers(work, from)
        val atHome = writers(home, into)
        tick()
        val _ = accepted(
          atWork.sources.put(baseKey, put(Body.Text("the south gate"), Source.Doi("10.9999/base")), summon[Creator])
        )
        Vector(
          (Place.Id("zz_hill"), Place.Label("The hill"), Place.Lon(34d)),
          (Place.Id("zz_gone"), Place.Label("A ruin removed later"), Place.Lon(35d))
        ).foreach { (id, label, lon) =>
          tick()
          val _ = accepted(atWork.places.add(place(id, label, lon)))
        }
        Vector(
          (Event.Id("zz_battle"), Event.Label("The battle at the hill")),
          (Event.Id("zz_gone_event"), Event.Label("An omen removed later"))
        ).foreach { (id, label) =>
          tick()
          val _ = accepted(atWork.events.put(id, event(label, Place.Id("zz_hill"))))
        }
        tick()
        val _ =
          accepted(atWork.attestations.add(attested(baseKey, Place.Id("zz_hill"), Attestation.Quote("south gate"))))
        val workBundles = archives(work, from)
        tick()
        val _ = accepted(
          ImportWiring
            .database(
              transactor(home),
              home.transaction,
              DataComposition.dataRegistry,
              snapshots(home, into),
              workBundles,
              atHome.sources,
              assessments(home),
              Files.inMemory(Location.IngestOriginals),
              Body.Length(4096),
              Bytes.Limit(10485760),
              GazetteerService.ToleranceKm(10d),
              Live.fixed(bundleSettings),
              Carried.Site(clock, ids, into),
              permit
            )
            .importFile(
              LibraryMergeApplySuite.Input(exported(workBundles)),
              MergePlans.Resolutions(Vector.empty, None),
              decisions,
              Report.Preview.Apply,
              summon[Creator]
            )
        )
        tick()
        val _ = accepted(atWork.places.remove(Place.Id("zz_gone"), None))
        tick()
        val _ = accepted(atWork.events.delete(Event.Id("zz_gone_event")))
        tick()
        val _ = accepted(atWork.places.add(place(Place.Id("zz_camp"), Place.Label("The work camp"), Place.Lon(36d))))
        val _ = accepted(atHome.places.add(place(Place.Id("zz_port"), Place.Label("The home port"), Place.Lon(37d))))
        tick()
        val _ = accepted(
          atWork.events.put(Event.Id("zz_raid"), event(Event.Label("A raid on the camp"), Place.Id("zz_camp")))
        )
        val _ =
          accepted(
            atHome.events.put(Event.Id("zz_flood"), event(Event.Label("A flood at the port"), Place.Id("zz_port")))
          )
        tick()
        val sentA = accepted(atWork.sources.put(workA, put(workBody, Source.Doi("10.9999/pair-a")), summon[Creator]))
        val _ = accepted(atHome.sources.put(homeA, put(homeBody, Source.Doi("10.9999/pair-a")), summon[Creator]))
        val sentB = accepted(atWork.sources.put(workB, put(workBody, Source.Doi("10.9999/pair-b")), summon[Creator]))
        val _ = accepted(atHome.sources.put(homeB, put(homeBody, Source.Doi("10.9999/pair-b")), summon[Creator]))
        tick()
        Vector(keptQuote, homeOnly).foreach { quote =>
          val _ = accepted(atHome.attestations.add(attested(homeA, Place.Id("zz_hill"), quote)))
        }
        Vector(keptQuote, workOnly).foreach { quote =>
          val _ = accepted(atWork.attestations.add(attested(workB, Place.Id("zz_hill"), quote)))
        }
        val whole = exported(workBundles)
        val sentEvidence = attestations(work)
        val heldEvidence = attestations(home)
        val sentPlaces = places(work)
        val heldPlaces = places(home)
        val sentEvents = events(work)
        val heldEvents = events(home)
        val workBuried = buried(work)
        val gone = workBuried.filter((uid, _) => heldPlaces.contains(uid) || heldEvents.contains(uid))
        assertEquals(
          gone.values.toVector.sorted,
          Vector("event", "place"),
          "work deleted a place and an event home holds"
        )
        val homeSnapshots = snapshots(home, into)
        val plans = MergePlans(MergePlanner(home.transaction, homeSnapshots), homeSnapshots, workBundles)
        val first = accepted(
          plans.planFile(LibraryMergeApplySuite.Input(whole), MergePlans.Resolutions(Vector.empty, None), decisions)
        )
        val bodyChoices = first.issues.issues
          .filter(_.issue.kind == PlanQuestions.Kind.BodyDiffers)
          .map { value =>
            val pairA = value.issue.right.exists(_.uid == sentA.uid) || value.issue.left.exists(_.uid == sentA.uid)
            val pairB = value.issue.right.exists(_.uid == sentB.uid) || value.issue.left.exists(_.uid == sentB.uid)
            assert(pairA != pairB, value.issue.toString)
            value.issue.id -> (if pairA then PlanQuestions.Alternative.KeepRight
                               else PlanQuestions.Alternative.KeepLeft)
          }
          .toMap
        assertEquals(
          bodyChoices.values.toVector.sortBy(_.ordinal),
          Vector(
            PlanQuestions.Alternative.KeepLeft,
            PlanQuestions.Alternative.KeepRight
          )
        )
        val answers = first.issues.issues.flatMap { value =>
          val issue = value.issue
          if issue.kind == PlanQuestions.Kind.BodyDiffers then
            bodyChoices
              .get(issue.id)
              .map(choice => PlanQuestions.Answer(issue.id, PlanQuestions.Choice(choice, None), None))
          else if value.decision.nonEmpty then None
          else if issue.kind == PlanQuestions.Kind.AttestationUnanchored then
            issue.condition
              .filter(condition => bodyChoices.get(condition.issue).contains(condition.when))
              .map(_ =>
                PlanQuestions.Answer(issue.id, PlanQuestions.Choice(PlanQuestions.Alternative.Drop, None), None)
              )
          else
            Some(
              PlanQuestions.Answer(
                issue.id,
                PlanQuestions.Choice(
                  if issue.options.contains(PlanQuestions.Alternative.KeepRight) then
                    PlanQuestions.Alternative.KeepRight
                  else issue.options.headOption.getOrElse(fail(issue.toString)),
                  None
                ),
                None
              )
            )
        }
        assertEquals(
          answers.count(answer =>
            first.issues.issues.exists(value =>
              value.issue.id == answer.issue && value.issue.kind == PlanQuestions.Kind.AttestationUnanchored
            )
          ),
          2,
          first.issues.issues
            .map(value =>
              (value.issue.kind.wire.shown, value.issue.title.shown, value.condition, value.decision).toString
            )
            .mkString("\n")
        )
        val core = accepted(
          plans.planFile(LibraryMergeApplySuite.Input(whole), MergePlans.Resolutions(answers, None), decisions)
        )
        assertEquals(core.issues.errors, Vector.empty)
        val kept = BundleService(workBundles, permit)
        val uploaded = accepted(kept.upload(LibraryMergeApplySuite.Input(whole)))
        tick()
        val appliedSite = Carried.Site(clock, ids, into)
        val application = ImportWiring.applying(
          transactor(home),
          home.transaction,
          DataComposition.dataRegistry,
          homeSnapshots,
          workBundles,
          atHome.sources,
          assessments(home),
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
          MergeWiring.FollowUps(
            MergeFollowUps(QueueService(transactor(home), PostgresQueueRepository(), appliedSite), home.transaction),
            home.identities,
            appliedSite
          )
        )
        val report = accepted(
          application.applyFile(
            LibraryMergeApplySuite.Input(whole),
            uploaded.sha256,
            core.hash,
            Resolution(answers, None, None),
            decisions,
            summon[Creator]
          )
        )
        assertEquals(report.applied, Report.Status.Applied)
        val (tally, replanned) = report.mode match
          case Report.Mode.Applied(_, _, tally, _, _, replanChanges) => tally -> replanChanges
          case other                                                 => fail(other.toString)
        assertEquals(replanned.map(_.shown), Some("0"))
        assertEquals(tally.get(PlanMerge.Count.AttestationsReanchored).map(_.shown), Some("2"))
        assertEquals(tally.get(PlanMerge.Count.AttestationsDropped).map(_.shown), Some("2"))
        def counted(kind: Kind): Report.Counts = report.counts.find(_.kind == kind).getOrElse(fail(kind.toString))
        val mergedPlaces = places(home)
        val mergedEvents = events(home)
        val homeBuried = buried(home)
        assertEquals(mergedPlaces, (sentPlaces ++ heldPlaces) -- workBuried.keySet)
        assertEquals(mergedEvents, (sentEvents ++ heldEvents) -- workBuried.keySet)
        gone.foreach((uid, kind) => assertEquals(homeBuried.get(uid), Some(kind), uid))
        Vector(Kind.Place -> (heldPlaces, mergedPlaces), Kind.Event -> (heldEvents, mergedEvents)).foreach {
          case (kind, (before, after)) =>
            assertEquals(counted(kind).inserted.shown, after.keySet.diff(before.keySet).size.toString, kind.toString)
            assertEquals(counted(kind).deleted.shown, before.keySet.diff(after.keySet).size.toString, kind.toString)
        }
        val mergedBodies = bodies(home)
        val keptBodies = Map(homeA.shown -> workBody.shown, homeB.shown -> homeBody.shown)
        keptBodies.foreach((key, body) => assertEquals(mergedBodies.get(key), Some(body), key))
        val homeKey = Map(workA.shown -> homeA.shown, workB.shown -> homeB.shown)
        val merged = attestations(home)
        val offered = sentEvidence ++ heldEvidence
        assertEquals(merged.keySet.diff(offered.keySet), Set.empty[String])
        offered.foreach { (uid, before) =>
          val key = homeKey.getOrElse(before.citekey, before.citekey)
          keptBodies.get(key) match
            case Some(body) if body.contains(before.quote) =>
              val landed = merged.getOrElse(uid, fail(s"kept attestation $uid"))
              assertEquals(landed.citekey, key, uid)
              assertEquals(body.substring(landed.start.toInt, landed.end.toInt), before.quote, uid)
            case Some(_) =>
              assert(!merged.contains(uid), s"dropped attestation $uid")
              assertEquals(homeBuried.get(uid), Some("attestation"), uid)
            case None =>
              assertEquals(merged.get(uid), Some(before), uid)
        }
        def moved(side: Map[String, Evidence]): Set[String] = side.collect {
          case (uid, before) if merged.get(uid).exists(after => after.start != before.start) => uid
        }.toSet
        assertEquals(moved(heldEvidence).size, 1, "home's kept attestation is re-anchored in the bundle's body")
        assertEquals(moved(sentEvidence).size, 1, "the bundle's kept attestation is re-anchored in home's body")
        assertEquals(heldEvidence.keySet.diff(merged.keySet).size, 1, "home's lost attestation is removed")
        assertEquals(
          sentEvidence.keySet.diff(heldEvidence.keySet).diff(merged.keySet).size,
          1,
          "the bundle's lost attestation is left out"
        )
        assertEquals(
          counted(Kind.Attestation).inserted.shown,
          merged.keySet.diff(heldEvidence.keySet).size.toString
        )
      }
    }

object CatalogueMergeApplySuite:
  final case class Evidence(citekey: String, quote: String, start: String, end: String)
