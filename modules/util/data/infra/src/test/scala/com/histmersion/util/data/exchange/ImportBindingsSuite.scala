package com.histmersion
package util.data.exchange

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.data.registry.{Contribution, OwnedTable, Registry}
import util.database.{Schema, SharedMemory, SharedState}
import util.identity.Origin
import util.nonempty.NonEmptyVector
import util.storage.{Content, Files, Key, Location}

import munit.FunSuite

import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

final class ImportBindingsSuite extends FunSuite:
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  private def registry: Registry = Registry
    .from(
      Vector(
        Contribution(
          Contribution.Owner("probe"),
          Vector.empty,
          tables = Vector(OwnedTable.carried(Schema.Table("sources"))),
          carried = Rows(Bundle.Payload("probe")).entries
        )
      )
    )
    .fold(conflict => fail(conflict.toString), identity)

  final private case class Rows(
      payload: Bundle.Payload,
      originals: Vector[ImportBindings.Original] = Vector.empty
  ) extends ImportBindings.Batch:
    def owner: Contribution.Owner = Contribution.Owner("probe")
    def blobs: Set[Bundle.Digest] = originals.map(_.blob.sha256).toSet
    def entries: Vector[Entry] = Vector(
      Entry(
        Kind.Source.entry,
        Some(Kind.Source),
        Some(Schema.Table("sources")),
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(1))),
        Vector.empty
      )
    )

  final private class Preparation(files: Files) extends ImportBindings.Preparation:
    def prepare(
        plan: MergePlanner.Result,
        creator: Creator,
        blobs: ImportBindings.Blobs^
    ): Either[Problems, ImportBindings.Batch] =
      val _ = (plan, creator, blobs)
      files.read(Key("body")).map(content => Rows(Bundle.Payload.read(content.text)))

  final private class Writer(state: SharedState[Vector[Bundle.Payload]]) extends ImportBindings.Writer:
    def owner: Contribution.Owner = Contribution.Owner("probe")
    def write(
        batch: ImportBindings.Batch,
        dispatch: ImportBindings.Dispatch,
        creator: Creator,
        blobs: ImportBindings.Blobs^
    )(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] =
      val _ = (dispatch, creator, blobs)
      batch match
        case rows: Rows =>
          state.joined {
            state.set(state.get() :+ rows.payload)
            Right(())
          }
        case _ => Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))

  private def plan: MergePlanner.Result =
    val instance = Bundle.Instance(Id.of[Origin](UUID(0L, 1L)), None)
    val manifest = Bundle.Manifest(
      Bundle.Format.current,
      Bundle.Version.current,
      Schema.Version("116"),
      Id.of[Bundle](UUID(0L, 7L)),
      instance,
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
    value(
      MergePlanner.decide(
        MergePlanner.Input(
          manifest,
          instance,
          PlanRuns(Vector.empty),
          Map.empty,
          Map.empty,
          Set.empty,
          Set.empty,
          Map.empty,
          Map.empty,
          Vector.empty
        ),
        Vector.empty,
        None
      )
    )

  test("preparation file access stays outside the database-only dispatch and shared rollback"):
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    val files = Files.inMemory(Location.Scratch)
    value(files.write(Key("body"), Content.utf8("prepared body")))
    val memory = SharedMemory()
    val rows = memory.cell(Vector.empty[Bundle.Payload])
    val staging = StoredImports(Vector(Preparation(files)), files, Bundle.Chunk(4096), registry)
    val writers = Vector(Writer(rows))
    val preparedPlan = plan
    val creator = Creator.unrecorded
    val refused = NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot)
    val blobs = new ImportBindings.Blobs:
      def texts(digests: Set[Bundle.Digest]): Either[Problems, Map[Bundle.Digest, Diff3.Text]] =
        val _ = digests
        Right(Map.empty)
      def describe(digest: Bundle.Digest): Either[Problems, Bundle.Blob] =
        Left(NonEmptyVector.one(Bundle.Refused.MissingBlob(digest)))
      def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
        val _ = work
        Left(NonEmptyVector.one(Bundle.Refused.MissingBlob(blob.sha256)))
    val result = staging.staged(preparedPlan, creator, blobs) { prepared =>
      memory.atomically {
        given WriteTx = new WriteTx {}
        prepared.write(writers, creator, ImportBindings.Modes.InMemory()).flatMap(_ => Left(refused))
      }
    }
    assertEquals(result, Left(refused))
    assertEquals(rows.get(), Vector.empty)
    assertEquals(
      staging.staged(preparedPlan, creator, blobs) { prepared =>
        memory.atomically {
          given WriteTx = new WriteTx {}
          prepared.write(writers, creator, ImportBindings.Modes.InMemory())
        }
      },
      Right(())
    )
    assertEquals(rows.get(), Vector(Bundle.Payload("prepared body")))

  private enum Store:
    case Mounted, Memory

  final private case class Phases(owner: Contribution.Owner, entries: Vector[Entry]) extends ImportBindings.Batch:
    def originals: Vector[ImportBindings.Original] = Vector.empty
    def blobs: Set[Bundle.Digest] = Set.empty

  final private class Detached(batch: ImportBindings.Batch) extends ImportBindings.Preparation:
    def prepare(
        plan: MergePlanner.Result,
        creator: Creator,
        blobs: ImportBindings.Blobs^
    ): Either[Problems, ImportBindings.Batch] =
      val _ = (plan, creator)
      val _ = blobs
      Right(batch)

  final private class Trace(
      val owner: Contribution.Owner,
      state: SharedState[Vector[ImportBindings.Dispatch]]
  ) extends ImportBindings.Writer:
    def write(
        batch: ImportBindings.Batch,
        dispatch: ImportBindings.Dispatch,
        creator: Creator,
        blobs: ImportBindings.Blobs^
    )(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] =
      val _ = (batch, creator, blobs)
      state.joined {
        state.set(state.get() :+ dispatch)
        Right(())
      }

  test("dispatch orders stages and ranks across owners and refuses duplicate bindings before writing"):
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    val memory = SharedMemory()
    val recorded = memory.cell(Vector.empty[ImportBindings.Dispatch])
    val first = Contribution.Owner("first")
    val second = Contribution.Owner("second")
    val source = Entry(
      Kind.Source.entry,
      Some(Kind.Source),
      Some(Schema.Table("sources")),
      Vector(Entry.Step(Entry.Stage.Derived, Entry.Rank(1)), Entry.Step(Entry.Stage.Rows, Entry.Rank(20))),
      Vector.empty
    )
    val finding = Entry(
      Kind.Finding.entry,
      Some(Kind.Finding),
      Some(Schema.Table("findings")),
      Vector(Entry.Step(Entry.Stage.AfterBlobs, Entry.Rank(1)), Entry.Step(Entry.Stage.Rows, Entry.Rank(10))),
      Vector.empty
    )
    val staging = StoredImports(
      Vector(Detached(Phases(first, Vector(source))), Detached(Phases(second, Vector(finding)))),
      Files.inMemory(Location.Scratch),
      Bundle.Chunk(4096),
      Registry
        .from(
          Vector(
            Contribution(
              first,
              Vector.empty,
              tables = Vector(OwnedTable.carried(Schema.Table("sources"))),
              carried = Vector(source)
            ),
            Contribution(
              second,
              Vector.empty,
              tables = Vector(OwnedTable.carried(Schema.Table("findings"))),
              carried = Vector(finding)
            )
          )
        )
        .fold(conflict => fail(conflict.toString), identity)
    )
    val left = Trace(first, recorded)
    val right = Trace(second, recorded)
    val writers = Vector(left, right)
    val creator = Creator.unrecorded
    val preparedPlan = plan
    val archive = blobs(Vector.empty, AtomicInteger(0))
    assertEquals(
      staging.staged(preparedPlan, creator, archive) { prepared =>
        memory.atomically {
          given WriteTx = new WriteTx {}
          prepared.write(writers, creator, ImportBindings.Modes.InMemory())
        }
      },
      Right(())
    )
    assertEquals(
      recorded.get(),
      Vector(
        ImportBindings.Dispatch(second, finding.name, Entry.Step(Entry.Stage.Rows, Entry.Rank(10))),
        ImportBindings.Dispatch(first, source.name, Entry.Step(Entry.Stage.Rows, Entry.Rank(20))),
        ImportBindings.Dispatch(second, finding.name, Entry.Step(Entry.Stage.AfterBlobs, Entry.Rank(1))),
        ImportBindings.Dispatch(first, source.name, Entry.Step(Entry.Stage.Derived, Entry.Rank(1)))
      )
    )
    recorded.set(Vector.empty)
    val duplicate = Vector(left, left, right)
    val result = staging.staged(preparedPlan, creator, archive) { prepared =>
      memory.atomically {
        given WriteTx = new WriteTx {}
        prepared.write(duplicate, creator, ImportBindings.Modes.InMemory())
      }
    }
    assertEquals(result.left.map(_.toVector), Left(Vector(Bundle.Refused.MissingBinding(first, source.name))))
    assertEquals(recorded.get(), Vector.empty)

  private def stored(store: Store)(work: Files^ ?=> Unit): Unit = store match
    case Store.Memory  => work(using Files.inMemory(Location.Scratch))
    case Store.Mounted => value(Files.temporary(Location.Scratch)(work))

  private def originals(files: Files, bytes: Vector[Byte], expected: Bundle.Blob): ImportBindings.Staging =
    val preparation = new ImportBindings.Preparation:
      def prepare(
          plan: MergePlanner.Result,
          creator: Creator,
          blobs: ImportBindings.Blobs^
      ): Either[Problems, ImportBindings.Batch] =
        val _ = (plan, creator)
        val _ = blobs
        Right(
          Rows(
            Bundle.Payload("original"),
            Vector(ImportBindings.Original(files.path(Key.Root), Key("original.bin"), Key("pending.part"), expected))
          )
        )
    val _ = bytes
    StoredImports(Vector(preparation), files, Bundle.Chunk(4096), registry)

  private def blobs(bytes: Vector[Byte], reads: AtomicInteger): ImportBindings.Blobs = new ImportBindings.Blobs:
    def texts(digests: Set[Bundle.Digest]): Either[Problems, Map[Bundle.Digest, Diff3.Text]] =
      val _ = digests
      Right(Map.empty)
    def describe(digest: Bundle.Digest): Either[Problems, Bundle.Blob] =
      val _ = digest
      Right(Bundle.Blob(BundleEncoding.sha256(bytes), Bundle.Bytes(100000L)))
    def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
      val _ = blob
      work(new Bundle.Input:
        private val offset = AtomicInteger(0)
        def next(): Either[Problems, Option[Bundle.Part]] =
          val _ = reads.incrementAndGet()
          val at = offset.getAndAdd(4096)
          Right(Option.when(at < bytes.size)(Bundle.Part.from(bytes.slice(at, at + 4096)))))

  Store.values.foreach { store =>
    test(s"${store.toString}: originals stream before dispatch and cleanup follows refusal"):
      given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
      stored(store) {
        val files = summon[Files]
        val bytes = Vector.fill(100000)(1.toByte)
        val expected = Bundle.Blob(BundleEncoding.sha256(bytes), Bundle.Bytes(100000L))
        val staging = originals(files, bytes, expected)
        val reads = AtomicInteger(0)
        val refused = NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot)
        val declined: Either[Problems, Unit] = Left(refused)
        val accepted: Either[Problems, Unit] = Right(())
        val result = staging.staged[Unit](plan, Creator.unrecorded, blobs(bytes, reads)) { _ =>
          assertEquals(files.read(Key("original.bin")).map(_.toBytes.toVector), Right(bytes))
          declined
        }
        assertEquals(result, Left(refused))
        assert(reads.get() > 2)
        assertEquals(files.list(Key.Root), Right(Vector.empty))
        assertEquals(staging.staged[Unit](plan, Creator.unrecorded, blobs(bytes, reads))(_ => accepted), Right(()))
        assertEquals(files.read(Key("original.bin")).map(_.toBytes.toVector), Right(bytes))
        assert(!files.exists(Key("pending.part")))
        val before = reads.get()
        assertEquals(staging.staged[Unit](plan, Creator.unrecorded, blobs(bytes, reads))(_ => declined), Left(refused))
        assertEquals(reads.get(), before)
        assertEquals(files.read(Key("original.bin")).map(_.toBytes.toVector), Right(bytes))
      }

    test(s"${store.toString}: corrupt originals never publish or dispatch"):
      given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
      stored(store) {
        val files = summon[Files]
        val expected = Bundle.Blob(BundleEncoding.sha256(Vector(1.toByte)), Bundle.Bytes(1L))
        val staging = originals(files, Vector(2.toByte), expected)
        val dispatched = AtomicInteger(0)
        val accepted: Either[Problems, Unit] = Right(())
        val result = staging.staged[Unit](plan, Creator.unrecorded, blobs(Vector(2.toByte), AtomicInteger(0))) { _ =>
          val _ = dispatched.incrementAndGet()
          accepted
        }
        assertEquals(result.left.map(_.toVector), Left(Vector(Bundle.Refused.Checksum(Entry.Name("pending.part")))))
        assertEquals(dispatched.get(), 0)
        assertEquals(files.list(Key.Root), Right(Vector.empty))
      }
  }
