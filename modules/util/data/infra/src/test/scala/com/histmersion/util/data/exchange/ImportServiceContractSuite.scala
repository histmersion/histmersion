package com.histmersion
package util.data.exchange

import domain.kernel.creator.Creator
import domain.kernel.database.{Transactor, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.data.maintenance.Permit
import util.data.registry.Contribution
import util.database.{Instance, Schema, SharedMemory, SharedState, SharedTransactor, TestDatabase}
import util.database.Sql.{rows, written}
import util.identity.Origin
import util.nonempty.NonEmptyVector
import util.storage.{Files, Location}

import com.augustnagro.magnum.sql
import munit.FunSuite

import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

final class ImportServiceContractSuite extends FunSuite:
  private enum Twin:
    case Database, Memory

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
      placeOverlapAtLeast = similarity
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
    def next(): Either[Problems, Option[Vector[Byte]]] = Right(None)

  private def reader(validation: Vector[Problems]): MergePlans.Reader = new MergePlans.Reader:
    def read[A](input: Bundle.Input^)(work: (MergePlans.Opened^ -> Either[Problems, A])^): Either[Problems, A] =
      val _ = input
      work(new MergePlans.Opened:
        def manifest: Bundle.Manifest = ImportServiceContractSuite.this.manifest
        def entries: Vector[PlanMerge.Entry] = Vector.empty
        def problems: Vector[Problems] = validation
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
    def originals: Vector[ImportBindings.Original] = Vector.empty

  private trait World extends ImportBindings.Writer:
    def count: Either[Problems, Int]
    def change(): Either[Problems, Unit]
    def service(
        snapshots: MergePlanner.Snapshots,
        reader: MergePlans.Reader,
        staging: ImportBindings.Staging,
        permit: Permit
    ): ImportService^
    def owner: Contribution.Owner = Contribution.Owner("probe")

  final private class MemoryWorld(memory: SharedMemory, state: SharedState[Int]) extends World:
    def count: Either[Problems, Int] = Right(state.get())
    def change(): Either[Problems, Unit] = state.joined {
      state.set(state.get() + 1)
      Right(())
    }
    def write(batch: ImportBindings.Batch, creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] =
      val _ = (batch, creator)
      change().flatMap(_ => Left(refused))
    def service(
        snapshots: MergePlanner.Snapshots,
        reader: MergePlans.Reader,
        staging: ImportBindings.Staging,
        permit: Permit
    ): ImportService^ = ImportService.InMemory(memory.cell(()), snapshots, reader, staging, Vector(this), permit)

  final private class DatabaseWorld(transactor: Transactor & SharedTransactor) extends World:
    def count: Either[Problems, Int] = transactor.read(sql"SELECT n FROM import_probe".query[Int].rows.map(_.head))
    def change(): Either[Problems, Unit] = transactor.write {
      val _ = sql"UPDATE import_probe SET n = n + 1".update.written
      Right(())
    }
    def write(batch: ImportBindings.Batch, creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] =
      val _ = (batch, creator)
      val _ = sql"UPDATE import_probe SET n = n + 1".update.written
      Left(refused)
    def service(
        snapshots: MergePlanner.Snapshots,
        reader: MergePlans.Reader,
        staging: ImportBindings.Staging,
        permit: Permit
    ): ImportService^ = ImportService(transactor, transactor, snapshots, reader, staging, Vector(this), permit)

  private def fixture(twin: Twin)(work: World => Unit): Unit = twin match
    case Twin.Memory =>
      val memory = SharedMemory()
      work(MemoryWorld(memory, memory.cell(0)))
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
          work(DatabaseWorld(transactor))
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
    StoredImports(Vector(preparation), Files.inMemory(Location.Scratch), Bundle.Chunk(4096))

  private def run(service: ImportService^, preview: Report.Preview): Either[Problems, ImportService.Result] =
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    service.importFile(input, MergePlans.Resolutions(Vector.empty, None), settings, preview, Creator.unrecorded)

  Twin.values.foreach { twin =>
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
