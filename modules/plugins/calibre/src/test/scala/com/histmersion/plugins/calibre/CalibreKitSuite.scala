package com.histmersion.plugins.calibre

import scala.language.experimental.captureChecking
import com.histmersion.domain.kernel.problem.Outcome
import com.histmersion.plugin.api.Text
import com.histmersion.plugin.api.{Files, Plugin, Registry, Settings, SourceCollection, SourceFetcher}
import com.histmersion.plugin.testkit.{HttpMode, PluginHarness}
import com.histmersion.util.plugins.{CopyLimit, PluginSet}
import com.histmersion.util.process.{Argument, Processes, Tool}
import java.time.Duration
import munit.FunSuite

final class CalibreKitSuite extends FunSuite:
  private val id = SourceCollection.Id("1")
  private val query = SourceCollection.Query(None, None)

  private def fixture(): CraftedLibrary^ = CraftedLibrary.create(getClass.getClassLoader)

  private def file(extension: SourceFetcher.File.Extension = SourceFetcher.File.Extension("pdf")): SourceFetcher.File =
    SourceFetcher.File(
      SourceFetcher.File.Source("crafted"),
      None,
      SourceFetcher.File.Bytes.of(Text.utf8Bytes("\u0001\u0002\u0003")),
      extension,
      None
    )

  private def metadata: SourceCollection.Metadata = SourceCollection.Metadata(
    Some(SourceFetcher.Work.Title("A revised atlas")),
    Vector(SourceFetcher.Work.Author("Writer, Ada (editor)")),
    published = Some(SourceCollection.Value("2020-01-01")),
    publisher = Some(SourceCollection.Value("New Press")),
    description = Some(SourceCollection.Description("New description")),
    tags = Vector(SourceCollection.Value("history")),
    identifiers = Map(
      SourceCollection.Name("doi") -> SourceCollection.Value("10.0000/revised"),
      SourceCollection.Name("isbn") -> SourceCollection.Value("9781111111111")
    )
  )

  test("machine reads, searches, metadata and preferred originals run through the host and grants"):
    val library = fixture()
    assertEquals(
      library.run() { (harness, collection) =>
        assertEquals(harness.status, PluginSet.Status.Registered)
        assertEquals(collection.reach, Right(()))
        assertEquals(collection.options.map(_.capabilities), Right(Set(SourceCollection.Capability.Read)))
        assertEquals(collection.search(query).map(_.map(_.id)), Right(Vector(SourceCollection.Id("2"), id)))
        val found = collection
          .search(SourceCollection.Query(Some(SourceCollection.Text("O'Brien")), Some(SourceCollection.Limit(1))))
          .toOption
          .getOrElse[Vector[SourceCollection.Item]](fail("search failed"))
        assertEquals(found.map(_.id), Vector(id))
        assertEquals(collection.item(id), Right(found.headOption))
        assertEquals(found.head.metadata.title, Some(SourceFetcher.Work.Title("O'Brien's atlas")))
        assertEquals(found.head.metadata.authors, Vector(SourceFetcher.Work.Author("Ada Writer")))
        assertEquals(found.head.metadata.publisher, Some(SourceCollection.Value("Crafted Press")))
        assertEquals(
          found.head.metadata.identifiers.get(SourceCollection.Name("local")),
          Some(SourceCollection.Value("fixture:1"))
        )
        assertEquals(collection.original(id, None).map(_.extension), Right(SourceFetcher.File.Extension("pdf")))
        assertEquals(
          collection.original(id, Some(SourceFetcher.File.Extension("epub"))).map(_.extension),
          Right(SourceFetcher.File.Extension("epub"))
        )
        assertEquals(
          collection.original(id, Some(SourceFetcher.File.Extension("mobi"))).map(_.extension),
          Right(SourceFetcher.File.Extension("pdf"))
        )
        assertEquals(collection.cover(id).map(_.map(_.extension)), Right(Some(SourceFetcher.File.Extension("jpg"))))
        assertEquals(collection.item(SourceCollection.Id("999")), Right(None))
        assertEquals(collection.item(SourceCollection.Id("1 OR 1=1")), Right(None))
        assertEquals(collection.cover(SourceCollection.Id("2")), Right(None))
        assertEquals(
          collection.original(SourceCollection.Id("2"), None).left.map(_.head.outcome),
          Left(Outcome.NotFound)
        )
        assertEquals(harness.requests, Vector.empty)
      },
      Right(())
    )
    assert(library.called.forall(_._1 == Tool("calibredb")))

  test("busy and malformed machine replies fall back to real read-only sqlite with quoted search and numeric ids"):
    Vector("busy", "malformed").foreach { mode =>
      val library = fixture()
      library.mark(Files.Path.of(mode))
      assertEquals(
        library.run() { (_, collection) =>
          assertEquals(
            collection
              .search(SourceCollection.Query(Some(SourceCollection.Text("O'Brien")), Some(SourceCollection.Limit(1))))
              .map(_.map(_.id)),
            Right(Vector(id))
          )
          assertEquals(
            collection.search(SourceCollection.Query(Some(SourceCollection.Text("' OR 1=1 --")), None)).map(_.size),
            Right(0)
          )
          assertEquals(
            collection.item(id).map(_.map(_.metadata.tags)),
            Right(Some(Vector(SourceCollection.Value("maps"))))
          )
          assertEquals(collection.item(SourceCollection.Id("999")), Right(None))
          assertEquals(
            collection
              .original(id, None)
              .map(file => Text.utf8(file.bytes.plain)),
            Right("%PDF-1.5\ncrafted atlas")
          )
          assertEquals(collection.cover(id).map(_.isDefined), Right(true))
        },
        Right(())
      )
      val sqlite = library.called.filter(_._1 == Tool("sqlite3"))
      assert(sqlite.nonEmpty)
      assert(sqlite.forall(_._2.take(2) == Vector(Argument("-readonly"), Argument("-json"))))
    }

  test("write-back adds and replaces bytes, updates conservatively and sets declared fields"):
    val library = fixture()
    assertEquals(
      library.run(write = true) { (_, collection) =>
        assertEquals(collection.options.map(_.capabilities), Right(SourceCollection.Capability.values.toSet))
        val added = collection.add(metadata, file()).fold(problems => fail(problems.toString), identity)
        assertEquals(collection.original(added, None).map(_.bytes.plain.toVector), Right(Vector[Byte](1, 2, 3)))
        assertEquals(collection.item(added).map(_.flatMap(_.metadata.publisher)), Right(metadata.publisher))
        val changes = collection.update(id, metadata).fold(problems => fail(problems.toString), identity)
        assert(changes.exists(_.name == SourceCollection.Name("title")))
        assert(!changes.exists(_.name == SourceCollection.Name("publisher")))
        assert(!changes.exists(_.name == SourceCollection.Name("comments")))
        val updated = collection.item(id).toOption.flatten.getOrElse(fail("missing updated book"))
        assertEquals(updated.metadata.title, metadata.title)
        assertEquals(updated.metadata.authors, Vector(SourceFetcher.Work.Author("Ada Writer")))
        assertEquals(
          updated.metadata.identifiers(SourceCollection.Name("isbn")),
          SourceCollection.Value("9780000000000")
        )
        assertEquals(updated.metadata.identifiers(SourceCollection.Name("local")), SourceCollection.Value("fixture:1"))
        assertEquals(collection.update(id, metadata), Right(Vector.empty))
        assertEquals(
          collection.set(
            id,
            Vector(SourceCollection.Field(SourceCollection.Name("title"), SourceCollection.Value("Set explicitly")))
          ),
          Right(())
        )
        assertEquals(
          collection.item(id).map(_.flatMap(_.metadata.title)),
          Right(Some(SourceFetcher.Work.Title("Set explicitly")))
        )
        assertEquals(collection.replace(id, file(SourceFetcher.File.Extension("epub"))), Right(()))
        assertEquals(
          collection.original(id, Some(SourceFetcher.File.Extension("epub"))).map(_.bytes.plain.toVector),
          Right(Vector[Byte](1, 2, 3))
        )
      },
      Right(())
    )
    assert(!library.entries.exists(_.plain.startsWith(".histmersion-")))
    assert(library.called.forall(_._1 == Tool("calibredb")))

  test("read-only and GUI-busy libraries refuse every write without sqlite write fallback"):
    Vector(false, true).foreach { busy =>
      val library = fixture()
      if busy then library.mark(Files.Path("busy"))
      assertEquals(
        library.run(write = busy) { (_, collection) =>
          val writes = Vector(
            collection.add(metadata, file()).left.map(_.head.outcome).map(_ => ()),
            collection.replace(id, file()).left.map(_.head.outcome),
            collection.update(id, metadata).left.map(_.head.outcome).map(_ => ()),
            collection
              .set(
                id,
                Vector(SourceCollection.Field(SourceCollection.Name("title"), SourceCollection.Value("Changed")))
              )
              .left
              .map(_.head.outcome)
          )
          assertEquals(writes, Vector.fill(4)(Left(Outcome.Refused)))
        },
        Right(())
      )
      assert(library.called.forall { entry =>
        entry._1 == Tool("calibredb") && entry._2.headOption.contains(Argument("list"))
      })
    }

  test("invalid ids, fields, empty metadata and unsupported write formats never write"):
    val library = fixture()
    assertEquals(
      library.run(write = true) { (_, collection) =>
        val empty = SourceCollection.Metadata(
          None,
          Vector.empty,
          published = None,
          publisher = None,
          description = None,
          tags = Vector.empty,
          identifiers = Map.empty
        )
        assertEquals(collection.add(empty, file()).left.map(_.head.outcome), Left(Outcome.Usage))
        assertEquals(collection.update(id, empty).left.map(_.head.outcome), Left(Outcome.Usage))
        assertEquals(
          collection.replace(SourceCollection.Id("1; DELETE"), file()).left.map(_.head.outcome),
          Left(Outcome.Usage)
        )
        assertEquals(collection.set(id, Vector.empty).left.map(_.head.outcome), Left(Outcome.Usage))
        assertEquals(
          collection
            .set(id, Vector(SourceCollection.Field(SourceCollection.Name("custom"), SourceCollection.Value("x"))))
            .left
            .map(_.head.outcome),
          Left(Outcome.Usage)
        )
        assertEquals(
          collection
            .set(
              id,
              Vector(SourceCollection.Field(SourceCollection.Name("authors"), SourceCollection.Value("unknown")))
            )
            .left
            .map(_.head.outcome),
          Left(Outcome.Usage)
        )
        assertEquals(
          collection.add(metadata, file(SourceFetcher.File.Extension("mobi"))).left.map(_.head.outcome),
          Left(Outcome.Usage)
        )
        assertEquals(
          collection.replace(SourceCollection.Id("999"), file()).left.map(_.head.outcome),
          Left(Outcome.NotFound)
        )
      },
      Right(())
    )
    assert(library.called.forall(_._2.headOption.contains(Argument("list"))))

  test("external, traversing and symlinked book paths are refused inside the granted root"):
    Vector("../outside", "/outside", "Ada Writer/linked").foreach { path =>
      val library = fixture()
      if path.endsWith("linked") then library.link()
      library.sql(s"UPDATE books SET path='$path' WHERE id=1")
      assertEquals(
        library.run() { (_, collection) =>
          assertEquals(collection.original(id, None).left.map(_.head.outcome), Left(Outcome.Usage))
          assertEquals(collection.cover(id).left.map(_.head.outcome), Left(Outcome.Usage))
        },
        Right(())
      )
    }

  test("missing library and unbounded tools fail without starting a process"):
    val library = fixture()
    assertEquals(
      library.run(write = false, launcher = Processes.launching(Map.empty)) { (_, collection) =>
        assertEquals(collection.search(query).left.map(_.head.outcome), Left(Outcome.Fault))
      },
      Right(())
    )
    assertEquals(library.called, Vector.empty)
    library.removeDatabase()
    assertEquals(
      library.run() { (_, collection) =>
        assertEquals(collection.reach.left.map(_.head.outcome), Left(Outcome.NotFound))
        assertEquals(collection.search(query).left.map(_.head.outcome), Left(Outcome.NotFound))
      },
      Right(())
    )
    assertEquals(library.called, Vector.empty)

  test("without an explicit library the plugin registers without opening one"):
    val site = PluginHarness.Site(
      Map.empty,
      CraftedLibrary.clock,
      Duration.ofSeconds(5L),
      getClass.getClassLoader,
      PluginHarness.Host.none,
      CopyLimit(1048576L)
    )
    assertEquals(
      PluginHarness.run(Plugin.Info.Id("calibre"), PluginHarness.Block(""), HttpMode.offline, site) { harness =>
        assertEquals(harness.status, PluginSet.Status.Registered)
        assert(harness.collection(Registry.Id("calibre")).isLeft)
      },
      Right(())
    )

  test(
    "the explicit library retains master's write-back default; relative roots, custom tools and invalid limits fail"
  ):
    val library = fixture()
    val site = PluginHarness.Site(
      Map.empty,
      CraftedLibrary.clock,
      Duration.ofSeconds(5L),
      getClass.getClassLoader,
      PluginHarness.Host.none,
      CopyLimit(1048576L)
    )
    val configured =
      PluginHarness.Block.lift.rewrapped(Settings.Text.of(s"library-path = \"${library.directory.plain}\""))
    assertEquals(
      PluginHarness.run(Plugin.Info.Id("calibre"), configured, HttpMode.offline, site) { harness =>
        assertEquals(
          harness.collection(Registry.Id("calibre")).flatMap(_.options).map(_.capabilities),
          Right(SourceCollection.Capability.values.toSet)
        )
      },
      Right(())
    )
    Vector(
      "library-path = relative",
      "library-path = \"~/Calibre Library\"",
      "calibredb = arbitrary",
      "search-limit = 0"
    ).foreach { text =>
      val block = PluginHarness.Block.lift.rewrapped(Settings.Text.of(text))
      assertEquals(
        PluginHarness.run(Plugin.Info.Id("calibre"), block, HttpMode.offline, site) { harness =>
          harness.status match
            case PluginSet.Status.Failed(_) => ()
            case status                     => fail(status.toString)
        },
        Right(())
      )
    }
