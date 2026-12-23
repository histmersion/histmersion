package com.histmersion
package domain.library.collections

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problems}
import domain.library.Citekey
import domain.library.acquisition.Acquiring
import domain.library.ingest.Ingest
import domain.library.sources.{Patch, Source, SourceService}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

abstract class CollectionsContract extends FunSuite:
  protected def withSources[A](use: SourceService => A): A
  private def writer: Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
  private def creator: Creator = Creator.Manual(Creator.Part.Unrecorded)
  private def value[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)
  private def put(sources: SourceService, key: Citekey)(using Granted.LibraryWrite): Source = value(
    sources.put(key, Acquiring.put(key, None, None, None, Vector.empty), creator)
  )

  test("pending gaps have one total binary order, including punctuation-sensitive citekeys"):
    withSources { sources =>
      given Granted.LibraryWrite = writer
      val keys = Vector(Citekey("zqa_x"), Citekey("zqa-x"), Citekey("zqax"), Citekey("zqa.x"))
      keys.reverse.foreach(put(sources, _))
      val world = Scenario(sources)
      assertEquals(value(world.collections.pending(None)).map(_.source.citekey), keys.sorted)
      assertEquals(
        value(world.collections.pending(Some(Collection.Limit(2)))).map(_.source.citekey),
        keys.sorted.take(2)
      )
      assertEquals(world.collections.pending(Some(Collection.Limit(0))).left.map(_.head.outcome), Left(Outcome.Usage))
    }

  test("CLI metadata uses the same proposal, collision, lending and preservation rules"):
    withSources { sources =>
      given Granted.LibraryWrite = writer
      val world = Scenario(sources)
      assertEquals(world.collections.receive(Shelf.lent, None, creator).left.map(_.head.outcome), Left(Outcome.Refused))
      val received = value(world.collections.receive(Shelf.book, None, creator))
      assertEquals(received.source.citekey, Shelf.metadata.proposed.getOrElse(fail("no proposed citekey")))
      assertEquals(received.job, None)
      val _ = value(
        sources.patch(received.source.citekey, Patch.empty.modify(_.notes).setTo(Some(Source.Notes("keep"))), creator)
      )
      val second = value(world.collections.receive(Shelf.book, None, creator))
      assertEquals(second.source.notes, Some(Source.Notes("keep")))
      assertEquals(value(world.collections.auditItems(Vector(Shelf.book))).findings, Vector.empty)
      assertEquals(
        world.collections
          .receive(Shelf.book.modify(_.id).setTo(Collection.Id("3")), None, creator)
          .left
          .map(_.head.outcome),
        Left(Outcome.Conflict)
      )
      assertEquals(world.provider.written, Vector.empty)
    }

  test("import stores metadata and links the source; a re-import preserves notes and a written summary"):
    withSources { sources =>
      given Granted.LibraryWrite = writer
      val world = Scenario(sources)
      val asked = Collection.Import(Collection.Id("1"), Some(Citekey("zqbook1911_book")), None, Collection.Mode.Preview)
      val first = value(world.collections.importItem(Collection.Name.calibre, asked, creator))
      assertEquals(first.source.calibre, Some(Source.CalibreId("1")))
      assertEquals(first.source.title, Source.Title("A Zq book"))
      assertEquals(first.source.summary, Some(Source.Summary("A description.")))
      assertEquals(first.job, None)
      val patch = Patch.empty
        .modify(_.notes)
        .setTo(Some(Source.Notes("Written notes")))
        .modify(_.summary)
        .setTo(Some(Source.Summary("Written summary")))
      val _ = value(sources.patch(first.source.citekey, patch, creator))
      val second = value(world.collections.importItem(Collection.Name.calibre, asked, creator))
      assertEquals(second.source.notes, Some(Source.Notes("Written notes")))
      assertEquals(second.source.summary, Some(Source.Summary("Written summary")))
      val _ = value(
        sources.patch(first.source.citekey, Patch.empty.modify(_.summary).setTo(Some(Source.Summary("  "))), creator)
      )
      val third = value(world.collections.importItem(Collection.Name.calibre, asked, creator))
      assertEquals(third.source.summary, Some(Source.Summary("A description.")))
    }

  test("implicit collisions, lending-only entries and missing entries refuse before writing"):
    withSources { sources =>
      given Granted.LibraryWrite = writer
      val world = Scenario(sources)
      val key = Shelf.metadata.proposed.getOrElse(fail("no fixture citekey"))
      val _ = put(sources, key)
      val asked = Collection.Import(Collection.Id("1"), None, None, Collection.Mode.Preview)
      assertEquals(
        world.collections.importItem(Collection.Name.calibre, asked, creator).left.map(_.head.outcome),
        Left(Outcome.Conflict)
      )
      assertEquals(
        world.collections
          .importItem(Collection.Name.archive, asked.modify(_.id).setTo(Collection.Id("2")), creator)
          .left
          .map(_.head.outcome),
        Left(Outcome.Refused)
      )
      assertEquals(
        world.collections
          .importItem(Collection.Name.calibre, asked.modify(_.id).setTo(Collection.Id("9")), creator)
          .left
          .map(_.head.outcome),
        Left(Outcome.NotFound)
      )
      assertEquals(value(sources.get(key)).calibre, None)
    }

  test("imports queue the original through the same ingest queue as an upload"):
    withSources { sources =>
      given Granted.LibraryWrite = writer
      val world = Scenario(sources)
      val found = value(
        world.collections.importItem(
          Collection.Name.calibre,
          Collection.Import(Collection.Id("1"), Some(Citekey("zq_import")), None, Collection.Mode.Apply),
          creator
        )
      )
      val job = found.job.getOrElse(fail("no queued job"))
      assertEquals(found.problems, Vector.empty)
      assertEquals(world.queue.pending(job.id).map(_.asked.citekey), Some(Citekey("zq_import")))
      assertEquals(world.queue.pending(job.id).map(_.asked.acquireItem), Some(None))
    }

  test("pushing a source that names no author is refused with its own problem, before Calibre is asked"):
    withSources { sources =>
      given Granted.LibraryWrite = writer
      val world = Scenario(sources)
      val key = Citekey("zq_anonymous")
      val _ = put(sources, key)
      val refused = world.collections.push(Collection.Name.calibre, key, Collections.Push.Add, creator)
      assertEquals(
        refused.left.map(_.toVector.map(_.toString)),
        Left(Vector(Collection.Problem.NoAuthors(key).toString))
      )
      assertEquals(refused.left.map(_.head.outcome), Left(Outcome.Usage))
    }

  test("an import naming an acquisition item hands it to the ingest, whose item check refuses an unknown one"):
    withSources { sources =>
      given Granted.LibraryWrite = writer
      val world = Scenario(sources)
      val found = value(
        world.collections.importItem(
          Collection.Name.calibre,
          Collection.Import(
            Collection.Id("1"),
            Some(Citekey("zq_acquired")),
            None,
            Collection.Mode.Apply,
            Some(Ingest.Item(7))
          ),
          creator
        )
      )
      assertEquals(found.job, None)
      assertEquals(found.problems.map(_.toString), Vector(Ingest.Problem.MissingItem(Ingest.Item(7)).toString))
    }

  test("one source's record says whether its original is stored, as its pending gap does, linked or not"):
    withSources { sources =>
      given Granted.LibraryWrite = writer
      val world = Scenario(sources)
      val stored = Citekey("zq_stored")
      val bare = Citekey("zq_metadata")
      val _ = put(sources, stored)
      val _ = put(sources, bare)
      val _ = value(world.save(stored))
      val pending = value(world.collections.pending(None)).map(gap => gap.source.citekey -> gap.original.isDefined)
      assertEquals(pending, Vector(bare -> false, stored -> true))
      assertEquals(value(world.collections.stored(stored)).original.isDefined, true)
      assertEquals(value(world.collections.stored(bare)).original.isDefined, false)
      val _ = value(world.collections.link(Collection.Name.calibre, stored, Collection.Id("1"), creator))
      assertEquals(value(world.collections.stored(stored)).original.isDefined, true)
      assertEquals(world.collections.stored(Citekey("zq_absent")).left.map(_.head.outcome), Left(Outcome.NotFound))
    }

  test("linking removes a gap and unlinked search excludes the canonical numeric id"):
    withSources { sources =>
      given Granted.LibraryWrite = writer
      val world = Scenario(sources)
      val key = Citekey("zq_linked")
      val _ = put(sources, key)
      val _ = value(world.collections.link(Collection.Name.calibre, key, Collection.Id("1"), creator))
      assertEquals(value(world.collections.pending(None)), Vector.empty)
      val found = value(
        world.collections.search(Collection.Name.calibre, Collection.Query(None, None), Collections.Unlinked.Unlinked)
      )
      assertEquals(found.entries.map(_.id), Vector(Collection.Id("2")))
    }

  test("a preview sync writes nothing; apply pushes only stored originals and records their new ids"):
    withSources { sources =>
      given Granted.LibraryWrite = writer
      val world = Scenario(sources)
      val stored = Citekey("zq_stored")
      val _ = put(sources, stored)
      val _ = put(sources, Citekey("zq_metadata"))
      val _ = value(world.save(stored))
      val _ = value(
        sources.patch(
          stored,
          Patch.empty.modify(_.metadata.authors).setTo(Some(Vector(Source.Author("Ada Writer")))),
          creator
        )
      )
      val preview = value(world.collections.sync(Collection.Name.calibre, None, Collection.Mode.Preview, creator))
      assertEquals(preview.pushes, Vector.empty)
      assertEquals(world.provider.written, Vector.empty)
      val applied = value(world.collections.sync(Collection.Name.calibre, None, Collection.Mode.Apply, creator))
      assertEquals(applied.pushes.map(_.citekey), Vector(stored))
      assertEquals(value(sources.get(stored)).calibre, Some(Source.CalibreId("77")))
      assertEquals(value(world.collections.pending(None)).map(_.source.citekey), Vector(Citekey("zq_metadata")))
    }

  test("batch updates distinguish a missing linked entry and never write it"):
    withSources { sources =>
      given Granted.LibraryWrite = writer
      val world = Scenario(sources)
      val key = Citekey("zq_gone")
      val _ = put(sources, key)
      val _ = value(
        sources.patch(key, Patch.empty.modify(_.metadata.calibre).setTo(Some(Source.CalibreId("999"))), creator)
      )
      Vector(Collection.Mode.Preview, Collection.Mode.Apply).foreach { mode =>
        val rows = value(world.collections.updateAll(Collection.Name.calibre, mode, creator))
        assertEquals(rows.map(_.state), Vector(Collections.UpdateState.Missing))
        assertEquals(rows.map(_.id), Vector(Collection.Id("999")))
      }
      assertEquals(world.provider.written, Vector.empty)
    }

  test("an audit judges a shared entry against its best matching source"):
    withSources { sources =>
      given Granted.LibraryWrite = writer
      val world = Scenario(sources)
      val volume = value(
        world.collections.importItem(
          Collection.Name.calibre,
          Collection.Import(Collection.Id("1"), Some(Citekey("zq_volume")), None, Collection.Mode.Preview),
          creator
        )
      )
      val chapter = Citekey("zq_chapter")
      val _ = put(sources, chapter)
      val _ = value(world.collections.link(Collection.Name.calibre, chapter, Collection.Id("1"), creator))
      assertEquals(value(world.collections.audit(Collection.Name.calibre)).findings, Vector.empty)
      assertEquals(
        value(world.collections.updateAll(Collection.Name.calibre, Collection.Mode.Apply, creator)).map(_.state),
        Vector(Collections.UpdateState.Shared)
      )
      assertEquals(world.provider.written, Vector.empty)
      assertEquals(volume.source.calibre, Some(Source.CalibreId("1")))
    }
