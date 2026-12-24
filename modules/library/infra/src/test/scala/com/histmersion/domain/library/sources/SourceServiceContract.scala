package com.histmersion
package domain.library.sources

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.kernel.problem.{Problem, Problems}
import domain.kernel.time.{Period, Year}
import domain.library.{Citekey, LibraryState}
import domain.library.checks.Check
import domain.library.citations.Edge
import domain.library.collections.Collection
import domain.library.findings.Finding
import domain.library.notes.SourceNote
import domain.library.notes.stored.NoteYaml
import util.data.diagnostics.Figure
import util.data.maintenance.Maintenance
import util.database.{SharedState, TestDatabase}
import util.identity.{Origin, Readable, Record, RecordService, Referable, Reference}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.Instant

abstract class SourceServiceContract extends FunSuite:
  protected def withService[A](seeded: LibraryState)(use: SourceService => A): A

  test("restored origin applies to new sources and preserves existing provenance"):
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    withService(LibraryState.empty) { sources =>
      val firstKey = Citekey("zr_before_restore")
      val nextKey = Citekey("zr_after_restore")
      val first = sources
        .put(firstKey, Put.scanned(firstKey, Body.Text("before")), Samples.bare.creator)
        .fold(problems => fail(problems.toString), identity)
      val restored = Id.v7[Origin](Instant.EPOCH, Id.Random(high = 19L, low = 20L))
      assertEquals(TestDatabase.quiet(sources.restored(restored)), Right(()))
      assertEquals(
        sources.put(nextKey, Put.scanned(nextKey, Body.Text("after")), Samples.bare.creator).map(_.origin),
        Right(restored)
      )
      assertEquals(sources.get(firstKey), Right(first))
    }

  test("maintenance reindex resumes in binary citekey order, budgets code points and always makes progress"):
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    withService(LibraryState.empty) { sources =>
      val keys = Vector(Citekey("zq-a"), Citekey("zq.a"), Citekey("zq_a"), Citekey("zqa"))
      val scans = Vector(Body.Text("𐐀𐐀"), Body.Text("x"), Body.Text("y"), Body.Text(""))
      keys.zip(scans).reverse.foreach { (key, scan) =>
        assert(sources.put(key, Put.scanned(key, scan), Samples.bare.creator).isRight)
      }
      val first = sources
        .reindexed(Maintenance.Slice(None, None), Check.Budget(3L), Samples.bare.creator)
        .fold(problems => fail(problems.toString), identity)
      assertEquals(
        (first.sources, first.chunks, first.lastCitekey, first.remaining),
        (
          Maintenance.Reindexed.Sources(2),
          Maintenance.Reindexed.Chunks(2),
          Some(Maintenance.After("zq.a")),
          Maintenance.Reindexed.Sources(2)
        )
      )
      val next = sources
        .reindexed(Maintenance.Slice(first.lastCitekey, None), Check.Budget(3L), Samples.bare.creator)
        .fold(problems => fail(problems.toString), identity)
      assertEquals(
        (next.sources, next.chunks, next.lastCitekey, next.remaining),
        (
          Maintenance.Reindexed.Sources(2),
          Maintenance.Reindexed.Chunks(1),
          Some(Maintenance.After("zqa")),
          Maintenance.Reindexed.Sources(0)
        )
      )
      val limited = sources
        .reindexed(
          Maintenance.Slice(Some(Maintenance.After("  ")), Some(Maintenance.Limit(1))),
          Check.Budget(100L),
          Samples.bare.creator
        )
        .fold(problems => fail(problems.toString), identity)
      assertEquals(
        (limited.sources, limited.lastCitekey, limited.remaining),
        (Maintenance.Reindexed.Sources(1), Some(Maintenance.After("zq-a")), Maintenance.Reindexed.Sources(3))
      )
      val progress = sources
        .reindexed(
          Maintenance.Slice(Some(Maintenance.After(" zq.a ")), Some(Maintenance.Limit(0))),
          Check.Budget(0L),
          Samples.bare.creator
        )
        .fold(problems => fail(problems.toString), identity)
      assertEquals(
        (progress.sources, progress.lastCitekey, progress.remaining),
        (Maintenance.Reindexed.Sources(1), Some(Maintenance.After("zq_a")), Maintenance.Reindexed.Sources(1))
      )
      keys.zip(scans).foreach { (key, scan) =>
        assertEquals(sources.body(key).map(_.text), Right(Body.cut(scan, Body.Length(4000)).text))
      }
    }

  test("maintenance reindex of an empty library returns an empty final slice"):
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    withService(LibraryState.empty) { sources =>
      val result = sources
        .reindexed(Maintenance.Slice(None, None), Check.Budget(0L), Samples.bare.creator)
        .fold(problems => fail(problems.toString), identity)
      assertEquals(
        (result.sources, result.chunks, result.lastCitekey, result.remaining),
        (Maintenance.Reindexed.Sources(0), Maintenance.Reindexed.Chunks(0), None, Maintenance.Reindexed.Sources(0))
      )
    }

  test("ISBN reads have a total binary value order and follow a source's uid through a rename"):
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    val source = Samples.bare
    val seeded =
      Samples.only(source).modify(_.isbns).setTo(Map(source.uid -> Vector(Source.Isbn("9781"), Source.Isbn("978-1"))))
    withService(seeded) { sources =>
      assertEquals(sources.isbn(source.citekey), Right(Some(Source.Isbn("978-1"))))
      val isbn = sources.isbn(source.citekey).fold(problems => fail(problems.toString), identity)
      assertEquals(
        Collection.Metadata.of(source, isbn).identifiers.get(Collection.Text("isbn")),
        Some(Collection.Text("978-1"))
      )
      val _ = sources
        .patch(
          source.citekey,
          Patch.empty.modify(_.metadata.title).setTo(Some(Source.Title("Metadata with an ISBN"))),
          source.creator
        )
        .fold(problems => fail(problems.toString), identity)
      assertEquals(sources.isbn(source.citekey), Right(Some(Source.Isbn("978-1"))))
      val renamed = sources
        .rename(citekey = source.citekey, Citekey("zq_isbn_renamed"), source.creator)
        .fold(problems => fail(problems.toString), identity)
      assertEquals(sources.isbn(source.citekey), Right(Some(Source.Isbn("978-1"))))
      assertEquals(sources.isbn(renamed.source.citekey), Right(Some(Source.Isbn("978-1"))))
      val deleted = sources
        .delete(renamed.source.citekey, Deletion.Mode.Apply, source.creator)
        .fold(problems => fail(problems.toString), identity)
      assert(
        deleted.report.counts.exists(count => count.part == Deletion.Part.Identifiers && count.rows == Deletion.Rows(2))
      )
      assert(sources.isbn(renamed.source.citekey).isLeft)
      assert(sources.isbn(Citekey("zq_missing_isbn")).isLeft)
    }

  test("a source with no ISBN returns none, while an unknown source is missing"):
    withService(Samples.only(Samples.bare)) { sources =>
      assertEquals(sources.isbn(Samples.bare.citekey), Right(None))
      assert(sources.isbn(Citekey("zq_unknown_isbn")).isLeft)
    }

  test("the library's figures count its stored sources and findings, and nothing in an empty library"):
    withService(library) { sources =>
      assertEquals(sources.figures, Right(Source.Figures(sources = Figure.Count(2L), findings = Figure.Count(0L))))
    }
    withService(LibraryState.empty) { sources =>
      assertEquals(sources.figures, Right(Source.Figures(sources = Figure.Count(0L), findings = Figure.Count(0L))))
    }

  private def library: LibraryState = LibraryState(
    sources = Map(Samples.tell.citekey -> Samples.tell, Samples.bare.citekey -> Samples.bare),
    renamed = Map(Citekey("zqalpha1989_walls") -> Samples.tell.citekey),
    bodies = Map(Samples.tell.citekey -> Samples.tellBody),
    scans = Map(Samples.tell.citekey -> Samples.tellScan),
    edges = Vector.empty,
    unresolved = Vector.empty,
    findings = Vector.empty
  )

  test("a source's body is its chunks in order, under its current citekey too"):
    withService(library) { sources =>
      assertEquals(sources.body(Samples.tell.citekey), Right(Samples.tellBody))
      assertEquals(sources.body(Citekey("zqalpha1989_walls")), Right(Samples.tellBody))
    }

  test("the sources holding DOIs are found whatever the case the DOI is written in, and none for none"):
    withService(library) { sources =>
      assertEquals(
        sources.holdingDois(Set(Source.Doi(" 10.1234/ZQ.1990"), Source.Doi("10.9999/zq.none"))),
        Right(Map(Source.Doi("10.1234/zq.1990") -> Samples.tell.citekey))
      )
      assertEquals(sources.holdingDois(Set.empty), Right(Map.empty[Source.Doi, Citekey]))
    }

  test("a source without chunks has an empty body; a citekey no source has is missing"):
    withService(library) { sources =>
      assertEquals(sources.body(Samples.bare.citekey), Right(Body.empty))
      assertEquals(
        sources.body(Citekey("zqnobody1900_y")).left.map(_.toVector),
        Left(Vector[Problem](Source.Problem.Missing(Citekey("zqnobody1900_y"))))
      )
    }

  test("a source's stored scan is read under its current citekey; a source without one has none"):
    withService(library) { sources =>
      assertEquals(sources.scan(Samples.tell.citekey), Right(Some(Samples.tellScan)))
      assertEquals(sources.scan(Citekey("zqalpha1989_walls")), Right(Some(Samples.tellScan)))
      assertEquals(sources.scan(Samples.bare.citekey), Right(None))
      assertEquals(
        sources.scan(Citekey("zqnobody1900_y")).left.map(_.toVector),
        Left(Vector[Problem](Source.Problem.Missing(Citekey("zqnobody1900_y"))))
      )
    }

  private def literally(text: Passages.Query): Passages.Asked =
    Passages.Asked(query = text, form = Passages.Form.Literal, shown = None, context = None)

  test("passages are found in the body under the current citekey, at the offsets its text has"):
    withService(library) { sources =>
      val found = sources.passages(Citekey("zqalpha1989_walls"), literally(Passages.Query("FELL")))
      assertEquals(found.map(_.citekey), Right(Samples.tell.citekey))
      assertEquals(
        found.map(_.shown.map(passage => (passage.from, passage.heading, passage.spans))),
        Right(
          Vector(
            (
              Body.Offset(0),
              Some(Body.Heading("Zqtell > The walls")),
              Vector(Passages.Span(Body.Offset(49), Body.Offset(53)))
            )
          )
        )
      )
    }

  test("a source without a body has no passages; a blank query and a missing source are refused"):
    withService(library) { sources =>
      assertEquals(
        sources
          .passages(Samples.bare.citekey, literally(Passages.Query("x")))
          .map(found => (found.matches, found.searched)),
        Right((Passages.Count(0), Body.Length(0)))
      )
      assertEquals(
        sources.passages(Samples.tell.citekey, literally(Passages.Query(" "))).left.map(_.toVector),
        Left(Vector[Problem](Passages.Problem.Unasked))
      )
      assertEquals(
        sources.passages(Citekey("zqnobody1900_y"), literally(Passages.Query("x"))).left.map(_.toVector),
        Left(Vector[Problem](Source.Problem.Missing(Citekey("zqnobody1900_y"))))
      )
    }

  test("a read slices the current source's body under a heading from an offset, at most the site's cap"):
    withService(library) { sources =>
      val walls =
        Body.Asked(heading = Some(Body.Heading("zqtell > the walls")), from = Some(Body.Offset(4)), size = None)
      val read = sources.read(Citekey("zqalpha1989_walls"), walls)
      assertEquals(
        read.map(slice => (slice.text, slice.next, slice.more)),
        Right((Body.Text("walls of Ḫattuša 𐎀.\n\nThey fell twice."), Body.Offset(42), None))
      )
      val whole = sources.read(Samples.tell.citekey, Body.Asked(heading = None, from = None, size = None))
      assertEquals(whole.map(slice => (slice.next, slice.more)), Right((Body.Offset(40), Some(Body.Length(36)))))
      assertEquals(
        sources.read(Samples.bare.citekey, Body.Asked(heading = None, from = None, size = None)).map(_.text),
        Right(Body.Text(""))
      )
      assertEquals(
        sources.read(Citekey("zqnobody1900_y"), walls).left.map(_.toVector),
        Left(Vector[Problem](Source.Problem.Missing(Citekey("zqnobody1900_y"))))
      )
    }

  test("the articles that mention a source are the port's, under the source's current citekey"):
    withService(library) { sources =>
      assertEquals(sources.mentions(Citekey("zqalpha1989_walls")), Right(Samples.mentions))
      assertEquals(sources.mentions(Samples.bare.citekey), Right(Vector.empty))
      assertEquals(
        sources.mentions(Citekey("zqnobody1900_y")).left.map(_.toVector),
        Left(Vector[Problem](Source.Problem.Missing(Citekey("zqnobody1900_y"))))
      )
    }

  test("the sources whose notes link a name are those holding [[name]] or [[name|label]], in citekey order"):
    val noted = LibraryState(
      sources = Map(
        Samples.tell.citekey -> Samples.tell
          .modify(_.notes)
          .setTo(Some(Source.Notes("See [[zr_walls]] and [[zr_harbour|the myth]]."))),
        Samples.bare.citekey -> Samples.bare
          .modify(_.notes)
          .setTo(Some(Source.Notes("Also [[zr_walls|walls]], not [[zr_gate#east]] nor [[ZR_KINGS]].")))
      ),
      renamed = Map.empty,
      bodies = Map.empty,
      scans = Map.empty,
      edges = Vector.empty,
      unresolved = Vector.empty,
      findings = Vector.empty
    )
    withService(noted) { sources =>
      assertEquals(
        sources.noting(ArticleMentions.Slug("zr_walls")),
        Right(
          Vector(
            ArticleMentions.Noting(Samples.tell.citekey, Samples.tell.title),
            ArticleMentions.Noting(Samples.bare.citekey, Samples.bare.title)
          )
        )
      )
      assertEquals(
        sources.noting(ArticleMentions.Slug("zr_harbour")),
        Right(Vector(ArticleMentions.Noting(Samples.tell.citekey, Samples.tell.title)))
      )
      assertEquals(sources.noting(ArticleMentions.Slug("zr_gate")), Right(Vector.empty))
      assertEquals(sources.noting(ArticleMentions.Slug("zr_kings")), Right(Vector.empty))
      assertEquals(sources.noting(ArticleMentions.Slug("zr_wall")), Right(Vector.empty))
    }

  test("the citekeys are every source's, in byte order; the aliases every former citekey with its current one"):
    withService(library) { sources =>
      assertEquals(sources.citekeys, Right(Vector(Samples.tell.citekey, Samples.bare.citekey)))
      assertEquals(
        sources.aliases,
        Right(Vector(Source.Alias(former = Citekey("zqalpha1989_walls"), current = Samples.tell.citekey)))
      )
    }

  test("a source is read whole by its citekey, every field as it was stored"):
    withService(library) { sources =>
      assertEquals(sources.get(Samples.tell.citekey), Right(Samples.tell))
      assertEquals(sources.get(Samples.bare.citekey), Right(Samples.bare))
    }

  test("a licence is recorded on a source without one; one already named is kept, by a former citekey too"):
    withService(library) { sources =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      assertEquals(
        sources.licensed(Samples.bare.citekey, Source.Licence("CC BY 4.0")),
        Right(Source.Licensed.Recorded(Source.Licence("CC BY 4.0")))
      )
      assertEquals(sources.get(Samples.bare.citekey).map(_.licence), Right(Some(Source.Licence("CC BY 4.0"))))
      assertEquals(
        sources.licensed(Citekey("zqalpha1989_walls"), Source.Licence("CC0")),
        Right(Source.Licensed.Kept(Source.Licence("CC-BY-4.0")))
      )
      assertEquals(sources.get(Samples.tell.citekey), Right(Samples.tell))
      assertEquals(
        sources.licensed(Citekey("zqnobody1900_y"), Source.Licence("CC0")).left.map(_.toVector),
        Left(Vector[Problem](Source.Problem.Missing(Citekey("zqnobody1900_y"))))
      )
    }

  test("a former citekey reads the source under its current one"):
    withService(library) { sources =>
      assertEquals(sources.get(Citekey("zqalpha1989_walls")).map(_.citekey), Right(Samples.tell.citekey))
    }

  test("a link's name is a citekey, a former one, or the one citekey it begins; else nothing"):
    withService(library) { sources =>
      assertEquals(
        sources.linked(
          Set(
            Citekey("zqalpha1990_tell"),
            Citekey("zqalpha1989_walls"),
            Citekey("zqalpha1990"),
            Citekey("zqnone2000"),
            Citekey("zqalpha1990_t"),
            Citekey("zqmissing1900")
          )
        ),
        Right(
          Map(
            Citekey("zqalpha1990_tell") -> Samples.tell.citekey,
            Citekey("zqalpha1989_walls") -> Samples.tell.citekey,
            Citekey("zqalpha1990") -> Samples.tell.citekey,
            Citekey("zqnone2000") -> Samples.bare.citekey
          )
        )
      )
    }

  test("a citekey no source has, now or before, is missing"):
    withService(library) { sources =>
      assertEquals(
        sources.get(Citekey("zqnobody1900_y")).left.map(_.toVector),
        Left(Vector[Problem](Source.Problem.Missing(Citekey("zqnobody1900_y"))))
      )
    }

  private def shelved: LibraryState = LibraryState(
    sources = Map(
      Samples.tell.citekey -> Samples.tell,
      Samples.bare.citekey -> Samples.bare,
      Samples.cove.citekey -> Samples.cove
    ),
    renamed = Map(Citekey("zqalpha1989_walls") -> Samples.tell.citekey),
    bodies = Map.empty,
    scans = Map.empty,
    edges = Vector.empty,
    unresolved = Vector.empty,
    findings = Vector.empty
  )

  private def nothingRead: Source.Read = Source.Read(citekeys = Set.empty, uids = Set.empty)

  test("the unread are the sources not read by citekey or uid, ordered by title, paged with their total"):
    withService(shelved) { sources =>
      val all = sources.unread(nothingRead, Paging.first(Paging.Size(10)))
      assertEquals(
        all.map(paged => (paged.items.map(_.citekey), paged.total)),
        Right((Vector(Samples.cove.citekey, Samples.tell.citekey, Samples.bare.citekey), Paging.Total(3)))
      )
      assertEquals(all.map(_.items.headOption), Right(Some(Samples.cove)))
      assertEquals(
        sources
          .unread(
            Source.Read(citekeys = Set(Samples.tell.citekey), uids = Set(Samples.cove.uid)),
            Paging.first(Paging.Size(10))
          )
          .map(paged => (paged.items.map(_.citekey), paged.total)),
        Right((Vector(Samples.bare.citekey), Paging.Total(1)))
      )
      assertEquals(
        sources
          .unread(nothingRead, Paging(size = Paging.Size(1), from = Paging.Offset(1)))
          .map(paged => (paged.items.map(_.citekey), paged.total)),
        Right((Vector(Samples.tell.citekey), Paging.Total(3)))
      )
    }

  test("the sources known are those asked by citekey or uid and the current ones of former citekeys"):
    withService(shelved) { sources =>
      assertEquals(
        sources.known(Set(Citekey("zqalpha1989_walls"), Citekey("zqnobody1900_y")), Set(Samples.bare.uid)),
        Right(
          Source.Known(
            sources = Vector(Samples.tell, Samples.bare),
            renamed = Map(Citekey("zqalpha1989_walls") -> Samples.tell.citekey)
          )
        )
      )
      assertEquals(sources.known(Set.empty, Set.empty), Right(Source.Known(Vector.empty, Map.empty)))
    }

  private def source(key: Reference.Key, uid: Option[Id[Record]]): Reference =
    Reference(Reference.Kind.Source, key, uid)

  test("personal's unread sources are those not read, each with its reference, title and status word"):
    withService(shelved) { sources =>
      val unread = Source
        .Readable(sources)
        .unread(
          Reference.Kind.Source,
          Set(
            source(Reference.Key("zqalpha1990_tell"), None),
            Reference(Reference.Kind.Source, Reference.Key("Not a citekey"), Some(Samples.cove.uid))
          ),
          Paging.first(Paging.Size(10))
        )
      assertEquals(
        unread.map(_.items.map(item => (item.reference, item.title, item.status))),
        Right(
          Vector(
            (
              source(Reference.Key("zqnone2000_x"), Some(Samples.bare.uid)),
              Reference.Label("Untitled"),
              Some(Readable.Status("unassessed"))
            )
          )
        )
      )
      assertEquals(unread.map(_.total), Right(Paging.Total(1)))
    }

  test("personal's sources resolve and are described by citekey, former citekey or uid"):
    withService(shelved) { sources =>
      val referable =
        Referable.Recorded(Source.Referable(sources), RecordService.InMemory(SharedState(Record.Fates.none)))
      val walls = source(Reference.Key("zqalpha1989_walls"), None)
      val tell = source(Reference.Key("zqalpha1990_tell"), Some(Samples.tell.uid))
      val bare = source(Reference.Key("zqnone2000_x"), Some(Samples.bare.uid))
      assertEquals(
        referable.resolve(Reference.Kind.Source, walls.key),
        Right(Some(Reference(Reference.Kind.Source, walls.key, Some(Samples.tell.uid))))
      )
      assertEquals(referable.resolve(Reference.Kind.Source, Reference.Key("zqnobody1900_y")), Right(None))
      assertEquals(
        referable.describe(Set(walls, bare, source(Reference.Key("zqnobody1900_y"), None))),
        Right(
          Map(
            walls -> Referable
              .Described(tell.key, Some(Reference.Label("The walls of Zqtell")), Referable.State.Renamed(tell.key)),
            bare -> Referable.Described(bare.key, Some(Reference.Label("Untitled")), Referable.State.Live)
          )
        )
      )
    }

  private def written: Put = Put(
    title = Source.Title("Tin roads of Zqland"),
    authors = Vector(Source.Author("Zqauthor, Ann")),
    doi = Some(Source.Doi("10.5555/zq.open")),
    year = Some(Year(2019L)),
    venue = Some(Source.Venue("Journal of Zq Studies")),
    status = Some(Source.Status.Current),
    topics = Vector(Source.Topic("tin")),
    regions = Vector(Source.Region("Zqland")),
    tags = Vector(Source.Tag("roads")),
    period = Samples.lateBronze,
    summary = Some(Source.Summary("Roads of tin.")),
    body = Some(Body.Text("# Roads\n\nTin went by road.\n\n## Ports\n\nAnd then by sea.")),
    notes = Some(Source.Notes("Read once.")),
    citedBy = Some(Source.Count(120)),
    influential = Some(Source.Count(4)),
    provenance = Some(Source.Provenance("unpaywall")),
    calibre = Some(Source.CalibreId("77")),
    findings = Vector(
      Finding.Input(
        claim = Finding.Claim("Tin went by road."),
        region = Some(Finding.Region("Zqland")),
        point = None,
        period = Samples.lateBronze,
        periodName = None,
        tags = Vector(Finding.Tag("roads")),
        confidence = Some(Finding.Confidence.High),
        significance = None
      ),
      Finding.Input(
        claim = Finding.Claim("And then by sea."),
        region = None,
        point = None,
        period = None,
        periodName = None,
        tags = Vector.empty,
        confidence = None,
        significance = Some(Finding.Significance.Mention)
      )
    ),
    edges = Vector.empty
  )

  private def manual: Creator = Creator.Manual(Creator.Part.Unrecorded)

  private def writer: Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)

  private def now: Source.Time = Source.Time.of(Samples.site.clock)

  private def unchanged: Patch = Patch(
    metadata = Patch.Metadata.unchanged,
    summary = None,
    body = None,
    notes = None,
    topics = None,
    regions = None,
    period = Patch.Edit.Kept,
    tags = None,
    findings = None,
    edges = None,
    expected = None
  )

  test("a put under a new citekey stores a new source, read back as written"):
    withService(library) { sources =>
      val citekey = Citekey("zqauthor2019_roads")
      val stored = sources.put(citekey, written, manual)(using writer)
      assertEquals(stored.map(_.status), Right(Source.Status.Current))
      assertEquals(stored.map(_.updated), Right(now))
      assertEquals(stored.map(_.origin), Right(Samples.origin))
      assertEquals(sources.get(citekey), stored)
      assertEquals(sources.citekeys.map(_.contains(citekey)), Right(true))
    }

  test("a put's body is stored as its scan and cut into chunks by heading; a put without one clears both"):
    withService(library) { sources =>
      val citekey = Citekey("zqauthor2019_roads")
      val _ = sources.put(citekey, written, manual)(using writer)
      assertEquals(sources.scan(citekey), Right(written.body))
      assertEquals(
        sources.body(citekey).map(_.chunks.map(chunk => (chunk.heading, chunk.text))),
        Right(
          Vector(
            Some(Body.Heading("Roads")) -> Body.Text("Tin went by road."),
            Some(Body.Heading("Roads > Ports")) -> Body.Text("And then by sea.")
          )
        )
      )
      val _ = sources.put(Samples.tell.citekey, written.modify(_.body).setTo(None), manual)(using writer)
      assertEquals(sources.scan(Samples.tell.citekey), Right(None))
      assertEquals(sources.body(Samples.tell.citekey), Right(Body.empty))
    }

  test("a put's findings are numbered from #0 under the source; a later put keeps an id's uid and drops the rest"):
    withService(library) { sources =>
      val citekey = Citekey("zqauthor2019_roads")
      val _ = sources.put(citekey, written, manual)(using writer)
      val first = sources.findings(citekey)
      assertEquals(
        first.map(_.map(finding => (finding.id, finding.claim, finding.confidence, finding.significance))),
        Right(
          Vector(
            (
              Finding.Id("zqauthor2019_roads#0"),
              Finding.Claim("Tin went by road."),
              Some(Finding.Confidence.High),
              None
            ),
            (
              Finding.Id("zqauthor2019_roads#1"),
              Finding.Claim("And then by sea."),
              None,
              Some(Finding.Significance.Mention)
            )
          )
        )
      )
      assertEquals(first.map(_.map(_.period)), Right(Vector(Samples.lateBronze, None)))
      assertEquals(first.map(_.map(_.creator).distinct), Right(Vector(manual)))
      assertEquals(first.map(_.map(_.origin).distinct), Right(Vector(Samples.origin)))
      val _ = sources.put(citekey, written.modify(_.findings).using(_.take(1)), manual)(using writer)
      val second = sources.findings(citekey)
      assertEquals(second.map(_.map(_.id)), Right(Vector(Finding.Id("zqauthor2019_roads#0"))))
      assertEquals(second.map(_.map(_.uid)), first.map(_.take(1).map(_.uid)))
    }

  test("a patch removes findings by id, adds above every stored and named number, or replaces them all"):
    withService(library) { sources =>
      val citekey = Citekey("zqauthor2019_roads")
      val _ = sources.put(citekey, written, manual)(using writer)
      val claims = written.findings
      val removed = unchanged
        .modify(_.findings)
        .setTo(
          Some(
            Patch.Findings(
              add = claims.take(1),
              remove = Vector(Finding.Id("zqauthor2019_roads#0")),
              replace = None
            )
          )
        )
      val _ = sources.patch(citekey, removed, manual)(using writer)
      assertEquals(
        sources.findings(citekey).map(_.map(finding => finding.id -> finding.claim)),
        Right(
          Vector(
            Finding.Id("zqauthor2019_roads#1") -> Finding.Claim("And then by sea."),
            Finding.Id("zqauthor2019_roads#2") -> Finding.Claim("Tin went by road.")
          )
        )
      )
      val highest = unchanged
        .modify(_.findings)
        .setTo(
          Some(
            Patch.Findings(add = claims.take(1), remove = Vector(Finding.Id("zqauthor2019_roads#2")), replace = None)
          )
        )
      val _ = sources.patch(citekey, highest, manual)(using writer)
      assertEquals(
        sources.findings(citekey).map(_.map(_.id)),
        Right(Vector(Finding.Id("zqauthor2019_roads#1"), Finding.Id("zqauthor2019_roads#3")))
      )
      val replaced = unchanged
        .modify(_.findings)
        .setTo(Some(Patch.Findings(add = Vector.empty, remove = Vector.empty, replace = Some(claims.drop(1)))))
      val _ = sources.patch(citekey, replaced, manual)(using writer)
      assertEquals(
        sources.findings(citekey).map(_.map(finding => finding.id -> finding.claim)),
        Right(Vector(Finding.Id("zqauthor2019_roads#0") -> Finding.Claim("And then by sea.")))
      )
    }

  test("a patch's body replaces the scan and its chunks; a patch without one keeps them"):
    withService(library) { sources =>
      val kept = sources.patch(Samples.tell.citekey, unchanged, manual)(using writer)
      assertEquals(kept.map(_.citekey), Right(Samples.tell.citekey))
      assertEquals(sources.body(Samples.tell.citekey), Right(Samples.tellBody))
      val rescanned = unchanged.modify(_.body).setTo(Some(Body.Text("Only this.")))
      val _ = sources.patch(Samples.tell.citekey, rescanned, manual)(using writer)
      assertEquals(sources.scan(Samples.tell.citekey), Right(Some(Body.Text("Only this."))))
      assertEquals(sources.body(Samples.tell.citekey).map(_.text), Right(Body.Text("Only this.")))
    }

  private def wrote(done: Import.Done): Boolean = done match
    case Import.Done.Written(_) => true
    case Import.Done.Skipped(_) => false

  test("an import writes a note's source; one the stored source changed after is skipped, unless edited later"):
    withService(library) { sources =>
      val fresh = Import(
        citekey = Citekey("zqauthor2019_roads"),
        put = written,
        edited = Some(Import.Edited(0L)),
        numbered = Vector.empty
      )
      val stored = sources.imported(fresh, manual)(using writer)
      assertEquals(stored.map(wrote), Right(true))
      assertEquals(sources.get(fresh.citekey).map(_.title), Right(written.title))
      val stale =
        Import(citekey = Samples.tell.citekey, put = written, edited = Some(Import.Edited(0L)), numbered = Vector.empty)
      assertEquals(sources.imported(stale, manual)(using writer), Right(Import.Done.Skipped(Samples.tell.citekey)))
      assertEquals(sources.get(Samples.tell.citekey), Right(Samples.tell))
      val later = Import(
        citekey = Samples.tell.citekey,
        put = written,
        edited = Some(Import.Edited(Long.MaxValue)),
        numbered = Vector.empty
      )
      val replaced = sources.imported(later, manual)(using writer)
      assertEquals(sources.get(Samples.tell.citekey).map(_.title), Right(written.title))
      assertEquals(replaced.map(wrote), Right(true))
      val forced = Import(citekey = Samples.bare.citekey, put = written, edited = None, numbered = Vector.empty)
      assertEquals(sources.imported(forced, manual)(using writer).map(wrote), Right(true))
    }

  test("export then seed is identity on findings: every id, uid and claim survives gaps and double-digit ids"):
    withService(library) { sources =>
      val citekey = Citekey("zqauthor2019_roads")
      val texts = Vector(
        Finding.Claim("c0"),
        Finding.Claim("c1"),
        Finding.Claim("c2"),
        Finding.Claim("c3"),
        Finding.Claim("c4"),
        Finding.Claim("c5"),
        Finding.Claim("c6"),
        Finding.Claim("c7"),
        Finding.Claim("c8"),
        Finding.Claim("c9"),
        Finding.Claim("c10"),
        Finding.Claim("c11")
      )
      val claims = texts.map(text =>
        Finding.Input(
          claim = text,
          region = None,
          point = None,
          period = None,
          periodName = None,
          tags = Vector.empty,
          confidence = None,
          significance = None
        )
      )
      assert(sources.put(citekey, written.modify(_.findings).setTo(claims), manual)(using writer).isRight)
      val gaps = Patch.empty
        .modify(_.findings)
        .setTo(
          Some(
            Patch.Findings(
              add = Vector.empty,
              remove = Vector(Finding.Id("zqauthor2019_roads#2"), Finding.Id("zqauthor2019_roads#5")),
              replace = None
            )
          )
        )
      assert(sources.patch(citekey, gaps, manual)(using writer).isRight)
      val before = sources.findings(citekey).fold(problems => fail(problems.toString), identity)
      assertEquals(before.size, 10)
      val source = sources.get(citekey).fold(problems => fail(problems.toString), identity)
      val format = NoteYaml()
      val text = format.written(SourceNote.of(source, before, Vector.empty))
      val asked = format
        .read(text)
        .getOrElse(fail("the exported note did not read back"))
        .imported(text, None, None, None)
        .fold(problems => fail(problems.toString), identity)
      assertEquals(sources.imported(asked, Creator.unrecorded)(using writer).map(wrote), Right(true))
      val after = sources.findings(citekey).fold(problems => fail(problems.toString), identity)
      def kept(found: Vector[Finding]) = found.map(finding => (finding.id, finding.uid, finding.claim)).toSet
      assertEquals(kept(after), kept(before))
      assertEquals(before.find(_.id == Finding.Id("zqauthor2019_roads#10")).map(_.claim), Some(Finding.Claim("c10")))
      val added = asked.modify(_.put.findings).using(_ :+ claims.head).modify(_.numbered).using(_ :+ None)
      assert(sources.imported(added, manual)(using writer).isRight)
      assertEquals(
        sources.findings(citekey).map(_.map(_.id).toSet -- before.map(_.id).toSet),
        Right(Set(Finding.Id("zqauthor2019_roads#12")))
      )
    }

  test("an import under a former citekey is refused and writes nothing"):
    withService(library) { sources =>
      val former = Import(citekey = Citekey("zqalpha1989_walls"), put = written, edited = None, numbered = Vector.empty)
      assertEquals(
        sources.imported(former, manual)(using writer).left.map(_.toVector),
        Left(
          Vector[Problem](Source.Problem.Renamed(former = Citekey("zqalpha1989_walls"), current = Samples.tell.citekey))
        )
      )
      assertEquals(sources.get(Samples.tell.citekey), Right(Samples.tell))
    }

  test("a put under a former citekey replaces the current source, keeping its uid, creator and date added"):
    withService(library) { sources =>
      val replaced = sources.put(Citekey("zqalpha1989_walls"), written, manual)(using writer)
      assertEquals(replaced.map(_.citekey), Right(Samples.tell.citekey))
      assertEquals(replaced.map(_.uid), Right(Samples.tell.uid))
      assertEquals(replaced.map(_.creator), Right(Samples.tell.creator))
      assertEquals(replaced.map(_.added), Right(Samples.tell.added))
      assertEquals(replaced.map(_.sha256), Right(Samples.tell.sha256))
      assertEquals(replaced.map(_.title), Right(written.title))
      assertEquals(sources.get(Samples.tell.citekey), replaced)
    }

  test("a patch asked against the stored time applies and is read back; a second one against the old time is stale"):
    withService(library) { sources =>
      val first = Patch(
        metadata = Patch.Metadata.unchanged,
        summary = Some(Source.Summary("Walls, again.")),
        body = None,
        notes = None,
        topics = None,
        regions = None,
        period = Patch.Edit.Kept,
        tags = Some(Patch.Tags(add = Vector(Source.Tag("walls")), remove = Vector(Source.Tag("zq-oracle")), None)),
        findings = None,
        edges = None,
        expected = Some(Samples.tell.updated)
      )
      val patched = sources.patch(Citekey("zqalpha1989_walls"), first, manual)(using writer)
      assertEquals(patched.map(_.summary), Right(Some(Source.Summary("Walls, again."))))
      assertEquals(patched.map(_.tags), Right(Vector(Source.Tag("zq-trade"), Source.Tag("walls"))))
      assertEquals(sources.get(Samples.tell.citekey), patched)
      assertEquals(
        sources.patch(Samples.tell.citekey, first, manual)(using writer).left.map(_.toVector),
        Left(Vector[Problem](Patch.Problem.Stale(Samples.tell.citekey, Samples.tell.updated)))
      )
    }

  test("a patch clears a source's period and regions, and the source reads back undated and unplaced"):
    withService(library) { sources =>
      val dated = Patch.empty
        .modify(_.period)
        .setTo(Samples.lateBronze.fold[Patch.Edit[Period]](Patch.Edit.Kept)(Patch.Edit.Replaced(_)))
        .modify(_.regions)
        .setTo(Some(Vector(Source.Region("Zqland"))))
      val first = sources.patch(Samples.tell.citekey, dated, manual)(using writer)
      assertEquals(first.map(_.period), Right(Samples.lateBronze))
      assertEquals(first.map(_.regions), Right(Vector(Source.Region("Zqland"))))
      val cleared = Patch.empty.modify(_.period).setTo(Patch.Edit.Cleared).modify(_.regions).setTo(Some(Vector.empty))
      val patched = sources.patch(Samples.tell.citekey, cleared, manual)(using writer)
      assertEquals(patched.map(_.period), Right(None))
      assertEquals(patched.map(_.regions), Right(Vector.empty))
      assertEquals(sources.get(Samples.tell.citekey), patched)
      val kept = sources.patch(Samples.tell.citekey, Patch.empty, manual)(using writer)
      assertEquals(kept.map(_.period), Right(None))
    }

  test("a patch of a citekey no source has is missing"):
    withService(library) { sources =>
      assertEquals(
        sources.patch(Citekey("zqnobody1900_y"), unchanged, manual)(using writer).left.map(_.toVector),
        Left(Vector[Problem](Source.Problem.Missing(Citekey("zqnobody1900_y"))))
      )
    }

  test("superseded is written only with a superseded_by edge from the source, stored or parked"):
    val superseded = Patch(
      metadata = Patch.Metadata(
        title = None,
        authors = None,
        year = None,
        venue = None,
        doi = None,
        status = Some(Source.Status.Superseded),
        provenance = None,
        calibre = None,
        clear = Set.empty
      ),
      summary = None,
      body = None,
      notes = None,
      topics = None,
      regions = None,
      period = Patch.Edit.Kept,
      tags = None,
      findings = None,
      edges = None,
      expected = None
    )
    val linked = LibraryState(
      sources = library.sources,
      renamed = library.renamed,
      bodies = library.bodies,
      scans = library.scans,
      edges = Vector(
        Edge(
          from = Samples.bare.citekey,
          to = Samples.tell.citekey,
          kind = Edge.Kind.SupersededBy,
          creator = manual,
          created = None
        )
      ),
      unresolved = Vector(
        Edge.Unresolved(
          from = Samples.tell.citekey,
          to = Edge.Name("zqlater2024"),
          kind = Edge.Kind.Cites,
          creator = manual
        )
      ),
      findings = Vector.empty
    )
    withService(linked) { sources =>
      assertEquals(
        sources.patch(Samples.bare.citekey, superseded, manual)(using writer).map(_.status),
        Right(Source.Status.Superseded)
      )
      assertEquals(
        sources.patch(Samples.tell.citekey, superseded, manual)(using writer).left.map(_.toVector),
        Left(Vector[Problem](Patch.Problem.SupersededUnlinked(Samples.tell.citekey)))
      )
    }

  test("a patch keeps every unchanged edge's creator and time; only an added edge is the caller's"):
    val created = Edge.Time.lift.carried(Samples.tell.updated)
    val seeded = LibraryState(
      sources = library.sources,
      renamed = library.renamed,
      bodies = library.bodies,
      scans = library.scans,
      edges = Vector(
        Edge(
          from = Samples.bare.citekey,
          to = Samples.tell.citekey,
          kind = Edge.Kind.Cites,
          creator = manual,
          created = Some(created)
        )
      ),
      unresolved = Vector(
        Edge.Unresolved(
          from = Samples.bare.citekey,
          to = Edge.Name("zqlater2024"),
          kind = Edge.Kind.Cites,
          creator = manual
        )
      ),
      findings = Vector.empty
    )
    val other = Creator.unrecorded
    withService(seeded) { sources =>
      val retitled = Patch.empty.modify(_.metadata.title).setTo(Some(Source.Title("Retitled, edges untouched")))
      assert(sources.patch(Samples.bare.citekey, retitled, other)(using writer).isRight)
      val after = sources.edges(Samples.bare.citekey).fold(problems => fail(problems.toString), identity)
      assertEquals(
        after.resolved.map(edge => (edge.to, edge.creator, edge.created)),
        Vector((Samples.tell.citekey, manual, Some(created)))
      )
      assertEquals(after.parked.map(edge => (edge.to, edge.creator)), Vector((Edge.Name("zqlater2024"), manual)))
      val more = Patch.empty
        .modify(_.edges)
        .setTo(
          Some(
            Patch.Edges(
              add = Vector(input(Edge.Name.of(Samples.tell.citekey), Edge.Kind.Confirms, None)),
              remove = Vector(input(Edge.Name("zqlater2024"), Edge.Kind.Cites, None))
            )
          )
        )
      assert(sources.patch(Samples.bare.citekey, more, other)(using writer).isRight)
      val grown = sources.edges(Samples.bare.citekey).fold(problems => fail(problems.toString), identity)
      assertEquals(
        grown.resolved.map(edge => (edge.kind, edge.creator)).sortBy(_._1.ordinal),
        Vector((Edge.Kind.Cites, manual), (Edge.Kind.Confirms, other))
      )
      assertEquals(grown.resolved.find(_.kind == Edge.Kind.Cites).flatMap(_.created), Some(created))
      assertEquals(grown.parked, Vector.empty)
    }

  private def roads: Citekey = Citekey("zqauthor2019_roads")

  private def sea: Citekey = Citekey("zqlater2024_sea")

  private def input(to: Edge.Name, kind: Edge.Kind, from: Option[Citekey]): Edge.Input =
    Edge.Input(to = to, kind = kind, from = from.map(Edge.Name.of))

  private def resolvedOf(sources: SourceService, citekey: Citekey): Either[Problems, Set[(Citekey, Edge.Kind)]] =
    sources.edges(citekey).map(_.resolved.map(edge => edge.to -> edge.kind).toSet)

  private def parkedOf(sources: SourceService, citekey: Citekey): Either[Problems, Set[(Edge.Name, Edge.Kind)]] =
    sources.edges(citekey).map(_.parked.map(edge => edge.to -> edge.kind).toSet)

  test("a put's edge to a source or a former citekey is stored to the source; one to an unknown name is parked"):
    withService(library) { sources =>
      val edged = written
        .modify(_.edges)
        .setTo(
          Vector(
            input(Edge.Name("zqalpha1989_walls"), Edge.Kind.References, None),
            input(Edge.Name("zqnone2000_x"), Edge.Kind.Cites, Some(roads)),
            input(Edge.Name("zqlater2024_sea"), Edge.Kind.Updates, None)
          )
        )
      val stored = sources.put(roads, edged, manual)(using writer)
      assertEquals(
        resolvedOf(sources, roads),
        Right(Set(Samples.tell.citekey -> Edge.Kind.References, Samples.bare.citekey -> Edge.Kind.Cites))
      )
      assertEquals(parkedOf(sources, roads), Right(Set(Edge.Name("zqlater2024_sea") -> Edge.Kind.Updates)))
      assertEquals(sources.edges(roads).map(_.resolved.map(_.creator).distinct), Right(Vector(manual)))
      assertEquals(sources.get(roads), stored)
    }

  test("a put of the source a parked edge names promotes it, and the citing source is touched"):
    withService(library) { sources =>
      val parked = written.modify(_.edges).setTo(Vector(input(Edge.Name("zqlater2024_sea"), Edge.Kind.Updates, None)))
      val _ = sources.put(roads, parked, manual)(using writer)
      val _ = sources.put(sea, written, manual)(using writer)
      assertEquals(resolvedOf(sources, roads), Right(Set(sea -> Edge.Kind.Updates)))
      assertEquals(parkedOf(sources, roads), Right(Set.empty))
      assertEquals(sources.get(roads).map(_.updated), Right(now))
    }

  test("a put whose edge names another source as src, or leads to the source itself, is refused and writes nothing"):
    withService(library) { sources =>
      val other = written.modify(_.edges).setTo(Vector(input(Edge.Name("zqbeta2001_cove"), Edge.Kind.Cites, Some(sea))))
      assertEquals(
        sources.put(roads, other, manual)(using writer).left.map(_.toVector),
        Left(
          Vector[Problem](
            Edge.Problem.StoredOn(
              from = Edge.Name.of(sea),
              to = Edge.Name("zqbeta2001_cove"),
              kind = Edge.Kind.Cites,
              part = Edge.Part.Written
            )
          )
        )
      )
      assertEquals(sources.citekeys.map(_.contains(roads)), Right(false))
      val itself = written.modify(_.edges).setTo(Vector(input(Edge.Name("zqalpha1989_walls"), Edge.Kind.Cites, None)))
      assertEquals(
        sources.put(Samples.tell.citekey, itself, manual)(using writer).left.map(_.toVector),
        Left(Vector[Problem](Edge.Problem.ToItself(Samples.tell.citekey)))
      )
    }

  test("a patch's edges are added and removed; a superseded_by edge added with the status lets it be written"):
    withService(library) { sources =>
      val _ = sources.put(
        roads,
        written.modify(_.edges).setTo(Vector(input(Edge.Name("zqbeta2001_cove"), Edge.Kind.Cites, None))),
        manual
      )(using writer)
      val superseding = unchanged
        .modify(_.metadata)
        .setTo(Patch.Metadata.unchanged.modify(_.status).setTo(Some(Source.Status.Superseded)))
        .modify(_.edges)
        .setTo(
          Some(
            Patch.Edges(
              add = Vector(input(Edge.Name("zqalpha1990_tell"), Edge.Kind.SupersededBy, Some(roads))),
              remove = Vector(input(Edge.Name("zqbeta2001_cove"), Edge.Kind.Cites, None))
            )
          )
        )
      assertEquals(
        sources.patch(roads, superseding, manual)(using writer).map(_.status),
        Right(Source.Status.Superseded)
      )
      assertEquals(resolvedOf(sources, roads), Right(Set(Samples.tell.citekey -> Edge.Kind.SupersededBy)))
    }

  test("resolving moves each parked edge whose target names one source, by its short form too, but not to itself"):
    withService(library) { sources =>
      val parked = written
        .modify(_.edges)
        .setTo(
          Vector(
            input(Edge.Name("ZqAlpha1990"), Edge.Kind.Challenges, None),
            input(Edge.Name("zqauthor2019"), Edge.Kind.Cites, None),
            input(Edge.Name("zqnobody1900"), Edge.Kind.Cites, None)
          )
        )
      val _ = sources.put(roads, parked, manual)(using writer)
      assertEquals(sources.resolve(manual)(using writer), Right(Edge.Count(1)))
      assertEquals(resolvedOf(sources, roads), Right(Set(Samples.tell.citekey -> Edge.Kind.Challenges)))
      assertEquals(
        parkedOf(sources, roads),
        Right(Set(Edge.Name("zqauthor2019") -> Edge.Kind.Cites, Edge.Name("zqnobody1900") -> Edge.Kind.Cites))
      )
      assertEquals(sources.resolve(manual)(using writer), Right(Edge.Count(0)))
    }

  private def walls: Citekey = Citekey("zqauthor2020_walls")

  private def citing: Put =
    written
      .modify(_.notes)
      .setTo(
        Some(
          Source.Notes("See [[zqauthor2019_roads]], [[ zqauthor2019 #Ports|the roads]] and ![[zqauthor2019_roads]].")
        )
      )
      .modify(_.summary)
      .setTo(Some(Source.Summary("On [[zqauthor2019_roads]].")))
      .modify(_.findings)
      .setTo(Vector.empty)
      .modify(_.edges)
      .setTo(Vector(input(Edge.Name("zqauthor2019_roads"), Edge.Kind.Cites, None)))

  private def renamed(sources: SourceService)(move: (Citekey, Citekey)): Either[Problems, Rename.Done] =
    sources.rename(citekey = move._1, to = move._2, creator = manual)(using writer)

  test("a rename moves the source, its findings and edges to the new citekey; the old one names it from then on"):
    withService(library) { sources =>
      val _ = sources.put(roads, written, manual)(using writer)
      val _ = sources.put(sea, citing, manual)(using writer)
      val done = renamed(sources)(roads -> walls)
      assertEquals(done.map(_.source.citekey), Right(walls))
      assertEquals(done.map(_.from), Right(roads))
      assertEquals(done.map(_.findings), Right(Rename.Count(2)))
      assertEquals(done.map(_.source.updated), Right(now))
      assertEquals(
        sources.findings(walls).map(_.map(_.id)),
        Right(Vector(Finding.Id("zqauthor2020_walls#0"), Finding.Id("zqauthor2020_walls#1")))
      )
      assertEquals(sources.get(roads).map(_.citekey), Right(walls))
      assertEquals(sources.current(roads), Right(Some(walls)))
      assertEquals(resolvedOf(sources, sea), Right(Set(walls -> Edge.Kind.Cites)))
      assertEquals(sources.citekeys.map(keys => (keys.contains(roads), keys.contains(walls))), Right((false, true)))
      assertEquals(
        sources.aliases.map(_.filter(_.current == walls)),
        Right(Vector(Source.Alias(former = roads, current = walls)))
      )
    }

  test("a rename rewrites the [[links]] to the old citekey and its short forms in every source's text, embeds kept"):
    withService(library) { sources =>
      val _ = sources.put(roads, written, manual)(using writer)
      val _ = sources.put(sea, citing, manual)(using writer)
      val done = renamed(sources)(roads -> walls)
      assertEquals(done.map(_.retexted.map(_.citekey)), Right(Vector(sea)))
      assertEquals(done.map(_.links), Right(Rename.Count(3)))
      assertEquals(
        sources.get(sea).map(source => (source.notes, source.summary, source.updated)),
        Right(
          (
            Some(
              Source.Notes(
                "See [[zqauthor2020_walls]], [[ zqauthor2020_walls #Ports|the roads]] and ![[zqauthor2019_roads]]."
              )
            ),
            Some(Source.Summary("On [[zqauthor2020_walls]].")),
            now
          )
        )
      )
    }

  test("a rename by a former citekey renames the source it names; back to a former citekey drops that alias"):
    withService(library) { sources =>
      assertEquals(renamed(sources)(Citekey("zqalpha1989_walls") -> walls).map(_.from), Right(Samples.tell.citekey))
      assertEquals(renamed(sources)(walls -> Samples.tell.citekey).map(_.source.citekey), Right(Samples.tell.citekey))
      assertEquals(
        sources.aliases.map(_.map(alias => alias.former -> alias.current).toSet),
        Right(Set(Citekey("zqalpha1989_walls") -> Samples.tell.citekey, walls -> Samples.tell.citekey))
      )
    }

  test("a rename to a taken citekey, to another source's former one, to itself or of no source is refused"):
    withService(library) { sources =>
      val _ = sources.put(roads, written, manual)(using writer)
      assertEquals(
        renamed(sources)(roads -> Samples.bare.citekey).left.map(_.toVector),
        Left(Vector[Problem](Rename.Problem.Taken(Samples.bare.citekey)))
      )
      assertEquals(
        renamed(sources)(roads -> Citekey("zqalpha1989_walls")).left.map(_.toVector),
        Left(Vector[Problem](Rename.Problem.Aliased(Citekey("zqalpha1989_walls"), other = Samples.tell.citekey)))
      )
      assertEquals(
        renamed(sources)(roads -> roads).left.map(_.toVector),
        Left(Vector[Problem](Rename.Problem.Same(roads)))
      )
      assertEquals(
        renamed(sources)(Citekey("zqnobody1900_y") -> walls).left.map(_.toVector),
        Left(Vector[Problem](Source.Problem.Missing(Citekey("zqnobody1900_y"))))
      )
      assertEquals(sources.get(roads).map(_.citekey), Right(roads))
    }

  private def deleted(sources: SourceService, citekey: Citekey, mode: Deletion.Mode): Either[Problems, Deletion] =
    sources.delete(citekey = citekey, mode = mode, creator = manual)(using writer)

  private def counted(deletion: Either[Problems, Deletion]): Either[Problems, Map[Deletion.Part, Deletion.Rows]] =
    deletion.map(
      _.report.counts
        .filter(count => Set(Deletion.Part.Findings, Deletion.Part.EdgesIn, Deletion.Part.Aliases).contains(count.part))
        .map(count => count.part -> count.rows)
        .toMap
    )

  test("a dry run of a delete, by a former citekey too, reports what would go and removes nothing"):
    withService(library) { sources =>
      val _ = sources.put(roads, written, manual)(using writer)
      val _ = sources.put(sea, citing, manual)(using writer)
      val _ = renamed(sources)(roads -> walls)
      val dry = deleted(sources, roads, Deletion.Mode.DryRun)
      assertEquals(dry.map(_.source.citekey), Right(walls))
      assertEquals(dry.map(_.aliases), Right(Vector(roads)))
      assertEquals(dry.map(_.edgesIn.map(edge => (edge.from, edge.kind))), Right(Vector(sea -> Edge.Kind.Cites)))
      assertEquals(
        counted(dry),
        Right(
          Map(
            Deletion.Part.Findings -> Deletion.Rows(2),
            Deletion.Part.EdgesIn -> Deletion.Rows(1),
            Deletion.Part.Aliases -> Deletion.Rows(1)
          )
        )
      )
      assertEquals(dry.map(_.report.blockers), Right(Vector.empty))
      assertEquals(sources.get(walls).map(_.citekey), Right(walls))
    }

  test("a delete removes the source with its findings and aliases; the edges to it are parked under its citekey"):
    withService(library) { sources =>
      val _ = sources.put(roads, written, manual)(using writer)
      val _ = sources.put(sea, citing, manual)(using writer)
      assertEquals(deleted(sources, roads, Deletion.Mode.Apply).map(_.source.citekey), Right(roads))
      assertEquals(
        sources.get(roads).left.map(_.toVector),
        Left(Vector[Problem](Source.Problem.Missing(roads)))
      )
      assertEquals(resolvedOf(sources, sea), Right(Set.empty))
      assertEquals(parkedOf(sources, sea), Right(Set(Edge.Name.of(roads) -> Edge.Kind.Cites)))
      assertEquals(sources.get(sea).map(_.updated), Right(now))
      assertEquals(
        deleted(sources, roads, Deletion.Mode.DryRun).left.map(_.toVector),
        Left(Vector[Problem](Source.Problem.Missing(roads)))
      )
    }

  test("a rename promotes the parked edges whose name is the new citekey or reaches it as a short form"):
    withService(library) { sources =>
      val waiting = written
        .modify(_.findings)
        .setTo(Vector.empty)
        .modify(_.edges)
        .setTo(
          Vector(
            input(Edge.Name("zqauthor2020"), Edge.Kind.Cites, None),
            input(Edge.Name("zqauthor2020_walls"), Edge.Kind.Updates, None)
          )
        )
      val _ = sources.put(sea, waiting, manual)(using writer)
      val _ = sources.put(roads, written, manual)(using writer)
      assertEquals(renamed(sources)(roads -> walls).map(_.promoted), Right(Rename.Count(2)))
      assertEquals(resolvedOf(sources, sea), Right(Set(walls -> Edge.Kind.Cites, walls -> Edge.Kind.Updates)))
      assertEquals(parkedOf(sources, sea), Right(Set.empty))
    }

  test("OCR creates a skeleton with the original hash and body chunks"):
    withService(library) { sources =>
      val key = Citekey("zqa_converted")
      val scan = Body.Text("# Section\n\nRead from a synthetic document.\u0000\n")
      val sha = Source.Sha256("abc123")
      val source = sources.converted(key, scan, sha, manual)(using writer).getOrElse(fail("no converted source"))
      assertEquals(source.title, Source.Title("zqa_converted"))
      assertEquals(source.provenance, Some(Source.Provenance("ocr")))
      assertEquals(source.status, Source.Status.Unassessed)
      assertEquals(source.sha256, Some(sha))
      assertEquals(sources.scan(key), Right(scan.written))
      assertEquals(sources.body(key), Right(Samples.site.cut(scan.written)))
    }

  test("re-OCR through a former citekey preserves enrichment, findings and edges"):
    withService(library) { sources =>
      val before = sources.get(Samples.tell.citekey).getOrElse(fail("no source"))
      val findings = sources.findings(before.citekey)
      val edges = sources.edges(before.citekey)
      val scan = Body.Text("# Replaced\n\nA new reading.")
      val sha = Source.Sha256("def456")
      val converted = sources.converted(Citekey("zqalpha1989_walls"), scan, sha, manual)(using writer)
      assertEquals(converted, Right(before.modify(_.updated).setTo(now).modify(_.sha256).setTo(Some(sha))))
      assertEquals(sources.findings(before.citekey), findings)
      assertEquals(sources.edges(before.citekey), edges)
      assertEquals(sources.body(before.citekey), Right(Samples.site.cut(Some(scan))))
      assertEquals(sources.holders(sha), Right(Vector(before.citekey)))
    }
