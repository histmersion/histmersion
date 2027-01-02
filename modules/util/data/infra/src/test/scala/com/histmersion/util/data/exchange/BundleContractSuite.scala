package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.data.maintenance.Permit
import util.data.registry.Contribution
import util.data.stored.StoredBundleReferences
import util.database.Schema
import util.identity.Origin
import util.nonempty.NonEmptyVector
import util.runtime.Live
import util.storage.{Content, Files, Key, Location, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.UUID
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

final class BundleContractSuite extends FunSuite:
  private enum Twin:
    case Mounted, Memory

  private enum Decoding:
    case Records, Refused

  private def readGrant: Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
  private def writeGrant: Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
  private def settings: Bundle.Settings = Bundle.Settings(
    Root("bundles"),
    Duration.ofDays(1),
    Bundle.PageSize(2),
    Bundle.Chunk(4096),
    upload = Bundle.Bytes(10485760L),
    record = Bundle.Bytes(1048576L),
    manifest = Bundle.Bytes(1048576L)
  )
  private def metadata: Bundle.Metadata = Bundle.Metadata(
    Schema.Version("116"),
    Bundle.Instance(Id.of[Origin](UUID.fromString("01910000-0000-7000-8000-0000000000aa")), None),
    Some(Bundle.Time.at(Instant.parse("2026-12-13T00:00:00Z"))),
    Bundle.Reference(
      places = Bundle.Reference.Count(0),
      placesDigest = None,
      periods = Bundle.Reference.Count(0),
      periodsDigest = None
    )
  )
  private def entry: Entry = Entry(
    Kind.Source.entry,
    Some(Kind.Source),
    Some(Schema.Table("sources")),
    Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(10))),
    Vector(Entry.Blob.Body)
  )
  private def blobBytes: Vector[Byte] = Vector.tabulate(10000)(_.toByte)
  private def blob: Bundle.Blob = Bundle.Blob(BundleEncoding.sha256(blobBytes), Bundle.Bytes(10000L))
  private def payload: Bundle.Payload = recorded("")
  private def recorded(fields: String): Bundle.Payload = Bundle.Payload.read(
    """{"uid":"01920000-0000-7000-8000-000000000001","origin":"01910000-0000-7000-8000-0000000000aa","updatedAt":"2026-12-13T00:00:00Z","title":"synthetic"""" + fields + ""","bodySha256":""" + writeToString(
      blob.sha256
    ) + "}"
  )

  final private class Input(bytes: Vector[Byte]) extends Bundle.Input:
    private val at = AtomicInteger(0)
    def next(): Either[Problems, Option[Bundle.Part]] =
      val offset = at.getAndAdd(4096)
      Right(Option.when(offset < bytes.size)(Bundle.Part.from(bytes.slice(offset, offset + 4096))))

  private def source: Bundle.Source = checkedSource(Decoding.Records)

  private def checkedSource(decoding: Decoding, record: Bundle.Payload = payload): Bundle.Source = new Bundle.Source:
    def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.References] =
      decoding match
        case Decoding.Records => StoredBundleReferences.read(entry, payload, line)
        case Decoding.Refused => Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line)))
    def entries: Vector[(Contribution.Owner, Entry)] = Vector(Contribution.Owner("library") -> entry)
    def metadata(scope: Bundle.Scope): Either[Problems, Bundle.Metadata] =
      val _ = scope
      val value = BundleContractSuite.this.metadata
      Right(
        Bundle.Metadata(
          value.schemaVersion,
          value.instance,
          if scope.since.isEmpty then value.asOf else None,
          value.reference
        )
      )
    def page(
        name: Entry.Name,
        scope: Bundle.Scope,
        after: Option[Bundle.Cursor],
        size: Bundle.PageSize
    ): Either[Problems, Bundle.Page] =
      val _ = (name, size)
      val row =
        Bundle.Row(Bundle.Cursor("one"), record, Vector(BundleContractSuite.this.blob, BundleContractSuite.this.blob))
      Right(Bundle.Page(if after.isEmpty && scope.since.isEmpty then Vector(row) else Vector.empty, None))
    def consistent(scope: Bundle.Scope, metadata: Bundle.Metadata, files: Vector[Bundle.File]): Either[Problems, Unit] =
      val _ = (scope, metadata, files)
      Right(())
    def blob[A](value: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
      val _ = value
      work(Input(blobBytes))

  private def stored[A](twin: Twin)(work: Files^ ?=> A): A = twin match
    case Twin.Memory  => work(using Files.inMemory(Location.Bundles))
    case Twin.Mounted => Files.temporary(Location.Bundles)(work).fold(problems => fail(problems.toString), identity)

  private def service(
      twin: Twin,
      files: Files,
      permit: Permit = Permit(),
      clock: Clock = Clock.fixed(Instant.parse("2026-12-13T00:00:00Z"), ZoneOffset.UTC),
      origin: Bundle.Source = source
  ): BundleService =
    val archives = StoredBundles(
      files,
      origin,
      settings,
      Schema.Version("116"),
      BundleEncoding,
      clock
    )
    twin match
      case Twin.Memory  => BundleService.InMemory(archives, permit)
      case Twin.Mounted => BundleService(archives, permit)

  private def collect(input: Bundle.Input^): Either[Problems, Vector[Byte]] =
    val bytes = Vector.newBuilder[Byte]
    var status: Either[Problems, Unit] = Right(())
    var ended = false
    while !ended && status.isRight do
      input.next() match
        case Left(problems)    => status = Left(problems)
        case Right(None)       => ended = true
        case Right(Some(part)) => bytes ++= Bundle.Part.vector(part)
    status.map(_ => bytes.result())

  private def unpack(bytes: Vector[Byte]): Vector[(StoredTar.Header, Vector[Byte])] =
    val parts = Vector.newBuilder[(StoredTar.Header, Vector[Byte])]
    StoredTar
      .read(Input(bytes), settings.chunk, settings.upload) { (header, input) =>
        collect(input).map { body => parts += ((header, body)); () }
      }
      .fold(problems => fail(problems.toString), identity)
    parts.result()

  private def pack(parts: Vector[(StoredTar.Header, Vector[Byte])]): Vector[Byte] =
    val bytes = Vector.newBuilder[Byte]
    val source = new StoredTar.Sources:
      def open[A](header: StoredTar.Header)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
        parts
          .find(_._1.path == header.path)
          .map(_._2)
          .toRight(NonEmptyVector.one(Bundle.Refused.MissingEntry(header.path)))
          .flatMap(body => work(Input(body)))
    val output = new Bundle.Output:
      def write(part: Bundle.Part): Either[Problems, Unit] =
        bytes ++= Bundle.Part.vector(part)
        Right(())
    StoredTar.write(parts.map(_._1), source, output, settings.chunk).fold(problems => fail(problems.toString), identity)
    bytes.result()

  private def corrupted(part: (StoredTar.Header, Vector[Byte])): (StoredTar.Header, Vector[Byte]) =
    val header = part._1
    val content = part._2
    if BundleEncoding.blobDigest(header.path).nonEmpty then header -> content.updated(0, (content.head ^ 1).toByte)
    else part

  test("live verification takes the current compressed-byte budget on each call"):
    stored(Twin.Memory) {
      val files = summon[Files]
      val original = service(Twin.Memory, files)
      val archive =
        original.create(Bundle.Scope(None))(using writeGrant).fold(problems => fail(problems.toString), identity)
      val bytes =
        original.download(archive.sha256)(collect)(using readGrant).fold(problems => fail(problems.toString), identity)
      val limits = AtomicReference(
        Bundle.Settings(
          settings.directory,
          settings.stale,
          settings.page,
          settings.chunk,
          Bundle.Bytes(1L),
          record = settings.record,
          manifest = settings.manifest
        )
      )
      val changing = new Live[Bundle.Settings]:
        def current: Bundle.Settings = limits.get()
      val manifests = new Bundle.Manifests:
        def encoded(manifest: Bundle.Manifest): Bundle.Payload =
          Bundle.Payload.read(Content.from(BundleEncoding.manifest(manifest).iterator).text)
        def decoded(payload: Bundle.Payload): Either[Problems, Bundle.Manifest] =
          BundleEncoding.manifest(Bundle.Payload.text(payload).getBytes(UTF_8).toVector)
      val bundles = LiveBundles(
        changing,
        source,
        Schema.Version("116"),
        manifests,
        Clock.fixed(Instant.parse("2026-12-13T00:00:00Z"), ZoneOffset.UTC)
      )
      val refused = bundles.verify(Input(bytes)).fold(problems => fail(problems.toString), identity)
      assertEquals(refused.ok, Bundle.Check.Failed)
      assert(refused.problems.flatMap(_.toVector).contains(Bundle.Refused.SizeExceeded))
      limits.set(settings)
      assertEquals(bundles.verify(Input(bytes)).map(_.ok), Right(Bundle.Check.Passed))
    }

  Twin.values.foreach { twin =>
    test(s"${twin.toString}: planning reads detached records and requested text without retaining archive files"):
      stored(twin) {
        val files = summon[Files]
        val bundles = service(twin, files)
        val created =
          bundles.create(Bundle.Scope(None))(using writeGrant).fold(problems => fail(problems.toString), identity)
        val bytes =
          bundles.download(created.sha256)(collect)(using readGrant).fold(problems => fail(problems.toString), identity)
        val archives = StoredBundles(
          files,
          source,
          settings,
          Schema.Version("116"),
          BundleEncoding,
          Clock.fixed(Instant.parse("2026-12-13T00:00:00Z"), ZoneOffset.UTC)
        )
        val before = files.list(Key.Root)
        val planned = archives.read(Input(bytes)) { opened =>
          assertEquals(opened.manifest, created.manifest)
          assertEquals(opened.problems, Vector.empty)
          assertEquals(opened.entries.map(_.name), Vector(entry.name))
          assertEquals(opened.texts(Set.empty), Right(Map.empty))
          opened.texts(Set(blob.sha256)).map { texts =>
            assertEquals(texts.keySet, Set(blob.sha256))
            assertEquals(texts(blob.sha256), Diff3.Text.lift.carried(BodyText.of(blobBytes)))
          }
        }
        assertEquals(planned, Right(()))
        assertEquals(files.list(Key.Root), before)
        val damaged = pack(unpack(bytes).map(corrupted))
        val problems = archives.read(Input(damaged))(opened => Right(opened.problems))
        assert(problems.toOption.exists(_.flatMap(_.toVector).exists {
          case Bundle.Refused.Checksum(_) => true
          case _                          => false
        }))
        assertEquals(files.list(Key.Root), before)
        assert(archives.read(Input(Vector.empty))(_ => Right(())).isLeft)
        assertEquals(files.list(Key.Root), before)
      }

    test(s"${twin.toString}: a record's year-0 span is read corrected and re-stamped, and the change is a note"):
      stored(twin) {
        val files = summon[Files]
        val spanned = checkedSource(Decoding.Records, recorded(""","period":{"start":0,"end":5}"""))
        val bundles = service(twin, files, origin = spanned)
        val created =
          bundles.create(Bundle.Scope(None))(using writeGrant).fold(problems => fail(problems.toString), identity)
        val bytes =
          bundles.download(created.sha256)(collect)(using readGrant).fold(problems => fail(problems.toString), identity)
        val archives = StoredBundles(
          files,
          spanned,
          settings,
          Schema.Version("116"),
          BundleEncoding,
          Clock.fixed(Instant.parse("2026-12-13T00:00:00Z"), ZoneOffset.UTC)
        )
        val read = archives
          .read(Input(bytes))(opened => Right((opened.problems, opened.entries.map(_.payload), opened.notes)))
          .fold(problems => fail(problems.toString), identity)
        assertEquals(read._1, Vector.empty)
        assertEquals(read._2.size, 1)
        read._2.foreach { corrected =>
          assert(Bundle.Payload.text(corrected).contains(""""period":{"end":5,"start":1}"""), corrected.toString)
          assertEquals(BundleEncoding.checked(entry, corrected, Bundle.File.Lines(1)), Right(()))
        }
        assertEquals(read._3.size, 1)
        assert(
          read._3.forall(_.toString.contains("entities/sources.ndjson line 1: period 0..5 read as 1..5")),
          read._3.toString
        )
      }

    test(s"${twin.toString}: download metadata does not accumulate or decode record bodies"):
      stored(twin) {
        val files = summon[Files]
        val bundles = service(twin, files)
        val created =
          bundles.create(Bundle.Scope(None))(using writeGrant).fold(problems => fail(problems.toString), identity)
        val unreadable = checkedSource(Decoding.Refused)
        val archives = StoredBundles(
          files,
          unreadable,
          settings,
          Schema.Version("116"),
          BundleEncoding,
          Clock.fixed(Instant.parse("2026-12-13T00:00:00Z"), ZoneOffset.UTC)
        )
        assertEquals(archives.describe(created.sha256), Right(created))
      }

    test(s"${twin.toString}: record scanning preserves master's blank-line and final-line behavior"):
      stored(twin) {
        val bundles = service(twin, summon[Files])
        val created =
          bundles.create(Bundle.Scope(None))(using writeGrant).fold(problems => fail(problems.toString), identity)
        val bytes =
          bundles.download(created.sha256)(collect)(using readGrant).fold(problems => fail(problems.toString), identity)
        val parts = unpack(bytes)
        val body: Vector[Byte] = parts.find(_._1.path == entry.name).fold(fail("no records"))(_._2)
        Vector(body.dropRight(1), Vector('\n'.toByte) ++ body).foreach { changed =>
          val files = Vector(
            Bundle.File(
              entry.name,
              Bundle.File.Lines.of(changed.count(_ == '\n'.toByte)),
              Size.of(changed.size.toLong),
              BundleEncoding.sha256(changed)
            )
          )
          val before = created.manifest
          val manifest = Bundle.Manifest(
            before.format,
            before.formatVersion,
            before.schemaVersion,
            BundleEncoding.contentId(metadata, Bundle.Scope(None), files, Vector(blob)),
            before.instance,
            since = before.since,
            asOf = before.asOf,
            files,
            before.blobs,
            before.reference
          )
          val encoded = BundleEncoding.manifest(manifest)
          val archive = pack(parts.map { (header, bytes) =>
            if header.path == entry.name then (StoredTar.Header(header.path, Size.of(changed.size.toLong)), changed)
            else if header.path == Entry.Name("manifest.json") then
              (StoredTar.Header(header.path, Size.of(encoded.size.toLong)), encoded)
            else (header, bytes)
          })
          assertEquals(bundles.verify(Input(archive))(using readGrant).map(_.ok), Right(Bundle.Check.Passed))
        }
      }

    test(s"${twin.toString}: successful exports expire leased scratch and exports while keeping uploads unchanged"):
      stored(twin) {
        val files = summon[Files]
        val early = service(twin, files)
        val original =
          early.create(Bundle.Scope(None))(using writeGrant).fold(problems => fail(problems.toString), identity)
        val bytes =
          early.download(original.sha256)(collect)(using readGrant).fold(problems => fail(problems.toString), identity)
        assert(early.upload(Input(bytes))(using writeGrant).isRight)
        val kept = files
          .list(Key.Root)
          .toOption
          .toVector
          .flatten
          .find(key => !KeyText.of(key).startsWith("export-"))
          .getOrElse(fail("no kept archive"))
        val before = files.stat(kept)
        assert(files.write(Key(".temporary-old/.lease-0"), Content.from(Vector.empty[Byte])).isRight)
        assert(files.write(Key(".temporary-unmarked/file"), Content.ofVector(Vector(1.toByte))).isRight)
        val late = service(twin, files, clock = Clock.fixed(Instant.parse("2026-12-15T00:00:00Z"), ZoneOffset.UTC))
        val exported =
          late.create(Bundle.Scope(metadata.asOf))(using writeGrant).fold(problems => fail(problems.toString), identity)
        assert(!files.exists(Key(".temporary-old")))
        assert(files.exists(Key(".temporary-unmarked/file")))
        assert(exported.problems.flatMap(_.toVector).contains(Bundle.Refused.Orphan(Entry.Name(".temporary-unmarked"))))
        assertEquals(files.list(Key.Root).map(_.count(key => KeyText.of(key).startsWith("export-"))), Right(1))
        assertEquals(files.stat(kept), before)
        assertEquals(late.download(original.sha256)(collect)(using readGrant), Right(bytes))
      }

    test(s"${twin.toString}: damaged, duplicate and unreferenced entries cannot be published"):
      stored(twin) {
        val files = summon[Files]
        val bundles = service(twin, files)
        val created =
          bundles.create(Bundle.Scope(None))(using writeGrant).fold(problems => fail(problems.toString), identity)
        val bytes =
          bundles.download(created.sha256)(collect)(using readGrant).fold(problems => fail(problems.toString), identity)
        val parts = unpack(bytes)
        val extra = Vector[Byte](9, 8, 7)
        val extraName = BundleEncoding.blobPath(BundleEncoding.sha256(extra))
        val cases = Vector(
          (parts :+ parts.last, Bundle.Refused.DuplicateEntry(parts.last._1.path)),
          (parts.drop(1), Bundle.Refused.ManifestFirst),
          (parts.filterNot(_._1.path == BundleEncoding.blobPath(blob.sha256)), Bundle.Refused.MissingBlob(blob.sha256)),
          (
            parts :+ (StoredTar.Header(extraName, Bundle.Bytes(3L)), extra),
            Bundle.Refused.UnusedBlob(BundleEncoding.sha256(extra))
          ),
          (
            parts.map { (header, body) =>
              if header.path == entry.name then
                val doubled = body ++ body
                (StoredTar.Header(header.path, Size.of(doubled.size.toLong)), doubled)
              else (header, body)
            },
            Bundle.Refused.DuplicateRecord(entry.name)
          )
        )
        val before = files.list(Key.Root)
        cases.foreach { (changed, expected) =>
          val encoded = pack(changed)
          val verified =
            bundles.verify(Input(encoded))(using readGrant).fold(problems => fail(problems.toString), identity)
          assertEquals(verified.ok, Bundle.Check.Failed)
          assert(verified.problems.flatMap(_.toVector).contains(expected), verified.problems.toString)
          assert(bundles.upload(Input(encoded))(using writeGrant).isLeft)
          assertEquals(files.list(Key.Root), before)
        }
      }

    test(s"${twin.toString}: whole and since exports verify and content-addressed uploads are idempotent"):
      stored(twin) {
        val files = summon[Files]
        val bundles = service(twin, files)
        val whole =
          bundles.create(Bundle.Scope(None))(using writeGrant).fold(problems => fail(problems.toString), identity)
        assertEquals(whole.manifest.blobs, Bundle.Blobs(Bundle.Blobs.Count(1), Bundle.Bytes(10000L)))
        assertEquals(whole.manifest.files.map(_.lines), Vector(Bundle.File.Lines(1)))
        val bytes =
          bundles.download(whole.sha256)(collect)(using readGrant).fold(problems => fail(problems.toString), identity)
        assertEquals(BundleEncoding.sha256(bytes), whole.sha256)
        val checked = bundles.verify(Input(bytes))(using readGrant).fold(problems => fail(problems.toString), identity)
        assertEquals(checked.ok, Bundle.Check.Passed)
        assertEquals(checked.manifest, Some(whole.manifest))
        val upload = bundles.upload(Input(bytes))(using writeGrant).fold(problems => fail(problems.toString), identity)
        assertEquals(upload.sha256, whole.sha256)
        assertEquals(upload.manifest, Some(whole.manifest))
        assertEquals(bundles.upload(Input(bytes))(using writeGrant), Right(upload))
        val since = bundles
          .create(Bundle.Scope(metadata.asOf))(using writeGrant)
          .fold(problems => fail(problems.toString), identity)
        assertEquals(since.manifest.files.map(_.lines), Vector(Bundle.File.Lines(0)))
        assertEquals(since.manifest.blobs.count, Bundle.Blobs.Count(0))
        assertEquals(since.manifest.asOf, None)
        assertEquals(files.list(Key.Root).map(_.size), Right(3))
      }

    test(s"${twin.toString}: a streamed export sends its first bytes before it reads the generated bundle's last page"):
      stored(twin) {
        val pages = 40
        val sent = AtomicReference(0L)
        val sentBeforeLastPage = AtomicReference(Option.empty[Long])
        val generated = new Bundle.Source:
          private val delegate = checkedSource(Decoding.Records)
          private def cursor(index: Int): Bundle.Cursor =
            Bundle.Cursor.lift.carried(Bundle.Payload.read(f"r$index%04d"))
          def checked(
              entry: Entry,
              payload: Bundle.Payload,
              line: Bundle.File.Lines
          ): Either[Problems, Bundle.References] =
            delegate.checked(entry, payload, line)
          def entries: Vector[(Contribution.Owner, Entry)] = delegate.entries
          def metadata(scope: Bundle.Scope): Either[Problems, Bundle.Metadata] = delegate.metadata(scope)
          def page(
              name: Entry.Name,
              scope: Bundle.Scope,
              after: Option[Bundle.Cursor],
              size: Bundle.PageSize
          ): Either[Problems, Bundle.Page] =
            val _ = (name, scope, size)
            val index = after.fold(0)(done => (0 until pages).find(cursor(_) == done).fold(pages)(_ + 1))
            if index == pages - 1 then sentBeforeLastPage.set(Some(sent.get()))
            val numbered = Bundle.Payload.read(
              f"""{"uid":"01920000-0000-7000-8000-$index%012d","origin":"01910000-0000-7000-8000-0000000000aa",""" +
                """"updatedAt":"2026-12-13T00:00:00Z","title":"synthetic","bodySha256":""" +
                writeToString(BundleContractSuite.this.blob.sha256) + "}"
            )
            val rows = Vector(Bundle.Row(cursor(index), numbered, Vector(BundleContractSuite.this.blob)))
            Right(Bundle.Page(rows, Option.when(index < pages - 1)(cursor(index))))
          def consistent(
              scope: Bundle.Scope,
              metadata: Bundle.Metadata,
              files: Vector[Bundle.File]
          ): Either[Problems, Unit] = delegate.consistent(scope, metadata, files)
          def blob[A](value: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
            delegate.blob(value)(work)
        val bundles = service(twin, summon[Files], origin = generated)
        val bytes = Vector.newBuilder[Byte]
        val output = new Bundle.Output:
          def write(part: Bundle.Part): Either[Problems, Unit] =
            val received = Bundle.Part.vector(part)
            bytes ++= received
            val _ = sent.updateAndGet(_ + received.size.toLong)
            Right(())
        val manifest =
          bundles
            .write(Bundle.Scope(None), output)(using writeGrant)
            .fold(problems => fail(problems.toString), identity)
        assert(sentBeforeLastPage.get().exists(_ > 0L), sentBeforeLastPage.get().toString)
        assertEquals(manifest.files.map(_.lines), Vector(Bundle.File.Lines.of(pages)))
        assertEquals(
          bundles.verify(Input(bytes.result()))(using readGrant).map(found => (found.ok, found.problems)),
          Right((Bundle.Check.Passed, Vector.empty))
        )
      }

    test(s"${twin.toString}: corruption and disconnected export clean temporary files and reservations"):
      stored(twin) {
        val files = summon[Files]
        val bundles = service(twin, files)
        assert(bundles.upload(Input(Vector[Byte](1, 2, 3)))(using writeGrant).isLeft)
        assertEquals(files.list(Key.Root), Right(Vector.empty))
        val sink = new Bundle.Output:
          def write(bytes: Bundle.Part): Either[Problems, Unit] =
            val _ = bytes
            Left(NonEmptyVector.one(Bundle.Refused.Closed))
        assert(bundles.write(Bundle.Scope(None), sink)(using writeGrant).isLeft)
        assertEquals(files.list(Key.Root), Right(Vector.empty))
      }

    test(s"${twin.toString}: the maintenance permit refuses writes and is released on failure"):
      stored(twin) {
        val files = summon[Files]
        val permit = Permit()
        val bundles = service(twin, files, permit)
        val held = permit.reserve(Permit.Operation.Restore).fold(problems => fail(problems.toString), identity)
        assert(bundles.create(Bundle.Scope(None))(using writeGrant).isLeft)
        assert(bundles.upload(Input(Vector.empty))(using writeGrant).isLeft)
        held.cancel()
        assert(bundles.upload(Input(Vector.empty))(using writeGrant).isLeft)
        assertEquals(permit.active, None)
        assert(bundles.create(Bundle.Scope(None))(using writeGrant).isRight)
      }
  }

  private object KeyText extends Newtype[String, Pure]:
    def of(key: Key): String = unwrap(lift.carried(key))

  private object BodyText extends Newtype[String, Pure]:
    def of(bytes: Vector[Byte]): BodyText.T = carry(Content.ofVector(bytes).text)

  private object Size extends Newtype[Long, Pure]:
    def of(bytes: Long): Bundle.Bytes =
      Bundle.Bytes.lift.parsed(carry(bytes)).fold(refusal => throw AssertionError(refusal.toString), identity)
