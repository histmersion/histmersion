package com.histmersion.domain.library.ingest

import com.histmersion.domain.library.stored.StoredIngest
import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.{Problem, Problems}
import com.histmersion.domain.library.{Citekey, LibraryState}
import com.histmersion.domain.library.sources.{
  Body,
  Deletion,
  PostgresSourceRepository,
  Samples,
  Source,
  SourceSeed,
  SourceService
}
import com.histmersion.kernel.Newtype
import com.histmersion.util.database.{Instance, TestDatabase}
import com.histmersion.util.database.Sql.written
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.identity.Ids
import com.histmersion.util.jobs.{Job, JobService}
import com.histmersion.util.jobs.verified.Stage
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.storage.{Content, Files, Key, Location}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Random
import java.util.concurrent.atomic.AtomicReference
import scala.collection.immutable.ArraySeq
import munit.FunSuite

final class IngestSuite extends FunSuite:
  private def writer: Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
  private def creator: Creator = Creator.Manual(Creator.Part.Unrecorded)
  private val key = Citekey("zqa_upload")
  private val other = Citekey("zqa_dup")
  private val sha = Source.Sha256("57627bf933ef3685822344008f05e3969969a0822398bc5952f54780eda8d972")
  private def upload: Upload = Upload(Upload.Name("paper.pdf"), Upload.Bytes.lift.carried(Bytes.of("a fixture")))
  private object Bytes extends Newtype[ArraySeq[Byte], Pure]:
    def of(text: String): T = carry(ArraySeq.unsafeWrapArray(Array.from(Content.utf8(text).toBytes)))

  private def withServices(postgres: Boolean, seed: Vector[Source])(
      use: (SourceService, JobService, Ingest.Queue.Items, Originals, Files, Files) => Unit
  ): Unit =
    val files = Files.inMemory(Location.IngestOriginals)
    val acquired = Files.inMemory(Location.Spool)
    val originals = StoredOriginals(originals = files, acquired = acquired)
    val site = Samples.site
    val library = LibraryState.empty.modify(_.sources).setTo(seed.map(source => source.citekey -> source).toMap)
    if postgres then
      TestDatabase.scratch("l1ingest") { settings =>
        TestDatabase.opened(settings, Instance.Holder("ingest-suite")) { database =>
          val _ = database.migrate().getOrElse(fail("no schema"))
          val by = StoredCreator.written(creator)
          val seeded = database.transactor.write(
            Right(
              SourceSeed.written(library) +
                sql"""INSERT INTO queue_items (id, list, text, status, actor, creator) VALUES
                (2, 'acquire', 'fixture open item', 'open', 'person', $by::jsonb),
                (3, 'acquire', 'fixture done item', 'done', 'person', $by::jsonb),
                (4, 'tasks', 'fixture task', 'open', 'person', $by::jsonb)""".update.written
            )
          )
          assert(seeded.isRight)
          use(
            SourceService(database.transactor, PostgresSourceRepository(), site, Source.Referrer.Registry.none),
            JobService.InMemory(AtomicReference(Map.empty[Id[Job], Job]), site.clock, Ids(site.clock, Random(17))),
            AcquisitionItems(database.transactor),
            originals,
            files,
            acquired
          )
        }
      }
    else
      val items = new Ingest.Queue.Items:
        def check(item: Ingest.Item): Either[Problems, Unit] =
          if item == Ingest.Item(2) then Right(())
          else if item == Ingest.Item(3) then
            Left(
              NonEmptyVector.one(
                Ingest.Problem.WrongItem(item, state = Ingest.State("done"), wanted = Ingest.State("open"))
              )
            )
          else if item == Ingest.Item(4) then
            Left(
              NonEmptyVector.one(
                Ingest.Problem.WrongItem(item, state = Ingest.State("tasks"), wanted = Ingest.State("acquire"))
              )
            )
          else Left(NonEmptyVector.one(Ingest.Problem.MissingItem(item)))
      use(
        SourceService.InMemory(AtomicReference(library), site),
        JobService.InMemory(AtomicReference(Map.empty[Id[Job], Job]), site.clock, Ids(site.clock, Random(17))),
        items,
        originals,
        files,
        acquired
      )

  private def deletions(postgres: Boolean, sources: SourceService, originals: Originals): Deletion.Service =
    if postgres then Deletion.Service(sources, originals) else Deletion.Service.InMemory(sources, originals)

  private def source: Source = Samples.bare.modify(_.citekey).setTo(key).modify(_.sha256).setTo(Some(sha))
  private def refused[A](result: Either[Problems, A]): Vector[Problem] =
    result.left.toOption.toVector.flatMap(_.toVector)

  Vector(false, true).foreach { postgres =>
    test(s"an upload stores bytes before returning a queued job and pending work; postgres=$postgres"):
      withServices(postgres, Vector.empty) { (sources, jobs, items, originals, files, _) =>
        val queue = Ingest.Queue(sources, originals, jobs, items, Upload.Size(100L), details = StoredIngest)
        val asked = Ingest(key, Ingest.Force.Safe, Some(Ingest.Item(2)))
        val job = queue.enqueue(asked, upload, creator)(using writer).getOrElse(fail("no job"))
        assert(Stage.same(one = job.stage, other = Stage.Queued))
        assertEquals(
          queue.context(job),
          Some(Ingest.Context(Citekey("zqa_upload"), sha, Some(Ingest.Item(2))))
        )
        assertEquals(jobs.find(job.id), Right(job))
        assertEquals(queue.pending(job.id).map(_.asked), Some(asked))
        assertEquals(files.list(Key.Root).map(_.size), Right(1))
        assert(originals.read(sha).exists(_.nonEmpty))
        assert(sources.get(key).isLeft)
      }

    test(s"a worker stores OCR, chunks and the hash, then re-OCR preserves enrichment; postgres=$postgres"):
      withServices(postgres, Vector.empty) { (sources, jobs, items, originals, _, _) =>
        val qualities = AtomicReference(Vector.empty[Converter.Quality])
        val converter = new Converter:
          def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
            val _ = qualities.updateAndGet(_ :+ quality)
            Right(
              Converter.Document(
                Body.Text("# Reading\n\nRead from a synthetic document."),
                Converter.Pages(2),
                Converter.Images(0)
              )
            )
        val worker =
          Worker(
            Ingest.Queue(sources, originals, jobs, items, Upload.Size(100L), details = StoredIngest),
            sources,
            originals,
            jobs,
            converter
          )
        val first = worker
          .enqueue(Ingest(key, Ingest.Force.Safe, None), upload, creator)(using writer)
          .getOrElse(fail("no upload"))
        val done = worker.process(first.id)(using writer).getOrElse(fail("no completed job"))
        assert(Stage.same(one = done.stage, other = Stage.Done))
        assertEquals(done.progress, Some(Job.Progress("2 page(s)")))
        assertEquals(done.detail, first.detail)
        assertEquals(worker.pending(first.id), None)
        assertEquals(sources.get(key).map(_.sha256), Right(Some(sha)))
        assert(sources.body(key).exists(_.chunks.nonEmpty))
        val second = worker.reocr(key, Converter.Quality.High, creator)(using writer).getOrElse(fail("no reocr"))
        val _ = worker.process(second.id)(using writer).getOrElse(fail("no completed reocr"))
        assertEquals(second.kind, Job.Kind("reocr"))
        assertEquals(qualities.get(), Vector(Converter.Quality.Fast, Converter.Quality.High))
        assert(worker.process(second.id)(using writer).isLeft)
      }

    test(s"a failed converter leaves the source untouched and records a failed job; postgres=$postgres"):
      withServices(postgres, Vector(source)) { (sources, jobs, items, originals, _, _) =>
        val converter = new Converter:
          def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
            Left(NonEmptyVector.one(Converter.Problem.Refused))
        val worker =
          Worker(
            Ingest.Queue(sources, originals, jobs, items, Upload.Size(100L), details = StoredIngest),
            sources,
            originals,
            jobs,
            converter
          )
        val job = worker
          .enqueue(Ingest(key, Ingest.Force.Safe, None), upload, creator)(using writer)
          .getOrElse(fail("no upload"))
        val done = worker.process(job.id)(using writer).getOrElse(fail("no failed job"))
        assert(Stage.same(one = done.stage, other = Stage.Failed))
        assert(done.progress.nonEmpty)
        assertEquals(done.problems.map(_.toVector.map(_.group)), Some(Vector(Job.Entry.Group("Converter"))))
        assertEquals(done.problems.map(_.toVector.map(_.`case`)), Some(Vector(Job.Entry.Case("Refused"))))
        assertEquals(jobs.find(done.id).map(_.problems), Right(done.problems))
        assertEquals(sources.get(key), Right(source))
      }

    test(s"cancelling while the converter runs prevents the source write; postgres=$postgres"):
      withServices(postgres, Vector.empty) { (sources, jobs, items, originals, _, _) =>
        val jobId = AtomicReference(Option.empty[Id[Job]])
        val converter = new Converter:
          def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
            val id = jobId.get().getOrElse(fail("no job id"))
            val _ = jobs.transition(id, expected = Stage.Running, to = Stage.Cancelled).getOrElse(fail("not cancelled"))
            Right(Converter.Document(Body.Text("Must not be written."), Converter.Pages(1), Converter.Images(0)))
        val worker =
          Worker(
            Ingest.Queue(sources, originals, jobs, items, Upload.Size(100L), details = StoredIngest),
            sources,
            originals,
            jobs,
            converter
          )
        val job = worker
          .enqueue(Ingest(key, Ingest.Force.Safe, None), upload, creator)(using writer)
          .getOrElse(fail("no upload"))
        jobId.set(Some(job.id))
        assert(worker.process(job.id)(using writer).isLeft)
        assert(jobs.find(job.id).exists(job => Stage.same(one = job.stage, other = Stage.Cancelled)))
        assert(sources.get(key).isLeft)
      }

    test(s"a holder refuses a different citekey unless forced and accepts its own bytes; postgres=$postgres"):
      withServices(postgres, Vector(source)) { (sources, jobs, items, originals, files, _) =>
        val queue = Ingest.Queue(sources, originals, jobs, items, Upload.Size(100L), details = StoredIngest)
        assertEquals(
          refused(queue.enqueue(Ingest(other, Ingest.Force.Safe, None), upload, creator)(using writer)),
          Vector[Problem](Ingest.Problem.Duplicate(sha, key))
        )
        assertEquals(files.list(Key.Root), Right(Vector.empty))
        assert(queue.enqueue(Ingest(key, Ingest.Force.Safe, None), upload, creator)(using writer).isRight)
        assert(queue.enqueue(Ingest(other, Ingest.Force.Replace, None), upload, creator)(using writer).isRight)
        assertEquals(files.list(Key.Root).map(_.size), Right(1))
      }

    test(s"invalid items and upload limits refuse before storing or recording a job; postgres=$postgres"):
      withServices(postgres, Vector.empty) { (sources, jobs, items, originals, files, _) =>
        val queue = Ingest.Queue(sources, originals, jobs, items, Upload.Size(100L), details = StoredIngest)
        Vector(Ingest.Item(3), Ingest.Item(4), Ingest.Item(99999)).foreach { item =>
          assert(queue.enqueue(Ingest(key, Ingest.Force.Safe, Some(item)), upload, creator)(using writer).isLeft)
        }
        val empty = Upload(Upload.Name("empty.pdf"), Upload.Bytes.lift.carried(Bytes.of("")))
        assertEquals(
          refused(queue.enqueue(Ingest(key, Ingest.Force.Safe, None), empty, creator)(using writer)),
          Vector[Problem](Ingest.Problem.Empty)
        )
        val limited = Ingest.Queue(sources, originals, jobs, items, Upload.Size(2L), details = StoredIngest)
        assertEquals(
          refused(limited.enqueue(Ingest(key, Ingest.Force.Safe, None), upload, creator)(using writer)),
          Vector[Problem](Ingest.Problem.TooLarge(size = Upload.Size(9L), limit = Upload.Size(2L)))
        )
        assertEquals(files.list(Key.Root), Right(Vector.empty))
        assertEquals(jobs.counts, Right(Job.Counts.none))
      }

    test(s"rename keeps hash files and deletion cleans current and former spool keys after commit; postgres=$postgres"):
      withServices(postgres, Vector(source)) { (sources, _, _, originals, files, acquired) =>
        val stored = originals.store(upload, sha).getOrElse(fail("no original"))
        assertEquals(acquired.write(Key("zqa_upload/paper.pdf"), Content.utf8("fetched")), Right(()))
        assert(sources.rename(citekey = key, to = other, creator = creator)(using writer).isRight)
        assert(files.exists(stored.key))
        assertEquals(sources.get(key).map(_.sha256), Right(Some(sha)))
        val dry = deletions(postgres, sources, originals)
          .delete(key, Deletion.Mode.DryRun, creator)(using writer)
          .getOrElse(fail("no dry run"))
        assertEquals(dry.files.map(_.key), Vector(stored.key, Key("zqa_upload/paper.pdf"), Key("zqa_upload")))
        assert(files.exists(stored.key))
        val done = deletions(postgres, sources, originals)
          .delete(key, Deletion.Mode.Apply, creator)(using writer)
          .getOrElse(fail("no deletion"))
        assertEquals(done.files.map(_.key), dry.files.map(_.key))
        assertEquals(done.filesFailed, Vector.empty)
        assert(sources.get(other).isLeft)
        assert(!files.exists(stored.key))
        assert(!acquired.exists(Key("zqa_upload")))
      }

    test(s"a changed preflight refuses deletion before removing its source or files; postgres=$postgres"):
      withServices(postgres, Vector(source)) { (sources, _, _, originals, files, _) =>
        val stored = originals.store(upload, sha).getOrElse(fail("no original"))
        val stale = Deletion.Expected(source.modify(_.sha256).setTo(None), Set.empty)
        assert(sources.delete(key, Deletion.Mode.Apply, creator, Some(stale))(using writer).isLeft)
        assert(sources.get(key).isRight)
        assert(files.exists(stored.key))
      }

    test(s"shared originals survive one source and are removed with the last; postgres=$postgres"):
      val shared = Samples.tell.modify(_.citekey).setTo(other).modify(_.sha256).setTo(Some(sha))
      withServices(postgres, Vector(source, shared)) { (sources, _, _, originals, files, acquired) =>
        val stored = originals.store(upload, sha).getOrElse(fail("no original"))
        assertEquals(
          deletions(postgres, sources, originals).delete(key, Deletion.Mode.Apply, creator)(using writer).map(_.files),
          Right(Vector.empty)
        )
        assert(files.exists(stored.key))
        assertEquals(acquired.write(Key("zqa_dup/nested/keep"), Content.utf8("other")), Right(()))
        val done = deletions(postgres, sources, originals)
          .delete(other, Deletion.Mode.Apply, creator)(using writer)
          .getOrElse(fail("no deletion"))
        assertEquals(done.filesFailed.map(_.file.key), Vector(Key("zqa_dup")))
        assert(sources.get(other).isLeft)
        assert(!files.exists(stored.key))
        assert(acquired.exists(Key("zqa_dup/nested/keep")))
      }
  }
