package com.histmersion.server

import com.histmersion.domain.library.stored.StoredIngest
import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.ingest.{
  AcquisitionItems,
  Converter,
  Ingest,
  Originals,
  StoredOriginals,
  Upload,
  Worker
}
import com.histmersion.domain.library.sources.{Body, Source}
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.{Instance, TestDatabase}
import com.histmersion.util.database.Sql.rows
import com.histmersion.util.identity.Ids
import com.histmersion.util.jobs.{JobService, PostgresJobRepository}
import com.histmersion.util.jobs.verified.Stage
import com.histmersion.util.storage.{Files, Location}
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Random
import scala.collection.immutable.ArraySeq
import munit.FunSuite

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
        val sources = LibraryOracleServer.stored(database)
        def jobs: JobService = JobService(
          database.transactor,
          PostgresJobRepository(),
          TestComposition.clock,
          Ids(TestComposition.clock, Random(17))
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
            AcquisitionItems(database.transactor),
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
