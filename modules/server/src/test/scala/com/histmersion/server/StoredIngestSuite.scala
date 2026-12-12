package com.histmersion.server

import com.histmersion.domain.library.stored.StoredIngest
import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.ingest.{AcquisitionItems, Ingest, StoredOriginals, Upload}
import com.histmersion.domain.library.sources.Source
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.{Instance, TestDatabase}
import com.histmersion.util.database.Sql.rows
import com.histmersion.util.identity.Ids
import com.histmersion.util.jobs.{Job, JobService, PostgresJobRepository}
import com.histmersion.util.storage.{Files, Location}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Random
import scala.collection.immutable.ArraySeq
import munit.FunSuite

final class StoredIngestSuite extends FunSuite:
  private def writer: Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
  private object Bytes extends Newtype[ArraySeq[Byte], Pure]:
    def fixture: T =
      val stream = getClass.getClassLoader.getResourceAsStream("ingest/zq-upload.pdf")
      try carry(ArraySeq.unsafeWrapArray(stream.readAllBytes()))
      finally stream.close()

  test("the real source and jobs stores record an upload before OCR and a fresh jobs service reads it"):
    TestDatabase.scratch("l1ingeststored") { settings =>
      TestDatabase.opened(settings, Instance.Holder("ingest-stored-suite")) { database =>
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
        val queue =
          Ingest.Queue(
            sources,
            originals,
            jobs,
            AcquisitionItems(database.transactor),
            Upload.Size(268435456L),
            details = StoredIngest
          )
        val key = Citekey("zqa_upload")
        val job = queue
          .enqueue(
            Ingest(key, Ingest.Force.Safe, None),
            Upload(Upload.Name("zq-upload.pdf"), Upload.Bytes.lift.carried(Bytes.fixture)),
            Creator.Manual(Creator.Part.Unrecorded)
          )(using writer)
          .getOrElse(fail("no job"))
        assertEquals(
          jobs.find(job.id).map(_.modify(_.detail).setTo(None)),
          Right(job.modify(_.detail).setTo(None))
        )
        assertEquals(
          database.transactor
            .read(
              sql"SELECT detail::text FROM jobs WHERE id = ${job.id}::text".query[Job.Detail].rows
            )
            .map(_.flatMap(detail => StoredIngest.read(detail))),
          Right(
            Vector(
              Ingest.Context(
                key,
                Source.Sha256("ba3491d4b4046fe30b2af74c6b29e8ba62e88d22f6a8304104ec4c0ab53ffd87"),
                None
              )
            )
          )
        )
        val sha = Source.Sha256("ba3491d4b4046fe30b2af74c6b29e8ba62e88d22f6a8304104ec4c0ab53ffd87")
        assertEquals(originals.read(sha).map(_.map(_.bytes.size)), Right(Some(Upload.Size(12327L))))
        assert(sources.get(key).isLeft)
      }
    }
