package com.histmersion.domain.library.sources

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.problem.Problem
import com.histmersion.domain.library.{Citekey, LibraryState}
import com.histmersion.util.identity.{Readable, Record, RecordService, Referable, Reference}
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

abstract class SourceServiceContract extends FunSuite:
  protected def withService[A](seeded: LibraryState)(use: SourceService => A): A

  private val library = LibraryState(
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
        Referable.Recorded(Source.Referable(sources), RecordService.InMemory(AtomicReference(Record.Fates.none)))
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
