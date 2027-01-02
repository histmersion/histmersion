package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.ingest.PostgresQueueItemRepository
import domain.library.ingest.QueueItemService
import domain.library.ingest.{AcquisitionItems, Converter, Ingest, Originals, StoredOriginals, Upload, Worker}
import domain.library.sources.{Body, Source}
import domain.library.stored.StoredIngest
import kernel.Newtype
import kernel.boundary.db.NewtypeDb.given
import util.database.{Instance, TestDatabase}
import util.database.Sql.rows
import util.identity.Ids
import util.jobs.{JobService, PostgresJobRepository}
import util.jobs.verified.Stage
import util.storage.{Files, Location}

import com.augustnagro.magnum.sql
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.util.Random

import scala.collection.immutable.ArraySeq

final class StoredOcrSuite extends FunSuite:
  private object Bytes extends Newtype[ArraySeq[Byte], Pure]:
    def fixture: T =
      val stream = getClass.getClassLoader.getResourceAsStream("ingest/zq-upload.pdf")
      try carry(ArraySeq.unsafeWrapArray(stream.readAllBytes()))
      finally stream.close()

  test("OCR commits the original hash, raw body and chunks and retains terminal progress in Postgres"):
    TestDatabase.scratch("l1ocrstored") { settings =>
      TestDatabase.opened(settings, Instance.Holder("ocr-stored-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("no schema"))
        val originals = StoredOriginals(
          originals = Files.inMemory(Location.IngestOriginals),
          acquired = Files.inMemory(Location.Spool)
        )
        val sources = LibraryStores.stored(database)
        def jobs: JobService = JobService(
          database.transactor,
          PostgresJobRepository(),
          TestLibraryDefaults.clock,
          Ids(TestLibraryDefaults.clock, Random(17))
        )
        val converter = new Converter:
          def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
            assertEquals(original.bytes.size, Upload.Size(12327L))
            Right(
              Converter.Document(
                Body.Text("# First\n\nFirst reading.\n\n# Second\n\nSecond reading.\u0000"),
                Converter.Pages(2),
                Converter.Images(0)
              )
            )
        val queued =
          Ingest.Queue(
            sources,
            originals,
            jobs,
            AcquisitionItems(QueueItemService(database.transactor, PostgresQueueItemRepository())),
            Upload.Size(268435456L),
            details = StoredIngest
          )
        val worker = Worker(queued, sources, originals, jobs, converter)
        given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
        val job = worker
          .enqueue(
            Ingest(Citekey("zqa_upload"), Ingest.Force.Safe, None),
            Upload(Upload.Name("zq-upload.pdf"), Upload.Bytes.lift.carried(Bytes.fixture)),
            Creator.Manual(Creator.Part.Unrecorded)
          )
          .getOrElse(fail("no upload"))
        val done = worker.process(job.id).getOrElse(fail("no completed job"))
        assert(Stage.same(one = done.stage, other = Stage.Done))
        assertEquals(jobs.find(done.id), Right(done))
        assertEquals(done.progress.map(_.toString), Some("2 page(s)"))
        val key = Citekey("zqa_upload")
        val sha = Source.Sha256("ba3491d4b4046fe30b2af74c6b29e8ba62e88d22f6a8304104ec4c0ab53ffd87")
        assertEquals(
          database.transactor.read(
            sql"SELECT sha256 FROM sources WHERE citekey = $key".query[Option[Source.Sha256]].rows
          ),
          Right(Vector(Some(sha)))
        )
        assertEquals(
          database.transactor.read(
            sql"SELECT body FROM source_chunks WHERE citekey = $key ORDER BY ord".query[Body.Text].rows
          ),
          Right(Vector(Body.Text("First reading."), Body.Text("Second reading.")))
        )
        assertEquals(
          sources.scan(key),
          Right(Some(Body.Text("# First\n\nFirst reading.\n\n# Second\n\nSecond reading.")))
        )
      }
    }
