package com.histmersion.server

import com.histmersion.domain.library.stored.StoredIngest
import com.augustnagro.magnum.sql
import com.histmersion.config.library.OcrConfig
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.ingest.{AcquisitionItems, HttpConversion, Ingest, StoredOriginals, Upload, Worker}
import com.histmersion.domain.library.sources.{Body, Source}
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.{Instance, TestDatabase}
import com.histmersion.util.database.Sql.rows
import com.histmersion.util.http.{Client, Http, Url}
import com.histmersion.util.identity.Ids
import com.histmersion.util.jobs.{Job, JobService, PostgresJobRepository}
import com.histmersion.util.jobs.verified.Stage
import com.histmersion.util.process.{Argument, Processes, Run, Service, Tool}
import com.histmersion.util.ocr.ConverterSupervisor
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.runtime.Scope
import com.histmersion.util.storage.{Files, Key, Location, Root}
import io.github.iltotore.iron.constraint.any.Pure
import java.time.Duration
import java.util.Random
import munit.FunSuite
import org.ekrich.config.ConfigFactory
import scala.collection.immutable.ArraySeq
import scala.concurrent.duration.Duration as TestDuration
import scala.caps.SharedCapability

final class RealConverterDbSuite extends FunSuite:
  final private class Fixture(
      val supervisor: ConverterSupervisor,
      val converter: HttpConversion,
      val logs: Files
  ) extends SharedCapability
  private val fixture = ConfigFactory.parseResources("converter-fixture.conf").resolve()
  override def munitIgnore: Boolean = !fixture.getBoolean("enabled")
  override val munitTimeout = TestDuration(90, "s")

  private object Text extends Newtype[String, Pure]:
    def root(text: String): Root =
      val value: T = carry(text)
      Root.lift.carried(value)
    def url(text: String): Url =
      val value: T = carry(text)
      Url.lift.carried(value)
    def argument(text: String): Argument =
      val value: T = carry(text)
      Argument.lift.carried(value)

  private object Bytes extends Newtype[ArraySeq[Byte], Pure]:
    def pdf: Upload.Bytes =
      val stream = getClass.getClassLoader.getResourceAsStream("ingest/converter.pdf")
      val bytes: T = try carry(ArraySeq.unsafeWrapArray(stream.readAllBytes()))
      finally stream.close()
      Upload.Bytes.lift.carried(bytes)

  test("the real sidecar converts a fixture PDF through an asynchronous worker into Postgres"):
    TestDatabase.scratch("l1realconverter") { settings =>
      TestDatabase.opened(settings, Instance.Holder("real-converter-db-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("no schema"))
        val project: Files = Files
          .mount(Location.Converter, Text.root(fixture.getString("project-directory")))
          .fold(problems => fail(problems.toString), identity)
        assert(project.plain(Key("app.py")), "set HISTMERSION_TEST_CONVERTER_DIR to the converter project")
        val launch = Service.Launch(
          Tool.lift.carried(project.path(Key(".venv/bin/python"))),
          Vector(
            Argument("-m"),
            Argument("uvicorn"),
            Argument("app:app"),
            Argument("--host"),
            Argument("127.0.0.1"),
            Argument("--port"),
            Text.argument(fixture.getString("port"))
          ),
          Map(Service.Name("HF_HUB_OFFLINE") -> Service.Value("1")),
          Run.Grace(10000L),
          Run.Output(8192)
        )
        Http.open(
          Client(
            Client.Agent("converter-fixture"),
            Client.Seconds(1L),
            Client.Seconds(60L),
            Client.Streaming(Client.ChunkBytes(1024L), Client.HeadBytes(1024L))
          )
        ) {
          val config = OcrConfig
            .settings(ConfigFactory.parseString(LibraryOracleServer.bundled).resolve())
            .getOrElse(fail("no converter settings"))
          val converter =
            HttpConversion(
              summon[Http],
              config.converter.settings.at(Text.url(fixture.getString("url"))),
              Ids(TestComposition.clock, Random(19))
            )
          val logs = Files.inMemory(Location.Logs)
          val supervisor = ConverterSupervisor(
            Processes.launching(Map.empty),
            launch,
            logs = logs,
            new ConverterSupervisor.Probe:
              def health: Either[Problems, Unit] = converter.health
            ,
            new ConverterSupervisor.Reporter:
              def record(event: ConverterSupervisor.Event): Unit = ()
            ,
            Duration.ofMillis(100),
            working = project
          )
          val running = Fixture(supervisor, converter, logs)
          Scope.supervisedWith(running) {
            running.supervisor.start()
            var attempts = 0
            while running.converter.health.isLeft && attempts < 600 do
              attempts += 1
              Scope.sleep(Duration.ofMillis(50L))
            assert(running.converter.health.isRight, running.logs.read(Key("converter.log")).map(_.text).toString)
            val originals = StoredOriginals(
              originals = Files.inMemory(Location.IngestOriginals),
              acquired = Files.inMemory(Location.Spool)
            )
            val sources = LibraryOracleServer.stored(database)
            val jobs = JobService(
              database.transactor,
              PostgresJobRepository(),
              TestComposition.clock,
              Ids(TestComposition.clock, Random(17))
            )
            val worker = Worker(
              Ingest
                .Queue(
                  sources,
                  originals,
                  jobs,
                  AcquisitionItems(database.transactor),
                  Upload.Size(268435456L),
                  details = StoredIngest
                ),
              sources,
              originals,
              jobs,
              running.converter
            )
            Scope.supervisedWith(worker) {
              assertEquals(worker.recover(), Right(Job.Count(0)))
              val _ = Scope.fork(worker.run())
              given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
              val job = worker
                .enqueue(
                  Ingest(Citekey("zqa_realocr"), Ingest.Force.Safe, None),
                  Upload(Upload.Name("fixture.pdf"), Bytes.pdf),
                  Creator.Manual(Creator.Part.Unrecorded)
                )
                .getOrElse(fail("no upload"))
              var finished = jobs.find(job.id).getOrElse(fail("no job"))
              var polls = 0
              while !Stage.isTerminal(finished.stage) && polls < 1200 do
                polls += 1
                Scope.sleep(Duration.ofMillis(50L))
                finished = jobs.find(job.id).getOrElse(fail("no polled job"))
              assert(
                Stage.same(one = finished.stage, other = Stage.Done),
                finished.toString
              )
              assertEquals(finished.problems, None)
              assertEquals(finished.progress, Some(Job.Progress("2 page(s)")))
              val key = Citekey("zqa_realocr")
              val body = sources.scan(key).toOption.flatten.getOrElse(fail("no OCR body"))
              assert(body.toString.contains("Tin roads"), body.toString)
              val stored = database.transactor.read(
                sql"SELECT sha256 FROM sources WHERE citekey = $key"
                  .query[Option[Source.Sha256]]
                  .rows
              )
              assertEquals(
                stored,
                Right(
                  Vector(Some(Source.Sha256("4fdac6d56ca210496dd1375e589dcbc56d7bcede27936765aff7c39d5eaade57")))
                )
              )
              val chunks = database.transactor
                .read(
                  sql"SELECT heading, body FROM source_chunks WHERE citekey = $key ORDER BY ord"
                    .query[(Option[Body.Heading], Body.Text)]
                    .rows
                )
                .getOrElse(fail("no chunks"))
              assertEquals(
                chunks,
                Vector(
                  (
                    Some(Body.Heading("Tin roads")),
                    Body.Text("A synthetic reading about tin roads and local trade.")
                  ),
                  (
                    Some(Body.Heading("Second reading")),
                    Body.Text("Another synthetic paragraph for the converter database fixture.")
                  )
                )
              )
            }
          }
          assert(converter.health.isLeft, "the supervised converter must stop with its scope")
        }
      }
    }
