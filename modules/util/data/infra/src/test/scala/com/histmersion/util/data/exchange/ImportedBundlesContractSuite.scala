package com.histmersion
package util.data.exchange

import domain.kernel.creator.Creator
import domain.kernel.database.{Transactor, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.data.backup.Backup
import util.data.maintenance.Permit
import util.data.registry.{Contribution, OwnedTable, Registry}
import util.database.{Instance, Schema, SharedMemory, SharedState, SharedTransactor, TestDatabase}
import util.database.Sql.{rows, written}
import util.identity.Origin
import util.nonempty.NonEmptyVector
import util.storage.{Files, Location}

import com.augustnagro.magnum.sql
import munit.FunSuite

import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

final class ImportedBundlesContractSuite extends FunSuite:
  private enum Twin:
    case Database, Memory

  private enum Writing:
    case Accept, Refuse, RefuseHistory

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
      minhashSeed = MinHash.Seed(0x9e3779b9)
    )

  private def manifest: Bundle.Manifest = Bundle.Manifest(
    Bundle.Format.current,
    Bundle.Version.current,
    Schema.Version("116"),
    Id.of[Bundle](UUID(0L, 7L)),
    Bundle.Instance(Id.of[Origin](UUID(0L, 1L)), None),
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
  )

  private def refused: Problems = NonEmptyVector.one(Bundle.Refused.InvalidPage)

  private def input: Bundle.Input = new Bundle.Input:
    def next(): Either[Problems, Option[Bundle.Part]] = Right(None)

  private def reader(validation: Vector[Problems]): MergePlans.Reader = new MergePlans.Reader:
    def read[A](input: Bundle.Input^)(work: (MergePlans.Opened^ -> Either[Problems, A])^): Either[Problems, A] =
      val _ = input
      work(new MergePlans.Opened:
        def digest: Bundle.Digest = BundleEncoding.sha256(Vector.empty)
        def manifest: Bundle.Manifest = ImportedBundlesContractSuite.this.manifest
        def entries: Vector[PlanMerge.Entry] = Vector.empty
        def problems: Vector[Problems] = validation
        def describe(digest: Bundle.Digest): Either[Problems, Bundle.Blob] =
          Left(NonEmptyVector.one(Bundle.Refused.MissingBlob(digest)))
        def texts(digests: Set[Bundle.Digest]): Either[Problems, Map[Bundle.Digest, Diff3.Text]] =
          val _ = digests
          Right(Map.empty)
        def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
          val _ = work
          Left(NonEmptyVector.one(Bundle.Refused.MissingBlob(blob.sha256))))

  final private case class Captured(value: Int) extends MergePlanner.Detached

  private def snapshots(world: World): MergePlanner.Snapshots = new MergePlanner.Snapshots:
    def detached(request: MergePlanner.Request): Either[Problems, MergePlanner.Detached] =
      val _ = request
      world.count.map(Captured(_))
    def materialized(
        request: MergePlanner.Request,
        detached: MergePlanner.Detached
    ): Either[Problems, MergePlanner.Input] =
      val _ = detached
      Right(
        MergePlanner.Input(
          request.manifest,
          request.manifest.instance,
          PlanRuns(Vector.empty),
          Map.empty,
          Map.empty,
          Set.empty,
          Set.empty,
          Map.empty,
          Map.empty,
          request.problems
        )
      )

  final private case class Batch() extends ImportBindings.Batch:
    def owner: Contribution.Owner = Contribution.Owner("probe")
    def entries: Vector[Entry] = Vector(
      Entry(
        Kind.Source.entry,
        Some(Kind.Source),
        Some(Schema.Table("sources")),
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(1))),
        Vector.empty
      )
    )
    def originals: Vector[ImportBindings.Original] = Vector.empty
    def blobs: Set[Bundle.Digest] = Set.empty

  private trait World extends ImportBindings.Writer:
    def count: Either[Problems, Int]
    def change(): Either[Problems, Unit]
    def service(
        snapshots: MergePlanner.Snapshots,
        reader: MergePlans.Reader,
        staging: ImportBindings.Staging,
        permit: Permit
    ): ImportedBundles^
    def owner: Contribution.Owner = Contribution.Owner("probe")

  private def history(writing: Writing): ImportHistory = new ImportHistory:
    def record(plan: MergePlanner.Result, digest: Bundle.Digest, blobs: Report.Count, creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Option[Id[History.Merge]]] =
      val _ = (plan, digest, blobs, creator)
      writing match
        case Writing.RefuseHistory           => Left(refused)
        case Writing.Accept | Writing.Refuse => Right(None)

  final private class MemoryWorld(memory: SharedMemory, state: SharedState[Int], writing: Writing) extends World:
    def count: Either[Problems, Int] = Right(state.get())
    def change(): Either[Problems, Unit] = state.joined {
      state.set(state.get() + 1)
      Right(())
    }
    def write(
        batch: ImportBindings.Batch,
        dispatch: ImportBindings.Dispatch,
        creator: Creator,
        blobs: ImportBindings.Blobs^
    )(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] =
      val _ = (batch, dispatch, creator, blobs)
      change().flatMap(_ => written(writing))
    def service(
        snapshots: MergePlanner.Snapshots,
        reader: MergePlans.Reader,
        staging: ImportBindings.Staging,
        permit: Permit
    ): ImportedBundles^ =
      ImportedBundles.InMemory(memory.cell(()), snapshots, reader, staging, Vector(this), history(writing), permit)

  final private class DatabaseWorld(transactor: Transactor & SharedTransactor, writing: Writing) extends World:
    def count: Either[Problems, Int] = transactor.read(sql"SELECT n FROM import_probe".query[Int].rows.map(_.head))
    def change(): Either[Problems, Unit] = transactor.write {
      val _ = sql"UPDATE import_probe SET n = n + 1".update.written
      Right(())
    }
    def write(
        batch: ImportBindings.Batch,
        dispatch: ImportBindings.Dispatch,
        creator: Creator,
        blobs: ImportBindings.Blobs^
    )(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] =
      val _ = (batch, dispatch, creator, blobs)
      val _ = sql"UPDATE import_probe SET n = n + 1".update.written
      written(writing)
    def service(
        snapshots: MergePlanner.Snapshots,
        reader: MergePlans.Reader,
        staging: ImportBindings.Staging,
        permit: Permit
    ): ImportedBundles^ =
      ImportedBundles(
        transactor,
        transactor,
        snapshots,
        reader,
        staging,
        Vector(this),
        StoredImportModes(),
        history(writing),
        permit
      )

  private def written(writing: Writing): Either[Problems, Unit] = writing match
    case Writing.Accept | Writing.RefuseHistory => Right(())
    case Writing.Refuse                         => Left(refused)

  private def fixture(twin: Twin, writing: Writing = Writing.Refuse)(work: World => Unit): Unit = twin match
    case Twin.Memory =>
      val memory = SharedMemory()
      work(MemoryWorld(memory, memory.cell(0), writing))
    case Twin.Database =>
      TestDatabase.scratch("import-service") { settings =>
        TestDatabase.opened(settings, Instance.Holder("import-service")) { database =>
          val transactor = database.transactor
          assertEquals(
            transactor.write {
              val _ = sql"CREATE TABLE import_probe(n integer NOT NULL)".update.written
              val _ = sql"INSERT INTO import_probe(n) VALUES (0)".update.written
              Right(())
            },
            Right(())
          )
          work(DatabaseWorld(transactor, writing))
        }
      }

  private def staging(world: World, preparations: AtomicInteger, concurrent: Boolean): ImportBindings.Staging =
    val preparation = new ImportBindings.Preparation:
      def prepare(
          plan: MergePlanner.Result,
          creator: Creator,
          blobs: ImportBindings.Blobs^
      ): Either[Problems, ImportBindings.Batch] =
        val _ = (plan, creator)
        val _ = blobs
        val _ = preparations.incrementAndGet()
        (if concurrent then world.change() else Right(())).map(_ => Batch())
    val registry = Registry
      .from(
        Vector(
          Contribution(
            Contribution.Owner("probe"),
            Vector.empty,
            tables = Vector(OwnedTable.carried(Schema.Table("sources"))),
            carried = Batch().entries
          )
        )
      )
      .fold(conflict => fail(conflict.toString), identity)
    StoredImports(Vector(preparation), Files.inMemory(Location.Scratch), Bundle.Chunk(4096), registry)

  private def run(service: ImportedBundles^, preview: Report.Preview): Either[Problems, ImportedBundles.Result] =
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    service.importFile(input, MergePlans.Resolutions(Vector.empty, None), settings, preview, Creator.unrecorded)

  Twin.values.foreach { twin =>
    test(s"${twin.toString}: history refusal rolls back previously successful owner writes"):
      fixture(twin, Writing.RefuseHistory) { world =>
        val prepared = AtomicInteger(0)
        val permit = Permit()
        val service =
          world.service(snapshots(world), reader(Vector.empty), staging(world, prepared, concurrent = false), permit)
        assertEquals(run(service, Report.Preview.Apply).left.map(_.toVector), Left(refused.toVector))
        assertEquals(world.count, Right(0))
        assertEquals(prepared.get(), 1)
        assertEquals(permit.active, None)
      }

    test(s"${twin.toString}: successful import commits its owner writes and releases admission"):
      fixture(twin, Writing.Accept) { world =>
        val prepared = AtomicInteger(0)
        val permit = Permit()
        val service =
          world.service(snapshots(world), reader(Vector.empty), staging(world, prepared, concurrent = false), permit)
        val result = run(service, Report.Preview.Apply).fold(problems => fail(problems.toString), identity)
        assertEquals(result.applied, Report.Status.Applied)
        assertEquals(result.digest, BundleEncoding.sha256(Vector.empty))
        assertEquals(result.blobs, Report.Count(0))
        assertEquals(result.mergeId, None)
        assertEquals(world.count, Right(1))
        assertEquals(prepared.get(), 1)
        assertEquals(permit.active, None)
      }

    test(s"${twin.toString}: an applied import is backed up first; a dry run is not; no backup, no write"):
      fixture(twin, Writing.Accept) { world =>
        val prepared = AtomicInteger(0)
        val taken = AtomicInteger(0)
        val failing = AtomicInteger(0)
        def backups(refuse: Boolean): MergeApply.Backups = new MergeApply.Backups:
          def create(creator: Creator)(using Granted.SettingsWrite): Either[Problems, Backup.File] =
            val _ = creator
            if refuse then
              val _ = failing.incrementAndGet()
              Left(refused)
            else
              assertEquals(world.count, Right(0), "the backup is taken before the import writes")
              val _ = taken.incrementAndGet()
              Right(Backup.File("histmersion-20261223T101112Z.dump"))
        def service(refuse: Boolean): ImportedBundles^ = ImportedBundles.backedUp(
          world.service(snapshots(world), reader(Vector.empty), staging(world, prepared, concurrent = false), Permit()),
          backups(refuse)
        )
        assertEquals(run(service(refuse = false), Report.Preview.Preview).map(_.backup), Right(None))
        assertEquals(taken.get(), 0)
        assertEquals(run(service(refuse = true), Report.Preview.Apply).left.map(_.toVector), Left(refused.toVector))
        assertEquals((failing.get(), prepared.get(), world.count), (1, 0, Right(0)))
        val result =
          run(service(refuse = false), Report.Preview.Apply).fold(problems => fail(problems.toString), identity)
        assertEquals(result.backup, Some(Backup.File("histmersion-20261223T101112Z.dump")))
        assertEquals((taken.get(), world.count), (1, Right(1)))
      }

    test(s"${twin.toString}: dry run does not prepare or write"):
      fixture(twin) { world =>
        val prepared = AtomicInteger(0)
        val service =
          world.service(snapshots(world), reader(Vector.empty), staging(world, prepared, concurrent = false), Permit())
        assertEquals(run(service, Report.Preview.Preview).map(_.applied), Right(Report.Status.Skipped))
        assertEquals(prepared.get(), 0)
        assertEquals(world.count, Right(0))
      }

    test(s"${twin.toString}: validation problems do not prepare or write"):
      fixture(twin) { world =>
        val prepared = AtomicInteger(0)
        val service = world.service(
          snapshots(world),
          reader(Vector(refused)),
          staging(world, prepared, concurrent = false),
          Permit()
        )
        assertEquals(run(service, Report.Preview.Apply).map(_.applied), Right(Report.Status.Skipped))
        assertEquals(prepared.get(), 0)
        assertEquals(world.count, Right(0))
      }

    test(s"${twin.toString}: stale snapshot refuses before writer dispatch"):
      fixture(twin) { world =>
        val prepared = AtomicInteger(0)
        val service =
          world.service(snapshots(world), reader(Vector.empty), staging(world, prepared, concurrent = true), Permit())
        assertEquals(
          run(service, Report.Preview.Apply).left.map(_.toVector),
          Left(Vector(Bundle.Refused.ConcurrentSnapshot))
        )
        assertEquals(prepared.get(), 1)
        assertEquals(world.count, Right(1))
      }

    test(s"${twin.toString}: writer refusal rolls back and releases admission"):
      fixture(twin) { world =>
        val prepared = AtomicInteger(0)
        val permit = Permit()
        val service =
          world.service(snapshots(world), reader(Vector.empty), staging(world, prepared, concurrent = false), permit)
        assertEquals(run(service, Report.Preview.Apply).left.map(_.toVector), Left(refused.toVector))
        assertEquals(prepared.get(), 1)
        assertEquals(world.count, Right(0))
        assertEquals(permit.active, None)
        val held = permit.reserve(Permit.Operation.Backup).toOption.get
        assertEquals(run(service, Report.Preview.Apply).left.map(_.toVector), Left(Vector(Permit.Refused.Busy)))
        assertEquals(prepared.get(), 1)
        held.cancel()
      }
  }
