package com.histmersion

import kernel.boundary.cli.NewtypeCli.spelled

package cli {
  import api.kernel.time.Year
  import api.library.Citekey
  import api.library.collections.Collection
  import api.library.ingest.Ingest
  import api.library.sources.Source
  import cli.kernel.{Exit, FileAccess, Shell, Transport}
  import domain.kernel.entity.IdSource
  import plugin.api.{Plugin, Registry, SourceCollection, SourceFetcher, Text}
  import util.console.Console
  import util.plugins.{PluginSet, ProviderCalled}
  import util.plugins.guard.PluginLog
  import util.process.{ExitCode, Processes, Ran}
  import util.storage.{Content, Files, Key, Location, Root}

  import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
  import hearth.kindlings.optics.syntax.*
  import munit.FunSuite
  import org.ekrich.config.{Config, ConfigFactory, ConfigValueFactory}

  import java.lang.Boolean as JavaBoolean
  import java.time.{Clock, Instant, ZoneOffset}
  import java.util.concurrent.atomic.AtomicReference

  final class LocalCollectionSuite extends FunSuite:
    private val clock = Clock.fixed(Instant.parse("2026-12-12T12:00:00Z"), ZoneOffset.UTC)
    private val logs: PluginLog.Sink = (_, _) => ()
    private val key = Citekey("writer2020_atlas")
    private val name = Collection.Name("calibre")
    private val id = Registry.Id("calibre")
    private val exported = Collection.Export(
      key,
      Source.Title("A revised atlas"),
      Vector(Source.Author("Ada Writer")),
      Some(Year(2020L)),
      Some(Source.Doi("10.0000/revised")),
      Some(Collection.Text("9781111111111")),
      Some(Source.Venue("New Press")),
      Vector(Source.Topic("history")),
      Some(Source.Summary("A description")),
      None,
      Some(Source.CalibreId("1")),
      Some(Collection.Flag(literal = true))
    )
    private def copy: SourceFetcher.File = SourceFetcher.File(
      SourceFetcher.File.Source("fixture"),
      None,
      SourceFetcher.File.Bytes.of(Text.utf8Bytes("%PDF-1.5\nfixture")),
      SourceFetcher.File.Extension("pdf"),
      None
    )

    private class Corpus extends CollectionServer:
      val calls: AtomicReference[Vector[String]] = AtomicReference(Vector.empty)
      def receive(asked: Collection.Receive): Either[CollectionServer.Failure, Collection.Imported] =
        val _ = calls.updateAndGet(_ :+ "receive")
        Right(
          Collection.Imported(
            asked.citekey.getOrElse(key),
            asked.item.id,
            asked.item.metadata.title.getOrElse(Collection.Text("")),
            None,
            None,
            Vector.empty
          )
        )
      def audit(snapshot: Collection.Snapshot): Either[CollectionServer.Failure, Collection.Audit] =
        val _ = calls.updateAndGet(_ :+ "audit")
        assertEquals(snapshot.items.map(_.id), Vector(Collection.Id("1")))
        Right(Collection.Audit(Collection.Count(1L), Vector.empty))
      def upload(
          citekey: Citekey,
          file: SourceFetcher.File,
          item: Option[Ingest.Item]
      ): Either[CollectionServer.Failure, Ingest.Accepted] =
        val _ = calls.updateAndGet(_ :+ item.fold("upload")(value => s"upload:${value.toString}"))
        assertEquals(citekey, key)
        assertEquals(Text.utf8(file.bytes.plain), "%PDF-1.5\nfixture")
        Right(
          readFromString[Ingest.Accepted](
            """{"jobId":"0190a2b4-0000-7000-8000-000000000001","citekey":"writer2020_atlas","status":"queued","sha256":null}"""
          )
        )
      def records: Either[CollectionServer.Failure, Vector[Collection.Export]] =
        val _ = calls.updateAndGet(_ :+ "records")
        Right(Vector(exported))
      def metadata(citekey: Citekey): Either[CollectionServer.Failure, Collection.Export] =
        val _ = calls.updateAndGet(_ :+ "metadata")
        Right(exported)
      def gaps(limit: Option[Collection.Limit]): Either[CollectionServer.Failure, Collection.Export.Listed] =
        val _ = calls.updateAndGet(_ :+ "gaps")
        Right(
          Collection.Export.Listed(
            Collection.Count(2L),
            Vector(
              exported.modify(_.calibreId).setTo(None),
              exported
                .modify(_.citekey)
                .setTo(Citekey("writer2021_missing"))
                .modify(_.calibreId)
                .setTo(None)
                .modify(_.storedOriginal)
                .setTo(Some(Collection.Flag(literal = false)))
            )
          )
        )
      def original(citekey: Citekey): Either[CollectionServer.Failure, SourceFetcher.File] =
        val _ = calls.updateAndGet(_ :+ "original")
        Right(copy)
      def pushed(asked: Collection.CalibrePush): Either[CollectionServer.Failure, Collection.Recorded] =
        val _ = calls.updateAndGet(_ :+ s"pushed:${asked.calibreId.spelled}")
        Right(Collection.Recorded(asked.citekey, asked.calibreId, Collection.Flag(literal = true)))

    private def config(directory: Root, writable: Boolean, enabled: Boolean): Config =
      ConfigFactory
        .parseString("""histmersion.plugin-host {
        call-seconds = 30
        tools {
          calibredb { time = 20000, output = 16777216, grace = 250 }
          sqlite3 { time = 10000, output = 16777216, grace = 250 }
        }
      }""")
        .withValue("histmersion.plugins.calibre.library-path", ConfigValueFactory.fromAnyRef(directory.spelled))
        .withValue(
          "histmersion.plugins.calibre.write-back",
          ConfigValueFactory.fromAnyRef(JavaBoolean.valueOf(writable))
        )
        .withValue(
          "histmersion.plugins.calibre.enabled",
          ConfigValueFactory.fromAnyRef(JavaBoolean.valueOf(enabled))
        )

    private def library[A](use: Root => A): A =
      Files
        .temporary(Location.Scratch) {
          val files = summon[Files]
          assertEquals(files.write(Key("metadata.db"), Content.utf8("fixture")), Right(()))
          assertEquals(files.write(Key("book.pdf"), Content.utf8("%PDF-1.5\nfixture")), Right(()))
          use(files.path(Key.Root))
        }
        .fold(problems => fail(problems.toString), identity)

    private def host(
        root: Config,
        called: AtomicReference[Vector[Vector[String]]],
        journal: ProviderCalled.Journal = ProviderCalled.Journal.none
    ): CollectionProviders =
      val scripted = Processes.scripted { (_, arguments) =>
        val words = arguments.map(_.spelled)
        val _ = called.updateAndGet(_ :+ words)
        val output = if words.contains("list") then
          """[{"id":1,"title":"O'Brien's atlas","authors":"Ada Writer","pubdate":"2001-01-01","publisher":"Crafted Press","tags":["maps"],"identifiers":{"isbn":"9780000000000","local":"fixture:1"},"formats":["book.pdf"]}]"""
        else if words.contains("add") then "Added book ids: 2"
        else ""
        Right(Ran(ExitCode(0), Content.utf8(output)))
      }
      CollectionProviders
        .withLauncher(
          root,
          Map.empty,
          getClass.getClassLoader,
          clock,
          logs,
          journal,
          launcher = scripted,
          names = IdSource.counting(clock.instant())
        )
        .fold(error => fail(error.getMessage), identity)

    test("the CLI discovers the runtime Calibre provider and reads a temporary library through grants"):
      library { directory =>
        val called = AtomicReference(Vector.empty[Vector[String]])
        val journal = ProviderCalled.Journal.Kept()
        val providers = host(config(directory, writable = false, enabled = true), called, journal)
        assertEquals(providers.generation.status(Plugin.Info.Id("calibre")), Some(PluginSet.Status.Registered))
        assertEquals(providers.names, Vector(id))
        val collection = providers.collection(id).getOrElse(fail("no collection"))
        assertEquals(collection.reach, Right(()))
        assertEquals(
          collection.search(SourceCollection.Query(None, None)).map(_.map(_.id)),
          Right(Vector(SourceCollection.Id("1")))
        )
        assertEquals(
          collection.original(SourceCollection.Id("1"), None).map(file => Text.utf8(file.bytes.plain)),
          Right("%PDF-1.5\nfixture")
        )
        assert(journal.all.exists(_.operation.spelled == "collection.original"))
        assert(called.get().forall(_.contains(directory.spelled)))
      }

    test("disabled and unconfigured providers register no local collections"):
      library { directory =>
        val called = AtomicReference(Vector.empty[Vector[String]])
        assertEquals(host(config(directory, writable = false, enabled = false), called).names, Vector.empty)
        assertEquals(
          host(
            config(directory, writable = false, enabled = true).withoutPath("histmersion.plugins.calibre.library-path"),
            called
          ).names,
          Vector.empty
        )
        assertEquals(called.get(), Vector.empty)
      }

    test("local search uses the plugin and renders wire JSON without any server request"):
      library { directory =>
        val called = AtomicReference(Vector.empty[Vector[String]])
        val corpus = Corpus()
        val commands = CollectionCommands(host(config(directory, writable = false, enabled = true), called), corpus)
        val output = AtomicReference(Vector.empty[String])
        given Console = new Console:
          def line(text: String): Unit = { val _ = output.updateAndGet(_ :+ text) }
          def problem(text: String): Unit = fail(text)
        assert(CollectionCommands.local(Vector("library", "calibre", "search")))
        assert(!CollectionCommands.local(Vector("library", "search", "calibre")))
        assertEquals(
          commands.run(Shell.Options.of(Vector("--json", "library", "calibre", "search", "--q", "atlas"))),
          Exit.Done
        )
        assert(output.get().head.contains("O'Brien's atlas"))
        assertEquals(corpus.calls.get(), Vector.empty)
      }

    test("push exports source metadata and acknowledges the id only after the plugin adds its file"):
      library { directory =>
        val called = AtomicReference(Vector.empty[Vector[String]])
        val corpus = Corpus()
        val commands = CollectionCommands(host(config(directory, writable = true, enabled = true), called), corpus)
        assertEquals(commands.push(name, Collection.Push(key, None, None)).map(_.id), Right(Collection.Id("2")))
        assertEquals(corpus.calls.get(), Vector("metadata", "original", "pushed:2"))
        assert(called.get().exists(_.contains("add")))
        val files = Files.existing(Location.Scratch, directory).fold(problems => fail(problems.toString), identity)
        assert(files.list(Key.Root).exists(_.forall(key => !key.spelled.startsWith(".histmersion-"))))
      }

    test("read-only refusal never starts a write process or acknowledges an id"):
      library { directory =>
        val called = AtomicReference(Vector.empty[Vector[String]])
        val corpus = Corpus()
        val commands = CollectionCommands(host(config(directory, writable = false, enabled = true), called), corpus)
        assertEquals(commands.push(name, Collection.Push(key, None, None)).left.map(_.exit), Left(Exit.Refused))
        assert(
          !called
            .get()
            .exists(words => words.contains("add") || words.contains("add_format") || words.contains("set_metadata"))
        )
        assert(!corpus.calls.get().exists(_.startsWith("pushed:")))
      }

    test("updates and explicit fields use the guarded plugin implementation"):
      library { directory =>
        val called = AtomicReference(Vector.empty[Vector[String]])
        val corpus = Corpus()
        val commands = CollectionCommands(host(config(directory, writable = true, enabled = true), called), corpus)
        assert(commands.update(name, Collection.Update(key)).exists(_.changed.contains(Collection.Text("title"))))
        assertEquals(
          commands
            .set(
              name,
              Collection.SetFields(
                Collection.Id("1"),
                Vector(Collection.Field(Collection.Text("title"), Collection.Text("Set title")))
              )
            )
            .map(_.id),
          Right(Collection.Id("1"))
        )
        assert(called.get().exists(_.contains("set_metadata")))
        assert(!called.get().exists(_.contains("sqlite3")))
      }

    test("unlinked search filters corpus links before limiting and refuses a nonpositive limit"):
      library { directory =>
        val called = AtomicReference(Vector.empty[Vector[String]])
        val corpus = Corpus()
        val commands = CollectionCommands(host(config(directory, writable = false, enabled = true), called), corpus)
        assertEquals(commands.unlinked(name, None, Some(Collection.Limit(1))).map(_.total), Right(Collection.Count(0L)))
        assertEquals(corpus.calls.get(), Vector("records"))
        assertEquals(commands.unlinked(name, None, Some(Collection.Limit(0))).left.map(_.exit), Left(Exit.Usage))
      }

    test("sync previews never write and apply pushes only available originals"):
      library { directory =>
        val called = AtomicReference(Vector.empty[Vector[String]])
        val corpus = Corpus()
        val commands = CollectionCommands(host(config(directory, writable = true, enabled = true), called), corpus)
        val preview =
          commands.sync(name, Collection.Apply(None, None)).fold(failure => fail(failure.sentence), identity)
        assertEquals(preview.pushes, Vector.empty)
        assertEquals(preview.gaps.count, Collection.Count(1L))
        assertEquals(preview.gaps.uncounted, Collection.Count(1L))
        assertEquals(called.get(), Vector.empty)
        assertEquals(corpus.calls.get(), Vector("gaps"))
        val applied = commands
          .sync(name, Collection.Apply(Some(Collection.Flag(literal = true)), None))
          .fold(failure => fail(failure.sentence), identity)
        assertEquals(applied.pushes.map(_.citekey), Vector(key))
        assertEquals(applied.pushes.flatMap(_.id), Vector(Collection.Id("2")))
        assertEquals(corpus.calls.get(), Vector("gaps", "gaps", "metadata", "original", "pushed:2"))
      }

    test("missing tool bounds withhold execution in the actual launcher"):
      library { directory =>
        val providers = CollectionProviders
          .configured(
            config(directory, writable = false, enabled = true).withoutPath("histmersion.plugin-host.tools"),
            Map.empty,
            getClass.getClassLoader,
            clock,
            logs,
            IdSource.counting(clock.instant())
          )
          .fold(error => fail(error.getMessage), identity)
        val collection = providers.collection(id).getOrElse(fail("no collection"))
        assert(collection.search(SourceCollection.Query(None, None)).isLeft)
      }

    test("local import submits metadata before uploading through the ordinary ingest path"):
      library { directory =>
        val called = AtomicReference(Vector.empty[Vector[String]])
        val corpus = Corpus()
        val commands = CollectionCommands(host(config(directory, writable = false, enabled = true), called), corpus)
        val asked = Collection.Import(Collection.Id("1"), Some(key), None, None, None)
        val result = commands.imported(name, asked).fold(failure => fail(failure.sentence), identity)
        assert(result.job.isDefined)
        assertEquals(result.jobError, Vector.empty)
        assertEquals(corpus.calls.get(), Vector("receive", "upload"))
        val metadataOnly = commands
          .imported(name, asked.modify(_.convert).setTo(Some(Collection.Flag(literal = false))))
          .fold(failure => fail(failure.sentence), identity)
        assertEquals(metadataOnly.job, None)
        assertEquals(corpus.calls.get(), Vector("receive", "upload", "receive"))
      }

    test("a local import names the acquisition item its upload fulfils"):
      library { directory =>
        val called = AtomicReference(Vector.empty[Vector[String]])
        val corpus = Corpus()
        val commands = CollectionCommands(host(config(directory, writable = false, enabled = true), called), corpus)
        val asked = Collection.Import(Collection.Id("1"), Some(key), None, None, Some(Ingest.Item(12)))
        assert(commands.imported(name, asked).isRight)
        assertEquals(corpus.calls.get(), Vector("receive", "upload:12"))
      }

    test("push --file adds the local file's bytes instead of the stored original"):
      library { directory =>
        val called = AtomicReference(Vector.empty[Vector[String]])
        val corpus = Corpus()
        val local = new FileAccess:
          override def source[A](path: String)(work: FileAccess.Source^ => Either[String, A]): Either[String, A] =
            if path != "scans/atlas.pdf" then Left(s"cannot read: $path")
            else
              val chunks = AtomicReference(Vector(Vector[Byte](37, 80), Vector[Byte](68, 70)))
              work(new FileAccess.Source:
                def next(): Either[String, Option[Vector[Byte]]] =
                  Right(chunks.getAndUpdate(_.drop(1)).headOption))
          def prepare(directory: String): Either[String, Unit] = Left(directory)
          def read(path: String): Either[String, FileAccess.Note] = Left(path)
          def notes(directory: String, skip: Set[String]): Either[String, Vector[String]] = Left(directory)
          def write(directory: String, relative: String, text: String): Either[String, Unit] = Left(directory)
        val commands =
          CollectionCommands(host(config(directory, writable = true, enabled = true), called), corpus, local)
        val pushed = commands.push(name, Collection.Push(key, None, Some(Collection.Text("scans/atlas.pdf"))))
        assertEquals(pushed.map(_.id), Right(Collection.Id("2")))
        assertEquals(corpus.calls.get(), Vector("metadata", "pushed:2"))
        val missing = commands.push(name, Collection.Push(key, None, Some(Collection.Text("absent.pdf"))))
        assertEquals(missing.left.map(_.exit), Left(Exit.Usage))
      }

    test("the gaps reminder is one line and exit 1 while gaps remain, and silent when none do"):
      val some = Collection.Export.Listed(Collection.Count(2L), Vector(exported))
      assert(GapsReminder.line(some).exists(_.startsWith("2 source(s)")))
      assertEquals(GapsReminder.line(Collection.Export.Listed(Collection.Count(0L), Vector.empty)), None)
      assert(GapsReminder.selected(Vector("calibre", "gaps", "--quiet")))
      assert(GapsReminder.selected(Vector("library", "calibre", "gaps", "--quiet")))
      assert(GapsReminder.selected(Vector("library", "gaps", "calibre", "--quiet")))
      assert(!GapsReminder.selected(Vector("calibre", "gaps")))
      given Console = new Console:
        def line(text: String): Unit =
          val _ = text
        def problem(text: String): Unit =
          val _ = text
      val answering = (body: String) =>
        new Transport:
          def send(request: Transport.Request): Either[Transport.Unreachable, Transport.Answer] =
            Right(Transport.Answer(200, body))
      val reach = Shell.Reach(server = Some("http://127.0.0.1:1"), key = None)
      val quiet = Shell.Options.of(Vector("calibre", "gaps", "--quiet"))
      assertEquals(
        GapsReminder(answering("""{"count":0,"gaps":[]}"""), reach).run(quiet),
        Exit.Done
      )
      assertEquals(
        GapsReminder(answering("""{"count":3,"gaps":[]}"""), reach).run(quiet),
        Exit.Usage
      )

    test("a refused metadata import never reads or uploads its original"):
      library { directory =>
        val called = AtomicReference(Vector.empty[Vector[String]])
        val journal = ProviderCalled.Journal.Kept()
        val corpus = new Corpus:
          override def receive(asked: Collection.Receive): Either[CollectionServer.Failure, Collection.Imported] =
            Left(CollectionServer.Failure(Exit.Conflict, "citekey collision"))
        val commands =
          CollectionCommands(host(config(directory, writable = false, enabled = true), called, journal), corpus)
        assertEquals(
          commands.imported(name, Collection.Import(Collection.Id("1"), None, None, None, None)).left.map(_.exit),
          Left(Exit.Conflict)
        )
        assert(!journal.all.exists(_.operation.spelled == "collection.original"))
        assertEquals(corpus.calls.get(), Vector.empty)
      }

    test("batch previews use the plugin once and audits submit its metadata snapshot to the server"):
      library { directory =>
        val called = AtomicReference(Vector.empty[Vector[String]])
        val corpus = Corpus()
        val commands = CollectionCommands(host(config(directory, writable = true, enabled = true), called), corpus)
        val preview =
          commands.updateAll(name, Collection.Apply(None, None)).fold(failure => fail(failure.sentence), identity)
        assertEquals(preview.entries.map(_.state), Vector(Collection.Text("would-change")))
        assertEquals(called.get().count(_.contains("list")), 1)
        assert(!called.get().exists(_.contains("set_metadata")))
        assertEquals(commands.audit(name).map(_.checked), Right(Collection.Count(1L)))
        assertEquals(corpus.calls.get(), Vector("records", "audit"))
      }

    test("local inventories report capabilities and an inaccessible library's problems"):
      library { directory =>
        val called = AtomicReference(Vector.empty[Vector[String]])
        val commands = CollectionCommands(host(config(directory, writable = false, enabled = true), called), Corpus())
        val lines: AtomicReference[Vector[String]] = AtomicReference(Vector.empty)
        given Console = new Console:
          def line(text: String): Unit = { val _ = lines.updateAndGet(_ :+ text) }
          def problem(text: String): Unit = { val _ = lines.updateAndGet(_ :+ text) }
        assertEquals(commands.run(Shell.Options.of(Vector("--json", "library", "local", "list"))), Exit.Done)
        val inventory = readFromString[Collection.Listed](lines.get().head)
        assertEquals(inventory.entries.map(_.capabilities), Vector(Vector(Collection.Text("read"))))
        assertEquals(inventory.entries.map(_.reachable), Vector(Collection.Flag(literal = true)))
        assertEquals(commands.run(Shell.Options.of(Vector("library", "local", "list", "extra"))), Exit.Usage)
        val files = Files.existing(Location.Scratch, directory).fold(problems => fail(problems.toString), identity)
        assertEquals(files.delete(Key("metadata.db")), Right(()))
        val info = commands.info(name).fold(failure => fail(failure.sentence), identity)
        assertEquals(info.reachable, Collection.Flag(literal = false))
        assert(info.problems.nonEmpty)
      }

    test("canonical numeric links are filtered and shared batch entries never write"):
      library { directory =>
        val called = AtomicReference(Vector.empty[Vector[String]])
        val corpus = new Corpus:
          override def records: Either[CollectionServer.Failure, Vector[Collection.Export]] = Right(
            Vector(
              exported,
              exported
                .modify(_.citekey)
                .setTo(Citekey("writer2021_other"))
                .modify(_.calibreId)
                .setTo(Some(Source.CalibreId("01")))
            )
          )
        val commands = CollectionCommands(host(config(directory, writable = true, enabled = true), called), corpus)
        val batch = commands
          .updateAll(name, Collection.Apply(Some(Collection.Flag(literal = true)), None))
          .fold(failure => fail(failure.sentence), identity)
        assertEquals(batch.entries.map(_.state), Vector(Collection.Text("shared")))
        assertEquals(called.get(), Vector.empty)
        assertEquals(commands.unlinked(name, None, None).map(_.entries), Right(Vector.empty))
      }
}
