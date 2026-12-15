package com.histmersion
package plugins.calibre

import domain.kernel.problem.Outcome
import plugin.api.{Files, SourceCollection, SourceFetcher}
import util.process.{Argument, Tool}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class CalibreCollectionSuite extends FunSuite:
  test("batch previews and updates read once, retain missing entries and write only changed metadata"):
    Vector(SourceCollection.Mode.Preview, SourceCollection.Mode.Apply).foreach { mode =>
      val library = CraftedLibrary.create(getClass.getClassLoader)
      assertEquals(
        library.run(write = true) { (_, collection) =>
          val first = collection.item(SourceCollection.Id("1")).toOption.flatten.getOrElse(fail("missing first book"))
          val second = collection.item(SourceCollection.Id("2")).toOption.flatten.getOrElse(fail("missing second book"))
          val changed = first.metadata.modify(_.title).setTo(Some(SourceFetcher.Work.Title("A revised atlas")))
          val before = library.called.count(_._2.headOption.contains(Argument("list")))
          val results = collection
            .updateAll(
              Vector(
                SourceCollection.Proposed(first.id, changed),
                SourceCollection.Proposed(second.id, second.metadata),
                SourceCollection.Proposed(SourceCollection.Id("999"), changed)
              ),
              mode
            )
            .fold(problems => fail(problems.toString), identity)
          assertEquals(results.map(_.id), Vector(first.id, second.id, SourceCollection.Id("999")))
          assert(results.head.changes.exists(_.nonEmpty))
          assertEquals(results(1).changes, Right(Vector.empty))
          assertEquals(results.last.changes.left.map(_.head.outcome), Left(Outcome.NotFound))
          assertEquals(library.called.count(_._2.headOption.contains(Argument("list"))) - before, 1)
          assertEquals(
            library.called.count(_._2.headOption.contains(Argument("set_metadata"))),
            if mode == SourceCollection.Mode.Apply then 1 else 0
          )
        },
        Right(())
      )
    }

  test("a read-only host refuses applying a batch without invoking calibredb"):
    val library = CraftedLibrary.create(getClass.getClassLoader)
    assertEquals(
      library.run() { (_, collection) =>
        assertEquals(
          collection.updateAll(Vector.empty, SourceCollection.Mode.Apply).left.map(_.head.outcome),
          Left(Outcome.Refused)
        )
      },
      Right(())
    )
    assertEquals(library.called, Vector.empty)

  test("a busy library permits a batch preview through sqlite but never applies through that fallback"):
    val library = CraftedLibrary.create(getClass.getClassLoader)
    library.mark(Files.Path("busy"))
    assertEquals(
      library.run(write = true) { (_, collection) =>
        val current = collection.item(SourceCollection.Id("1")).toOption.flatten.getOrElse(fail("missing fixture"))
        val proposed = Vector(SourceCollection.Proposed(current.id, current.metadata))
        assert(collection.updateAll(proposed, SourceCollection.Mode.Preview).isRight)
        val reads = library.called.count(_._1 == Tool("sqlite3"))
        assert(reads > 0)
        assertEquals(
          collection.updateAll(proposed, SourceCollection.Mode.Apply).left.map(_.head.outcome),
          Left(Outcome.Refused)
        )
        assertEquals(library.called.count(_._1 == Tool("sqlite3")), reads)
        assert(!library.called.exists(_._2.headOption.contains(Argument("set_metadata"))))
      },
      Right(())
    )

  test("preview uses the same conservative changes as update and writes nothing"):
    val library = CraftedLibrary.create(getClass.getClassLoader)
    assertEquals(
      library.run(write = true) { (_, collection) =>
        val id = SourceCollection.Id("1")
        val before = collection.item(id).toOption.flatten.getOrElse(fail("missing fixture"))
        val changed = before.metadata.modify(_.title).setTo(Some(SourceFetcher.Work.Title("A revised atlas")))
        val planned = collection.preview(id, changed).fold(problems => fail(problems.toString), identity)
        assertEquals(planned.map(_.name), Vector(SourceCollection.Name("title")))
        assertEquals(collection.item(id), Right(Some(before)))
        assert(
          library.called.forall(call => call._1 == Tool("calibredb") && call._2.headOption.contains(Argument("list")))
        )
        assertEquals(collection.update(id, changed), Right(planned))
        assertEquals(collection.preview(id, changed), Right(Vector.empty))
      },
      Right(())
    )

  test("read-only libraries can preview metadata without gaining write authority"):
    val library = CraftedLibrary.create(getClass.getClassLoader)
    assertEquals(
      library.run() { (_, collection) =>
        val id = SourceCollection.Id("1")
        val current = collection.item(id).toOption.flatten.getOrElse(fail("missing fixture"))
        val changed = current.metadata.modify(_.title).setTo(Some(SourceFetcher.Work.Title("Preview only")))
        assert(collection.preview(id, changed).exists(_.nonEmpty))
        assertEquals(collection.item(id), Right(Some(current)))
      },
      Right(())
    )
    assert(library.called.forall(_._2.headOption.contains(Argument("list"))))
