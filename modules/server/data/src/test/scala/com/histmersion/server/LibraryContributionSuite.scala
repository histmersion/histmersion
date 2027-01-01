package com.histmersion
package server

import api.library.sources.{Put as WirePut, Rename as WireRename}
import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryState, WritingControllers}
import domain.library.acquisition.{Assessment, AssessmentService, PostgresAssessmentRepository}
import domain.library.citations.Edge
import domain.library.citations.exchange.{CitationExchange, PostgresCitationExchange}
import domain.library.data.LibraryProtocol
import domain.library.exchange.LibraryExchange
import domain.library.findings.Finding
import domain.library.findings.exchange.{FindingExchange, PostgresFindingExchange}
import domain.library.ingest.{Originals, StoredOriginals, Upload}
import domain.library.sources.{Body, Deletion, PostgresSourceRepository, Put, Samples, Source, SourceService}
import domain.library.sources.exchange.{PostgresSourceExchange, SourceExchange}
import domain.library.stored.exchange.{FindingLine, LibraryLine, SourceLine}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.{Bundle, BundleEncoding, Carried, Entry, Kind, ManifestEncoding, StoredBundles}
import util.data.registry.Registry
import util.database.{Instance, Schema, SharedState, TestDatabase}
import util.identity.{Origin, OriginService, Record}
import util.storage.{Files, Location, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.UUID
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}
import java.util.zip.GZIPInputStream

final class LibraryContributionSuite extends FunSuite:
  private enum Twin(val label: String):
    case Memory extends Twin("memory")
    case Postgres extends Twin("postgres")

  private val codec = BundleEncoding.withManifests(ManifestEncoding())
  private val creator = Samples.bare.creator

  private def put(key: Citekey): Put = Put(
    title = Source.Title.lift.carried(key),
    authors = Vector(Source.Author("Żółć, Ann")),
    doi = None,
    year = None,
    venue = None,
    status = None,
    topics = Vector.empty,
    regions = Vector.empty,
    tags = Vector.empty,
    period = None,
    summary = None,
    body = Some(Body.Text("Walls 𐎀\n")),
    notes = None,
    citedBy = None,
    influential = None,
    provenance = None,
    calibre = None,
    findings = Vector(Finding.Input(Finding.Claim("The walls"), None, None, None, None, Vector.empty, None, None)),
    edges = Vector.empty
  )

  private def withFixture[A](twin: Twin, site: SourceService.Site = Samples.site)(
      use: (SourceService, AssessmentService, Carried, Originals) => A
  ): A =
    twin match
      case Twin.Memory =>
        val state = SharedState(LibraryState.empty)
        val sources = SourceService.InMemory(state, site)
        val assessments =
          AssessmentService.InMemory(SharedState(AssessmentService.State.empty), sources, site.clock)
        val originalFiles = Files.inMemory(Location.IngestOriginals)
        val carried =
          LibraryExchange.inMemory(
            state,
            assessments,
            originalFiles,
            codec,
            Bundle.PageSize(1),
            Bundle.Chunk(2),
            site.chunk
          )
        use(
          sources,
          assessments,
          carried,
          StoredOriginals(originals = originalFiles, acquired = Files.inMemory(Location.Spool))
        )
      case Twin.Postgres =>
        TestDatabase.scratch("m8_library_contribution", collation = TestDatabase.Collation.Linguistic) { settings =>
          TestDatabase.opened(settings, Instance.Holder("library-contribution")) { database =>
            val _ = database.migrate().fold(problems => fail(problems.toString), identity)
            val sources = SourceService(
              database.transactor,
              PostgresSourceRepository(),
              site,
              Source.Referrer.Registry.none
            )
            val assessments = AssessmentService(database.transactor, PostgresAssessmentRepository(), site.clock)
            val originalFiles = Files.inMemory(Location.IngestOriginals)
            val carried = LibraryExchange(
              database.transactor,
              SourceExchange(PostgresSourceExchange()),
              FindingExchange(PostgresFindingExchange()),
              CitationExchange(PostgresCitationExchange()),
              assessments,
              originalFiles,
              codec,
              Bundle.PageSize(1),
              Bundle.Chunk(2),
              site.chunk
            )
            use(
              sources,
              assessments,
              carried,
              StoredOriginals(originals = originalFiles, acquired = Files.inMemory(Location.Spool))
            )
          }
        }

  private def rows(carried: Carried, entry: Entry.Name, scope: Bundle.Scope): Vector[Bundle.Row] =
    var after = Option.empty[Bundle.Cursor]
    var ended = false
    val found = Vector.newBuilder[Bundle.Row]
    var calls = 0
    while !ended && calls < 100 do
      val page =
        carried.page(entry, scope, after, Bundle.PageSize(1)).fold(problems => fail(problems.toString), identity)
      page.rows.foreach(found += _)
      after = page.next
      ended = page.next.isEmpty
      calls += 1
    assert(ended)
    found.result()

  Twin.values.foreach { twin =>
    test(s"${twin.label}: master compact library mutations reproduce whole and since owner exports"):
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val requests = DataReplay.requests("LibraryOracleSuite")
      val moment = AtomicReference(Instant.parse("2026-01-02T03:04:05Z"))
      val clock = new Clock:
        def instant(): Instant = moment.get()
        def getZone(): ZoneId = ZoneOffset.UTC
        override def withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
      val supplied = AtomicReference(Vector.empty[UUID])
      val ids = new IdSource:
        def next[E](): Id[E] = supplied
          .getAndUpdate(_.drop(1))
          .headOption
          .map(Id.of[E])
          .getOrElse(fail("the replay's identity inputs were exhausted"))
      val first = DataOracle.json(String(DataReplay.expected(requests(1)).body.toArray, UTF_8))
      val origin = Id.of[Origin](UUID.fromString(DataOracle.text(DataOracle.field(first, "source"), "origin")))
      val site = Samples.site.modify(_.clock).setTo(clock).modify(_.ids).setTo(ids).modify(_.origin).setTo(origin)
      withFixture(twin, site) { (sources, _, carried, _) =>
        val author = Creator.Unattributed(Creator.Surface.Rest)
        var seen = Set.empty[UUID]
        def execute(index: Int): Unit =
          val request = requests(index)
          val key = Text.key(request.path.stripPrefix("/api/sources/").takeWhile(_ != '/'))
          val _ = moment.updateAndGet(_.plusSeconds(1L))
          if request.method == "PUT" then
            val expected = DataOracle.json(String(DataReplay.expected(request).body.toArray, UTF_8))
            val sourceUid = UUID.fromString(DataOracle.text(DataOracle.field(expected, "source"), "uid"))
            val provisional = if seen(sourceUid) then
              UUID.nameUUIDFromBytes(s"library-replay-unused-$index".getBytes(UTF_8))
            else sourceUid
            val offered = Vector(provisional) ++ DataOracle
              .array(expected, "findings")
              .map(row => UUID.fromString(DataOracle.text(row, "uid")))
              .filterNot(seen)
            supplied.set(offered)
            val put = WritingControllers
              .domain(readFromString[WirePut](String(request.input.toArray, UTF_8)))
              .fold(problems => fail(problems.toString), identity)
            val _ = sources.put(key, put, author).fold(problems => fail(problems.toString), identity)
            assertEquals(supplied.get(), Vector.empty)
            seen ++= offered
          else if request.path.endsWith("/rename") then
            val asked = readFromString[WireRename](String(request.input.toArray, UTF_8))
            val to = Citekey.lift.parsed(asked.newCitekey).fold(problem => fail(problem.toString), identity)
            val _ = sources.rename(citekey = key, to = to, author).fold(problems => fail(problems.toString), identity)
          else if request.path.endsWith("/delete") then
            val _ = sources.delete(key, Deletion.Mode.Apply, author).fold(problems => fail(problems.toString), identity)
          else fail(s"unsupported library export setup: ${request.method} ${request.path}")
        def compare(index: Int, scope: Bundle.Scope): Unit =
          val expected = archive(DataReplay.expected(requests(index)).body)
          val complete = carried.entries.map(entry => entry.name -> rows(carried, entry.name, Bundle.Scope(None))).toMap
          val names = complete(Kind.Source.entry)
            .map(row => DataOracle.json(raw(row.payload)))
            .map(row => DataOracle.text(row, "uid") -> s"source:${DataOracle.text(row, "citekey")}")
            .toMap ++
            complete(Kind.Finding.entry)
              .map(row => DataOracle.json(raw(row.payload)))
              .map(row => DataOracle.text(row, "uid") -> s"finding:${DataOracle.text(row, "id")}")
              .toMap
          val expectedRows = carried.entries
            .map(entry =>
              entry.name -> expected(entry.name.toString).map(bytes => DataOracle.json(String(bytes.toArray, UTF_8)))
            )
            .toMap
          val full = if index == 20 then archive(DataReplay.expected(requests(19)).body) else expected
          val expectedSources =
            full(Kind.Source.entry.toString).map(bytes => DataOracle.json(String(bytes.toArray, UTF_8)))
          val expectedFindings =
            full(Kind.Finding.entry.toString).map(bytes => DataOracle.json(String(bytes.toArray, UTF_8)))
          val expectedNames = expectedSources
            .map(row => DataOracle.text(row, "uid") -> s"source:${DataOracle.text(row, "citekey")}")
            .toMap ++
            expectedFindings
              .map(row => DataOracle.text(row, "uid") -> s"finding:${DataOracle.text(row, "id")}")
              .toMap
          carried.entries.foreach { entry =>
            val selected = rows(carried, entry.name, scope)
            val actual = selected.map { row =>
              val stamped = codec
                .stamped(entry, row.payload, Bundle.File.Lines(1))
                .fold(problems => fail(problems.toString), identity)
              OracleAnswer(names).of(200, raw(stamped))
            }
            val wanted = expectedRows(entry.name).map(row => OracleAnswer(expectedNames).of(200, writeToString(row)))
            assertEquals(actual, wanted, s"compact request $index, ${entry.name}")
            selected.flatMap(_.blobs).foreach { blob =>
              val bytes = carried
                .blob(blob)(collect)
                .fold(problems => fail(problems.toString), identity)
                .getOrElse(fail("missing library blob"))
              assertEquals(codec.sha256(bytes), blob.sha256)
              assertEquals(
                archiveBlobs(DataReplay.expected(requests(index)).body)(codec.blobPath(blob.sha256).toString),
                bytes
              )
            }
          }
        Vector(1, 2, 3, 4).foreach(execute)
        compare(5, Bundle.Scope(None))
        val cutoff = carried.metadata(Bundle.Scope(None)).fold(problems => fail(problems.toString), identity).asOf.get
        Vector(8, 10, 12, 14, 16, 18).foreach(execute)
        compare(19, Bundle.Scope(None))
        compare(20, Bundle.Scope(Some(cutoff)))
      }

    test(s"${twin.label}: canonical records, references, aliases and independent clocks share the owner contract"):
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      withFixture(twin) { (sources, assessments, carried, _) =>
        val firstKey = Citekey("exchange2020_a")
        val secondKey = Citekey("exchange2020_b")
        val first = sources.put(firstKey, put(firstKey), creator).fold(problems => fail(problems.toString), identity)
        val secondPut = put(secondKey)
          .modify(_.edges)
          .setTo(
            Vector(
              Edge.Input(Edge.Name.of(firstKey), Edge.Kind.Cites, None),
              Edge.Input(Edge.Name("𐐀"), Edge.Kind.References, None),
              Edge.Input(Edge.Name("é"), Edge.Kind.References, None),
              Edge.Input(Edge.Name("Z"), Edge.Kind.References, None)
            )
          )
        val second = sources.put(secondKey, secondPut, creator).fold(problems => fail(problems.toString), identity)
        val all = Bundle.Scope(None)
        carried.entries.foreach { entry =>
          assertEquals(
            carried.page(entry.name, all, Some(Bundle.Cursor("not a cursor")), Bundle.PageSize(1)).left.map(_.head),
            Left(Bundle.Refused.InvalidPage)
          )
        }
        val selected = rows(carried, Kind.Source.entry, all)
        val sourceLines = selected.map(row => readFromString[SourceLine](raw(row.payload)))
        assertEquals(sourceLines.map(_.uid).toSet, Set(first.uid, second.uid))
        assertEquals(sourceLines.map(_.model(Bundle.File.Lines(1)).toOption.get).toSet, Set(first, second))
        val findingLines =
          rows(carried, Kind.Finding.entry, all).map(row => readFromString[FindingLine](raw(row.payload)))
        assertEquals(findingLines.map(_.sourceUid).toSet, Set(first.uid, second.uid))
        val edges = rows(carried, Entry.Name("entities/edges.ndjson"), all).map(row =>
          readFromString[LibraryLine.Resolved](raw(row.payload))
        )
        assertEquals(edges.map(edge => edge.srcUid -> edge.dstUid), Vector(second.uid -> first.uid))
        val parked = rows(carried, Entry.Name("entities/unresolved-edges.ndjson"), all).map(row =>
          readFromString[LibraryLine.Unresolved](raw(row.payload))
        )
        assertEquals(parked.map(_.dst), Vector(Edge.Name("Z"), Edge.Name("é"), Edge.Name("𐐀")))
        selected.foreach { row =>
          val entry = carried.entries.find(_.record.contains(Kind.Source)).get
          assertEquals(
            carried.checked(entry, row.payload, Bundle.File.Lines(1)).map(_.blobs.toSet),
            Right(row.blobs.map(_.sha256).toSet)
          )
          row.blobs.foreach { blob =>
            val bytes = carried
              .blob(blob) { input =>
                val found = Vector.newBuilder[Byte]
                var ended = false
                while !ended do
                  input.next() match
                    case Right(Some(bytes)) => found ++= Bundle.Part.vector(bytes)
                    case Right(None)        => ended = true
                    case Left(problems)     => fail(problems.toString)
                Right(found.result())
              }
              .fold(problems => fail(problems.toString), identity)
              .getOrElse(fail("the contributed blob is missing"))
            assertEquals(codec.sha256(bytes), blob.sha256)
          }
        }
        val since = Bundle.Scope(Some(Bundle.Time.lift.carried(second.updated)))
        assertEquals(rows(carried, Kind.Source.entry, since), Vector.empty)
        assertEquals(rows(carried, Kind.Finding.entry, since), Vector.empty)
        val _ = assessments
          .record(
            Assessment.Record(firstKey, Assessment.Verdict.Current, Vector.empty, Vector.empty, None, None),
            creator
          )
          .fold(problems => fail(problems.toString), identity)
        val checked = rows(carried, Entry.Name("entities/assessments.ndjson"), all).map(row =>
          readFromString[LibraryLine.Checked](raw(row.payload))
        )
        assertEquals(checked.map(_.sourceUid), Vector(first.uid))
        assertEquals(rows(carried, Entry.Name("entities/assessments.ndjson"), since), Vector.empty)
        val moved = Citekey("exchange2020_renamed")
        val _ =
          sources.rename(citekey = firstKey, to = moved, creator).fold(problems => fail(problems.toString), identity)
        val aliases = rows(carried, Entry.Name("entities/aliases.ndjson"), all).map(row =>
          readFromString[LibraryLine.Alias](raw(row.payload))
        )
        assertEquals(aliases.map(alias => alias.alias -> alias.sourceUid), Vector(firstKey -> first.uid))
        assertEquals(rows(carried, Entry.Name("entities/aliases.ndjson"), since), Vector.empty)
        val movedChecks = rows(carried, Entry.Name("entities/assessments.ndjson"), all).map(row =>
          readFromString[LibraryLine.Checked](raw(row.payload))
        )
        assertEquals(movedChecks.map(_.sourceUid), Vector(first.uid))
        assert(carried.metadata(all).isRight)
        val _ = sources.delete(moved, Deletion.Mode.Apply, creator).fold(problems => fail(problems.toString), identity)
        val recreated = sources.put(moved, put(moved), creator).fold(problems => fail(problems.toString), identity)
        assert(recreated.uid != first.uid)
        assertEquals(rows(carried, Entry.Name("entities/assessments.ndjson"), all), Vector.empty)
      }

    test(s"${twin.label}: a source whose original file is gone keeps its digest and carries no original blob"):
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      withFixture(twin) { (sources, _, carried, originals) =>
        val upload = Upload(Upload.Name("lost.pdf"), Upload.Bytes.copied(IArray[Byte](4, 5, 6)))
        val sha = originals.digest(upload).fold(problems => fail(problems.toString), identity)
        val key = Citekey("exchange2020_lost")
        val stored = sources
          .converted(key, Body.Text("a body whose original was lost"), sha, creator)
          .fold(problems => fail(problems.toString), identity)
        val selected = rows(carried, Kind.Source.entry, Bundle.Scope(None))
        assertEquals(selected.size, 1)
        val line = readFromString[SourceLine](raw(selected.head.payload))
        assertEquals(line.uid, stored.uid)
        assert(line.originalSha256.isDefined, "the recorded digest is kept")
        assertEquals(line.originalExt, None)
        assertEquals(line.carriedOriginal, None)
        assertEquals(selected.head.blobs.map(_.sha256), line.bodySha256.toVector)
        val entry = carried.entries.find(_.record.contains(Kind.Source)).get
        assertEquals(
          carried.checked(entry, selected.head.payload, Bundle.File.Lines(1)).map(_.blobs.toSet),
          Right(line.bodySha256.toSet)
        )
        assertEquals(line.model(Bundle.File.Lines(1)).map(_.sha256), Right(stored.sha256))
      }

    test(s"${twin.label}: registered exports stream originals, verify and recheck same-clock mutations"):
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      withFixture(twin) { (sources, _, carried, originals) =>
        val upload = Upload(Upload.Name("fixture.pdf"), Upload.Bytes.copied(IArray[Byte](1, 2, 3)))
        val sha = originals.digest(upload).fold(problems => fail(problems.toString), identity)
        val _ = originals.store(upload, sha).fold(problems => fail(problems.toString), identity)
        val key = Citekey("exchange2020_original")
        val stored = sources
          .converted(key, Body.Text("original body"), sha, creator)
          .fold(problems => fail(problems.toString), identity)
        val registry =
          Registry.from(Vector(LibraryProtocol.contribution)).fold(problem => fail(problem.toString), identity)
        val origin = OriginService.InMemory(Some(Origin(stored.origin, None, Record.Time.lift.carried(stored.updated))))
        val settings = Bundle.Settings(
          Root("bundle-contract"),
          Duration.ofMinutes(1),
          Bundle.PageSize(1),
          Bundle.Chunk(16),
          Bundle.Bytes(1048576L),
          Bundle.Bytes(65536L),
          Bundle.Bytes(65536L)
        )
        val source = BundleWiring.source(registry, Vector(carried), origin, Schema.Version("116"), settings.page)
        val all = Bundle.Scope(None)
        val before = source.metadata(all).fold(problems => fail(problems.toString), identity)
        val archives = StoredBundles(
          Files.inMemory(Location.Bundles),
          source,
          settings,
          Schema.Version("116"),
          codec,
          Samples.site.clock
        )
        val exported = archives.create(all).fold(problems => fail(problems.toString), identity)
        assertEquals(exported.manifest.files.map(_.path).toSet, LibraryProtocol.contribution.carried.map(_.name).toSet)
        val downloaded = archives.download(exported.sha256)(collect).fold(problems => fail(problems.toString), identity)
        val read = AtomicBoolean(false)
        val input = new Bundle.Input:
          def next(): Either[Problems, Option[Bundle.Part]] =
            Right(Option.when(!read.getAndSet(true))(Bundle.Part.from(downloaded)))
        val verified = archives.verify(input).fold(problems => fail(problems.toString), identity)
        assertEquals(verified.ok, Bundle.Check.Passed)
        assertEquals(exported.manifest.blobs.count, Bundle.Blobs.Count(2))
        assertEquals(source.consistent(all, before, exported.manifest.files), Right(()))
        assertEquals(
          source
            .consistent(
              all,
              before.modify(_.reference.periods).setTo(Bundle.Reference.Count(7)),
              exported.manifest.files
            )
            .left
            .map(_.head),
          Left(Bundle.Refused.ConcurrentSnapshot)
        )
        val _ = sources
          .put(key, put(key).modify(_.title).setTo(Source.Title("changed at the same clock")), creator)
          .fold(problems => fail(problems.toString), identity)
        assertEquals(
          source.consistent(all, before, exported.manifest.files).left.map(_.head),
          Left(Bundle.Refused.ConcurrentSnapshot)
        )
      }
  }

  private def collect(input: Bundle.Input^): Either[Problems, Vector[Byte]] =
    val found = Vector.newBuilder[Byte]
    var ended = false
    var result: Either[Problems, Unit] = Right(())
    while !ended && result.isRight do
      result = input.next().map {
        case Some(bytes) => found ++= Bundle.Part.vector(bytes); ()
        case None        => ended = true
      }
    result.map(_ => found.result())

  private def raw(payload: Bundle.Payload): String =
    val json = writeToString(payload)
    readFromString[String](json)

  private def archiveBlobs(bytes: Vector[Byte]): Map[String, Vector[Byte]] =
    val input = GZIPInputStream(ByteArrayInputStream(bytes.toArray))
    try
      val found = Map.newBuilder[String, Vector[Byte]]
      var ended = false
      while !ended do
        val header = input.readNBytes(512)
        assertEquals(header.length, 512)
        if header.forall(_ == 0.toByte) then ended = true
        else
          val name = String(header.take(100).takeWhile(_ != 0.toByte), UTF_8)
          val size = Integer.parseInt(String(header.slice(124, 136).takeWhile(_ != 0.toByte), UTF_8).trim, 8)
          assert(size >= 0 && size <= 1048576)
          val content = input.readNBytes(size)
          assertEquals(content.length, size)
          val _ = found.addOne(name -> content.toVector)
          val padding = (512 - size % 512) % 512
          assertEquals(input.readNBytes(padding).length, padding)
      found.result()
    finally input.close()

  private def archive(bytes: Vector[Byte]): Map[String, Vector[Vector[Byte]]] =
    archiveBlobs(bytes)
      .filter((name, _) => name.endsWith(".ndjson"))
      .map((name, content) =>
        name -> String(content.toArray, UTF_8).linesIterator.map(_.getBytes(UTF_8).toVector).toVector
      )

  private object Text extends Newtype[String, Pure]:
    def key(value: String): Citekey =
      Citekey.lift.parsed(carry(value)).fold(problem => fail(problem.toString), identity)
