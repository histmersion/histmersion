package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.{Principal, User}
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.ingest.PostgresQueueItemRepository
import domain.library.ingest.QueueItemService
import domain.library.ingest.{AcquisitionItems, Converter, Ingest, Originals, StoredOriginals, Upload, Worker}
import domain.library.sources.{Body, PostgresSourceRepository, Samples, Source, SourceService}
import domain.library.stored.StoredIngest
import kernel.Newtype
import kernel.boundary.db.NewtypeDb.given
import operations.grant.{Authorizer, Grant}
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.rows
import util.identity.Ids
import util.jobs.{Job, JobService, PostgresJobRepository}
import util.nonempty.NonEmptyVector
import util.runtime.Scope
import util.storage.{Files, Key, Location}

import com.augustnagro.magnum.sql
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.util.{Random, UUID}
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicReference

import scala.collection.immutable.ArraySeq

final class StoredIngestSuite extends FunSuite:
  private def writer: Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
  private def stored(database: Database): SourceService =
    SourceService(database.transactor, PostgresSourceRepository(), Samples.site, Source.Referrer.Registry.none)
  private object Bytes extends Newtype[ArraySeq[Byte], Pure]:
    def fixture: T =
      val stream = getClass.getClassLoader.getResourceAsStream("ingest/zq-upload.pdf")
      try carry(ArraySeq.unsafeWrapArray(stream.readAllBytes()))
      finally stream.close()

  test("prepared job publication rolls back with its owner transaction and a fresh worker restores committed work"):
    TestDatabase.scratch("s9preparedingest") { settings =>
      TestDatabase.opened(settings, Instance.Holder("s9-prepared-ingest")) { database =>
        val _ = database.migrate().getOrElse(fail("no schema"))
        val originals = StoredOriginals(
          originals = Files.inMemory(Location.IngestOriginals),
          acquired = Files.inMemory(Location.Spool)
        )
        val sources = stored(database)
        val jobs = JobService(
          database.transactor,
          PostgresJobRepository(),
          TestLibraryDefaults.clock,
          Ids(TestLibraryDefaults.clock, Random(19))
        )
        def queue: Ingest.Queue = Ingest.Queue(
          sources,
          originals,
          jobs,
          AcquisitionItems(QueueItemService(database.transactor, PostgresQueueItemRepository())),
          Upload.Size(268435456L),
          StoredIngest
        )
        val first = queue
        val principal = Principal.Person(Id.of[User](UUID.fromString("00000000-0000-7000-8000-000000000001")))
        val grant = Granted.LibraryWrite(principal)
        val by = Creator.Manual(Creator.Part.Unrecorded)
        val key = Citekey("zqs_prepared")
        val prepared = first
          .prepare(
            Ingest(key, Ingest.Force.Safe, None),
            Upload(Upload.Name("fixture.pdf"), Upload.Bytes.lift.carried(Bytes.fixture)),
            by
          )(using grant)
          .getOrElse(fail("no preparation"))
        assertEquals(jobs.counts, Right(Job.Counts.none))
        val discarded = AtomicReference(Option.empty[Job])
        val refused = database.transactor.atomically {
          first.publisher.publish(prepared)(using grant).flatMap { job =>
            discarded.set(Some(job))
            Left(NonEmptyVector.one(Converter.Problem.Refused))
          }
        }
        assert(refused.isLeft)
        assert(discarded.get().exists(job => jobs.find(job.id).isLeft))
        assertEquals(jobs.counts, Right(Job.Counts.none))
        val committed =
          database.transactor
            .atomically(first.publisher.publish(prepared)(using grant))
            .getOrElse(fail("no committed job"))
        assertEquals(first.pending(committed.id), None)
        assert(originals.read(prepared.pending.original.sha256).exists(_.nonEmpty))
        val converted = CountDownLatch(1)
        val callers = AtomicReference(Vector.empty[Principal])
        val authorizer = Authorizer(new Authorizer.Policy:
          def permits(principal: Principal): Set[Grant.Name] =
            val _ = callers.updateAndGet(_ :+ principal)
            Set(Grant.LibraryWrite.name))
        val authority = IngestAuthority(authorizer)
        val converter = new Converter:
          def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
            Right(Converter.Document(Body.Text("Recovered publication."), Converter.Pages(1), Converter.Images(0)))
        val enrichment = new Ingest.Enrichment:
          def stored(citekey: Citekey, creator: Creator)(using
              Granted.LibraryWrite
          ): Either[Problems, Option[Ingest.Note]] =
            converted.countDown()
            Right(None)
        val fresh = Worker(queue, sources, originals, jobs, converter)
        assertEquals(fresh.recover(authority), Right(Job.Count(0)))
        assertEquals(fresh.recover(authority), Right(Job.Count(0)))
        Scope.supervised {
          val _ = Scope.fork(fresh.run(Ingest.Pictures.none, enrichment, authority))
          assert(converted.await(10L, TimeUnit.SECONDS), "the recovered child never converted")
          assertEquals(sources.scan(key), Right(Some(Body.Text("Recovered publication."))))
          assertEquals(sources.get(key).map(_.creator), Right(by))
          assertEquals(callers.get(), Vector(principal))
        }
      }
    }

  test("the real source and jobs stores record an upload before OCR and a fresh jobs service reads it"):
    TestDatabase.scratch("l1ingeststored") { settings =>
      TestDatabase.opened(settings, Instance.Holder("ingest-stored-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("no schema"))
        val originals = StoredOriginals(
          originals = Files.inMemory(Location.IngestOriginals),
          acquired = Files.inMemory(Location.Spool)
        )
        val sources = stored(database)
        def jobs: JobService = JobService(
          database.transactor,
          PostgresJobRepository(),
          TestLibraryDefaults.clock,
          Ids(TestLibraryDefaults.clock, Random(17))
        )
        val queue =
          Ingest.Queue(
            sources,
            originals,
            jobs,
            AcquisitionItems(QueueItemService(database.transactor, PostgresQueueItemRepository())),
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
                None,
                Some(
                  Ingest.Resume(
                    Key("ba3491d4b4046fe30b2af74c6b29e8ba62e88d22f6a8304104ec4c0ab53ffd87.pdf"),
                    Ingest.Force.Safe,
                    Converter.Quality.Fast,
                    Principal.Local
                  )
                )
              )
            )
          )
        )
        val sha = Source.Sha256("ba3491d4b4046fe30b2af74c6b29e8ba62e88d22f6a8304104ec4c0ab53ffd87")
        assertEquals(originals.read(sha).map(_.map(_.bytes.size)), Right(Some(Upload.Size(12327L))))
        assert(sources.get(key).isLeft)
      }
    }
