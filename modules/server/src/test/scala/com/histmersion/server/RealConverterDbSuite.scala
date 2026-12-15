package com.histmersion
package server

import api.media.pictures.Picture
import config.library.OcrConfig
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.ingest.PostgresQueueItemRepository
import domain.library.ingest.QueueItemService
import domain.library.ingest.{
  AcquisitionItems,
  ConversionService,
  HttpConversion,
  Ingest,
  StoredOriginals,
  Upload,
  Worker
}
import domain.library.sources.{Body, PostgresSourceFacts, PostgresSourceRepository, Source}
import domain.library.stored.StoredIngest
import domain.media.assets.{AssetRepo, AssetService, Bytes as ImageBytes, FigureHeader, Mime, Name, NewFigure}
import kernel.Newtype
import kernel.boundary.converter.Conversion
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.text.Show.shown
import util.database.{Instance, TestDatabase}
import util.database.Sql.rows
import util.http.{Client, Http, Url}
import util.identity.Ids
import util.jobs.{Job, JobService, PostgresJobRepository}
import util.jobs.verified.Stage
import util.ocr.ConverterSupervisor
import util.process.{Argument, Processes, Run, Service, Tool}
import util.runtime.{Live, Scope}
import util.storage.{Files, Key, Location, Root}

import com.augustnagro.magnum.sql
import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.ekrich.config.ConfigFactory
import sttp.client4.{asByteArrayAlways, basicRequest}
import sttp.model.Uri

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.util.Random
import javax.imageio.ImageIO

import scala.caps.SharedCapability
import scala.collection.immutable.ArraySeq
import scala.concurrent.duration.Duration as TestDuration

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
              Ids(TestComposition.clock, Random(19)),
              HttpConversion.Figures(Live.fixed(ImageBytes.Limit(1048576L)), FigureHeader)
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
            val image = BufferedImage(48, 24, BufferedImage.TYPE_INT_RGB)
            val encoded = ByteArrayOutputStream()
            assert(ImageIO.write(image, "png", encoded))
            val picture = NewFigure(
              Name("fixture.png"),
              Mime("image/png"),
              ImageBytes.from(encoded.toByteArray.toVector),
              None,
              None
            )
            val thumbnails = running.converter.thumbnails(Conversion.Pixels(16), Client.Seconds(60L))
            val thumbnail = thumbnails.thumbnail(picture).fold(problems => fail(problems.toString), identity)
            assertEquals(thumbnail.name, picture.name)
            assertEquals(thumbnail.mime, Mime("image/jpeg"))
            assertEquals(thumbnail.width, Some(NewFigure.Width(16)))
            assertEquals(thumbnail.height, Some(NewFigure.Height(8)))
            val measured = FigureHeader.file(thumbnail.name, thumbnail.bytes)
            assertEquals(measured.width, thumbnail.width)
            assertEquals(measured.height, thumbnail.height)
            assert(
              thumbnails
                .thumbnail(
                  NewFigure(Name("bad.png"), Mime("image/png"), ImageBytes.from(Vector[Byte](1, 2)), None, None)
                )
                .isLeft
            )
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
                  AcquisitionItems(QueueItemService(database.transactor, PostgresQueueItemRepository())),
                  Upload.Size(268435456L),
                  details = StoredIngest
                ),
              sources,
              originals,
              jobs,
              running.converter,
              publication = Some(
                ConversionService(
                  database.transactor,
                  sources,
                  AssetService(
                    database.transactor,
                    AssetRepo(),
                    PostgresSourceFacts(PostgresSourceRepository()),
                    AssetService.Site(
                      TestComposition.clock,
                      Ids(TestComposition.clock, Random(73)),
                      TestComposition.origin
                    )
                  )
                )
              )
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
            MediaOracleServer.served(database, thumbnails = Some(thumbnails)) { (client, port) =>
              val response = basicRequest
                .put(Uri.unsafeParse(s"http://127.0.0.1:$port/api/media/sources/zqa_realocr/cover?key=17"))
                .header("Content-Type", "image/jpeg")
                .body(ImageBytes.vector(picture.bytes).toArray)
                .send(client)
              assertEquals(response.code.code, 200)
              val cover = readFromString[Picture](response.body.merge)
              val path = cover.thumbUrl.map(_.shown).getOrElse(fail("no stored cover thumbnail URL"))
              val downloaded = basicRequest
                .get(Uri.unsafeParse(s"http://127.0.0.1:$port$path"))
                .response(asByteArrayAlways)
                .send(client)
              assertEquals(downloaded.code.code, 200)
              assertEquals(downloaded.header("Content-Type"), Some("image/jpeg"))
              val measured = FigureHeader.file(Name("cover.jpg"), ImageBytes.from(downloaded.body.toVector))
              assertEquals(measured.width, Some(NewFigure.Width(16)))
              assertEquals(measured.height, Some(NewFigure.Height(8)))
            }
          }
          assert(converter.health.isLeft, "the supervised converter must stop with its scope")
        }
      }
    }
