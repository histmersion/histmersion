package com.histmersion
package util.data.exchange

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.data.backup.Backup
import util.data.maintenance.Permit
import util.data.registry.Contribution
import util.database.{Instance, Schema, SharedMemory, TestDatabase}
import util.database.Sql.{rows, written}
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID
import java.util.concurrent.atomic.{AtomicInteger, AtomicLong}

import scala.caps.SharedCapability

final class MergeApplyContractSuite extends FunSuite:
  private enum Twin:
    case Database, Memory
  private enum Fault derives CanEqual:
    case None, Backup, ConcurrentBackup, ConcurrentStage, Writer, Journal, FollowUps, Finish

  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)
  private def refused: Problems = NonEmptyVector.one(Bundle.Refused.InvalidPage)
  private def digest: Bundle.Digest = BundleEncoding.sha256(Vector.empty)
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-16T10:00:00Z"), ZoneOffset.UTC)
  private def site: Carried.Site =
    val sequence = AtomicLong(100L)
    val ids = new IdSource:
      def next[E](): Id[E] = Id.of[E](UUID(0L, sequence.incrementAndGet()))
    Carried.Site(clock, ids, Id.of[Origin](UUID(0L, 1L)))
  private def uid: Id[Record] = Id.of[Record](UUID(0L, 20L))
  private def line: BundlePlan.Line = BundlePlan.Line(
    Kind.Source,
    foreign = uid,
    uid = uid,
    PlanRelabels.Label("remote-source"),
    foreignRev = BundlePlan.Rev("same"),
    rev = BundlePlan.Rev("same"),
    BundlePlan.Presence.Live,
    None,
    Vector.empty,
    Bundle.Payload("{}")
  )
  private def manifest: Bundle.Manifest = Bundle.Manifest(
    Bundle.Format.current,
    Bundle.Version.current,
    Schema.Version("116"),
    Id.of[Bundle](UUID(0L, 8L)),
    Bundle.Instance(Id.of[Origin](UUID(0L, 2L)), None),
    since = None,
    asOf = None,
    Vector.empty,
    Bundle.Blobs(Bundle.Blobs.Count(0), Bundle.Bytes(0L)),
    Bundle.Reference(Bundle.Reference.Count(0), placesDigest = None, Bundle.Reference.Count(0), periodsDigest = None)
  )
  private def settings: MergeSettings =
    val weight = MatchWeights.Weight(0d)
    val similarity = Fingerprint.Similarity(0d)
    MergeSettings(
      autoMerge = weight,
      newAtMost = weight,
      MinHash.Size(0),
      findingNearAtLeast = similarity,
      findingWithinKm = MergeSettings.Km(0d),
      MatchWeights(
        titleFingerprint = weight,
        titleMain = weight,
        titleSimilar = weight,
        titleSimilarAtLeast = similarity,
        titleTokens = weight,
        titleTokensAtLeast = similarity,
        titleDiffers = weight,
        authorsSame = weight,
        authorsFirst = weight,
        authorsOverlap = weight,
        authorsDisjoint = weight,
        yearEqual = weight,
        yearNear = weight,
        yearReprint = weight,
        yearFar = weight,
        venueEqual = weight,
        venueDiffers = weight,
        bodySame = weight,
        bodySameAtLeast = similarity,
        bodyEdition = weight,
        bodyEditionAtLeast = similarity,
        bodyDiffers = weight,
        bodyDiffersBelow = similarity,
        alias = weight
      ),
      placeWithinKm = MergeSettings.Km(0d),
      placeOverlapAtLeast = similarity,
      MinHash.Seed(0x9e3779b9)
    )

  final private class Run(val local: Vector[BundlePlan.Line]) extends PlanRun:
    def owner: Contribution.Owner = Contribution.Owner("probe")
    def foreign: Vector[BundlePlan.Line] = Vector(line)
    def labels: Map[Kind, Set[PlanRelabels.Label]] = Map.empty
    def bodies: Map[Bundle.Digest, Diff3.Text] = Map.empty
    def first(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
      Right(PlanRun.Changed(this, PlanMerge.empty))
    def merged(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
      Right(PlanRun.Changed(this, PlanMerge.empty))
    def localized(
        mapped: Map[Id[Record], Id[Record]],
        labels: Map[Id[Record], PlanRelabels.Label]
    ): Either[Problems, PlanRun] = Right(this)
    def relinked(citekeys: Map[PlanRelabels.Label, PlanRelabels.Label]): Either[Problems, PlanRun] = Right(this)
    def matches(input: MergePlanner.Input): Vector[SourcePair] = Vector.empty
    def sourceQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = Vector.empty
    def ownedQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = Vector.empty

  final private case class Captured(count: Int) extends MergePlanner.Detached

  private def snapshots(world: World): MergePlanner.Snapshots = new MergePlanner.Snapshots:
    def detached(request: MergePlanner.Request): Either[Problems, MergePlanner.Detached] = world.count.map(Captured(_))
    def materialized(
        request: MergePlanner.Request,
        detached: MergePlanner.Detached
    ): Either[Problems, MergePlanner.Input] =
      detached match
        case Captured(count) =>
          Right(
            MergePlanner.Input(
              request.manifest,
              Bundle.Instance(Id.of[Origin](UUID(0L, 1L)), None),
              PlanRuns(Vector(Run(if count == 0 then Vector.empty else Vector(line)))),
              Map.empty,
              Map.empty,
              Set.empty,
              Set.empty,
              Map.empty,
              Map.empty,
              Vector.empty
            )
          )
        case _ => Left(refused)

  private def reader: MergePlans.Reader = new MergePlans.Reader:
    def read[A](input: Bundle.Input^)(work: (MergePlans.Opened^ -> Either[Problems, A])^): Either[Problems, A] =
      val _ = input
      work(new MergePlans.Opened:
        def digest: Bundle.Digest = MergeApplyContractSuite.this.digest
        def manifest: Bundle.Manifest = MergeApplyContractSuite.this.manifest
        def entries: Vector[PlanMerge.Entry] = Vector.empty
        def problems: Vector[Problems] = Vector.empty
        def texts(digests: Set[Bundle.Digest]): Either[Problems, Map[Bundle.Digest, Diff3.Text]] = Right(Map.empty)
        def describe(digest: Bundle.Digest): Either[Problems, Bundle.Blob] = Left(refused)
        def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
          Left(refused))

  private trait World extends SharedCapability:
    def count: Either[Problems, Int]
    def change(): Either[Problems, Unit]
    def service(
        snapshots: MergePlanner.Snapshots,
        staging: ImportBindings.Staging,
        backups: MergeApply.Backups,
        fault: Fault,
        permit: Permit
    ): MergeApply^
    def merges: Either[Problems, Vector[History.Listing]]
    def session: Either[Problems, Option[Session]]

  private def failing(journal: MergeApply.Journal, fault: Fault): MergeApply.Journal = new MergeApply.Journal:
    def record(
        plan: MergePlanner.Result,
        digest: Bundle.Digest,
        resolutions: Resolution,
        backup: Backup.File,
        creator: Creator
    )(using WriteTx, Granted.SettingsWrite): Either[Problems, Id[History.Merge]] =
      journal
        .record(plan, digest, resolutions, backup, creator)
        .flatMap(value => if fault == Fault.Journal then Left(refused) else Right(value))
    def finish(report: Report, digest: Bundle.Digest, creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] =
      journal.finish(report, digest, creator).flatMap(_ => if fault == Fault.Finish then Left(refused) else Right(()))

  private def followUps(fault: Fault): MergeApply.FollowUps = new MergeApply.FollowUps:
    def record(plan: MergePlanner.Result, merge: Id[History.Merge], backup: Backup.File, creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, MergeApply.Followed] =
      if fault == Fault.FollowUps then Left(refused) else Right(MergeApply.Followed(Vector.empty, Report.LogEntry(1)))

  private def fixture(twin: Twin)(work: (World^ -> Unit)^): Unit = twin match
    case Twin.Memory =>
      val memory = SharedMemory()
      val state = memory.cell(0)
      val history = memory.cell(History.State.empty)
      val sessions = memory.cell(Map(digest -> Session.empty(digest)))
      val journal = MergeApply.Journal.InMemory(
        history,
        memory.cell(MergeHistory.State.empty),
        sessions,
        site
      )
      work(new World:
        def count: Either[Problems, Int] = Right(state.get())
        def change(): Either[Problems, Unit] = state.joined { state.set(state.get() + 1); Right(()) }
        def service(
            snapshots: MergePlanner.Snapshots,
            staging: ImportBindings.Staging,
            backups: MergeApply.Backups,
            fault: Fault,
            permit: Permit
        ): MergeApply^ =
          MergeApply.InMemory(
            memory.cell(()),
            snapshots,
            reader,
            staging,
            Vector.empty,
            backups,
            failing(journal, fault),
            followUps(fault),
            permit
          )
        def merges: Either[Problems, Vector[History.Listing]] = Right(history.get().listed(Bundle.PageSize(100)))
        def session: Either[Problems, Option[Session]] = Right(sessions.get().get(digest)))
    case Twin.Database =>
      TestDatabase.scratch("merge-apply") { settings =>
        TestDatabase.opened(settings, Instance.Holder("merge-apply")) { database =>
          val _ = accepted(database.migrate())
          val transactor = database.transactor
          val _ = accepted(
            transactor.write(
              PostgresSessionRepository().put(
                Session(digest, Resolution.empty, Some(Bundle.Time.now(clock))),
                None
              )
            )
          )
          val _ = accepted(transactor.write {
            val _ = sql"CREATE TABLE apply_probe(n integer NOT NULL)".update.written
            val _ = sql"INSERT INTO apply_probe(n) VALUES (0)".update.written
            Right(())
          })
          work(new World:
            def count: Either[Problems, Int] =
              transactor.read(sql"SELECT n FROM apply_probe".query[Int].rows.map(_.head))
            def change(): Either[Problems, Unit] = transactor.write {
              val _ = sql"UPDATE apply_probe SET n = n + 1".update.written; Right(())
            }
            def service(
                snapshots: MergePlanner.Snapshots,
                staging: ImportBindings.Staging,
                backups: MergeApply.Backups,
                fault: Fault,
                permit: Permit
            ): MergeApply^ =
              MergeApply(
                transactor,
                transactor,
                snapshots,
                reader,
                staging,
                Vector.empty,
                StoredImportModes(),
                backups,
                failing(StoredApplyJournal(site), fault),
                followUps(fault),
                permit
              )
            def merges: Either[Problems, Vector[History.Listing]] =
              transactor.read(PostgresHistoryRepository().list(Bundle.PageSize(100)))
            def session: Either[Problems, Option[Session]] = transactor.read(PostgresSessionRepository().find(digest)))
        }
      }

  private def staging(world: World, fault: Fault, backups: AtomicInteger): ImportBindings.Staging =
    new ImportBindings.Staging:
      def staged[A](plan: MergePlanner.Result, creator: Creator, blobs: ImportBindings.Blobs^)(
          work: (ImportBindings.Prepared^ -> Either[Problems, A])^
      )(using Granted.SettingsWrite): Either[Problems, A] =
        assertEquals(backups.get(), 1)
        val changed = if fault == Fault.ConcurrentStage then world.change() else Right(())
        changed.flatMap(_ =>
          work(new ImportBindings.Prepared:
            def blobs: Report.Count = Report.Count(0)
            def write[W^](writers: Vector[ImportBindings.Writer^{W}], creator: Creator, modes: ImportBindings.Modes)(
                using
                WriteTx,
                Granted.SettingsWrite
            ): Either[Problems, Unit] =
              world.change().flatMap(_ => if fault == Fault.Writer then Left(refused) else Right(())))
        )

  private def run(world: World, fault: Fault, expected: Option[MergePlanner.Hash] = None): Either[Problems, Report] =
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    val captured = snapshots(world)
    val request = MergePlanner.Request(manifest, Vector.empty, Vector.empty, None, settings)
    val detached = accepted(captured.detached(request))
    val materialized = accepted(captured.materialized(request, detached))
    val plan = accepted(MergePlanner.decide(materialized, Vector.empty, None))
    val backups = AtomicInteger(0)
    val backup = new MergeApply.Backups:
      def create(creator: Creator)(using Granted.SettingsWrite): Either[Problems, Backup.File] =
        val _ = backups.incrementAndGet()
        if fault == Fault.Backup then Left(refused)
        else
          (if fault == Fault.ConcurrentBackup then world.change() else Right(())).map(_ => Backup.File("before.dump"))
    val permit = Permit()
    val service = world.service(captured, staging(world, fault, backups), backup, fault, permit)
    val input = new Bundle.Input:
      def next(): Either[Problems, Option[Vector[Byte]]] = Right(None)
    val result =
      service.applyFile(input, digest, expected.getOrElse(plan.hash), Resolution.empty, settings, Creator.unrecorded)
    assertEquals(permit.active, None)
    result

  Twin.values.foreach { twin =>
    test(s"${twin.toString}: apply backs up first, commits history and replans to zero changes"):
      fixture(twin) { world =>
        val result = accepted(run(world, Fault.None))
        assertEquals(result.applied, Report.Status.Applied)
        assert(result.mergeId.nonEmpty)
        assertEquals(accepted(world.count), 1)
        assertEquals(accepted(world.merges).size, 1)
        assertEquals(accepted(world.session), None)
        assertEquals(
          result.mode,
          Report.Mode.Applied(
            accepted(world.merges).head.header.planHash.get,
            Some(Backup.File("before.dump")),
            Map.empty,
            Some(Vector.empty),
            Some(Report.LogEntry(1)),
            Some(Report.Count(0))
          )
        )
        val replay = accepted(run(world, Fault.None))
        assertEquals(replay.mergeId, None)
        assertEquals(accepted(world.count), 1)
        assertEquals(accepted(world.merges).size, 1)
      }
    Vector(Fault.Backup, Fault.Writer, Fault.Journal, Fault.FollowUps, Fault.Finish).foreach { fault =>
      test(s"${twin.toString}: ${fault.toString} failure leaves no imported rows or merge history"):
        fixture(twin) { world =>
          assertEquals(run(world, fault).left.map(_.toVector), Left(refused.toVector))
          assertEquals(accepted(world.count), 0)
          assertEquals(accepted(world.merges), Vector.empty)
          assert(accepted(world.session).nonEmpty)
        }
    }
    Vector(Fault.ConcurrentBackup, Fault.ConcurrentStage).foreach { fault =>
      test(s"${twin.toString}: ${fault.toString} refuses a changed backup preimage"):
        fixture(twin) { world =>
          assertEquals(run(world, fault).left.map(_.toVector), Left(Vector(Bundle.Refused.ConcurrentSnapshot)))
          assertEquals(accepted(world.count), 1)
          assertEquals(accepted(world.merges), Vector.empty)
        }
    }
    test(s"${twin.toString}: a stale plan refuses without backup or writes"):
      fixture(twin) { world =>
        assert(run(world, Fault.None, Some(MergePlanner.Hash("stale"))).isLeft)
        assertEquals(accepted(world.count), 0)
        assertEquals(accepted(world.merges), Vector.empty)
      }
    test(s"${twin.toString}: a zero-change apply drops its completed session without backup"):
      fixture(twin) { world =>
        val _ = accepted(world.change())
        val result = accepted(run(world, Fault.Backup))
        assertEquals(result.mergeId, None)
        assertEquals(accepted(world.session), None)
        assertEquals(accepted(world.merges), Vector.empty)
      }
  }
