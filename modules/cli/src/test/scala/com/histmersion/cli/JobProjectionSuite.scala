package com.histmersion
package cli

import api.data.exchange.MergeOperations
import api.data.maintenance.MaintenanceOperations
import api.jobs.JobsOperations
import api.kernel.operation.Command
import cli.kernel.{Exit, FileProjection, Invocation, JobProjection, TransferProjection, Transport}

import munit.FunSuite

import scala.collection.mutable.ArrayBuffer

final class JobProjectionSuite extends FunSuite:
  private def submitted: Command = MaintenanceOperations.command(MaintenanceOperations.Vacuum)
  private def listing: Command.Listing = Command.Listing(Vector(submitted, JobsOperations.command(JobsOperations.Show)))
  private def status(id: String, state: String): Transport.Answer =
    Transport.Answer(200, s"""{"id":"$id","status":"$state"}""")

  final private class Exchange(replies: Vector[Either[FileProjection.Failure, Transport.Answer]], deadline: Boolean)
      extends TransferProjection.Exchange:
    val sent: ArrayBuffer[Invocation] = ArrayBuffer.empty
    val pauses: ArrayBuffer[Int] = ArrayBuffer.empty
    def expired: Boolean = deadline
    def attempts: Int = 3
    def pause(failures: Int): Unit =
      pauses += failures
      ()
    def send(invocation: Invocation): Either[FileProjection.Failure, Transport.Answer] =
      sent += invocation
      replies.lift(sent.size - 1).getOrElse(fail("unexpected repeated submission or poll"))
    def download(invocation: Invocation, path: String): Either[FileProjection.Failure, Unit] =
      val _ = invocation
      fail(s"a job must not download $path")
    def render(invocation: Invocation, answer: Transport.Answer): Exit =
      val _ = (invocation, answer)
      Exit.Done

  private def run(exchange: Exchange): Either[FileProjection.Failure, Exit] =
    val job = submitted.projection.flatMap(_.job).getOrElse(fail("no job descriptor"))
    JobProjection(exchange).run(
      Invocation(submitted, Vector.empty, Vector.empty, None),
      listing,
      job,
      JobProjection.Wait.Follow
    )

  test("transient status errors retry the same job without resubmitting"):
    val exchange = Exchange(
      Vector(
        Right(status(id = "one", state = "queued")),
        Left(FileProjection.Failure("offline", Exit.Unreachable)),
        Right(status(id = "one", state = "running")),
        Right(status(id = "one", state = "done"))
      ),
      deadline = false
    )
    assertEquals(run(exchange), Right(Exit.Done))
    assertEquals(exchange.sent.count(_.command.method == Command.Method.Post), 1)
    assertEquals(exchange.sent.drop(1).map(_.captures).toVector, Vector.fill(3)(Vector("one")))
    assertEquals(exchange.pauses.toVector, Vector(0, 1, 0))

  test("a deadline returns the inspectable job without another mutation"):
    val exchange = Exchange(Vector(Right(status(id = "one", state = "queued"))), deadline = true)
    val result = run(exchange).left.toOption.getOrElse(fail("expected deadline"))
    assertEquals(result.exit, Exit.Unknown)
    assert(result.sentence.contains("one"))
    assertEquals(exchange.sent.size, 1)

  test("a changed job identity refuses the follow"):
    val exchange = Exchange(
      Vector(Right(status(id = "one", state = "queued")), Right(status(id = "two", state = "done"))),
      deadline = false
    )
    assertEquals(run(exchange).left.toOption.map(_.exit), Some(Exit.Conflict))
    assertEquals(exchange.sent.count(_.command.method == Command.Method.Post), 1)

  test("a failed job reports its failure and never resubmits"):
    val exchange = Exchange(Vector(Right(status(id = "one", state = "failed"))), deadline = false)
    assertEquals(run(exchange).left.toOption.map(_.exit), Some(Exit.Unavailable))
    assertEquals(exchange.sent.size, 1)

  private def merge(exchange: Exchange, wait: JobProjection.Wait): Either[FileProjection.Failure, Exit] =
    val apply = MergeOperations.command(MergeOperations.Apply)
    val job = apply.projection.flatMap(_.job).getOrElse(fail("no merge apply job descriptor"))
    JobProjection(exchange).run(
      Invocation(apply, Vector.empty, Vector.empty, None),
      Command.Listing(Vector(apply, MergeOperations.command(MergeOperations.Applied))),
      job,
      wait
    )

  test("merge apply follows its dedicated status without resubmitting the apply"):
    val exchange = Exchange(
      Vector(
        Right(Transport.Answer(200, """{"job":"merge-one","state":"running"}""")),
        Right(Transport.Answer(200, """{"job":"merge-one","state":"done"}"""))
      ),
      deadline = false
    )
    assertEquals(merge(exchange, JobProjection.Wait.Follow), Right(Exit.Done))
    assertEquals(exchange.sent.count(_.command.method == Command.Method.Post), 1)
    assertEquals(exchange.sent.last.command.words, MergeOperations.words(MergeOperations.Applied))
    assertEquals(exchange.sent.last.captures, Vector("merge-one"))

  test("failed and interrupted merge applies return a failure with the recorded problems"):
    Vector("failed", "interrupted").foreach { state =>
      val exchange = Exchange(
        Vector(
          Right(
            Transport.Answer(
              200,
              s"""{"job":"merge-one","state":"$state","problems":[{"text":"the preimage changed"}]}"""
            )
          )
        ),
        deadline = false
      )
      val result = merge(exchange, JobProjection.Wait.Follow).left.toOption.getOrElse(fail("terminal refusal"))
      assertEquals(result.exit, Exit.Unavailable)
      assertEquals(result.sentence, "the preimage changed")
      assertEquals(exchange.sent.size, 1)
    }

  test("merge apply no-wait returns the admitted job without polling"):
    val exchange = Exchange(
      Vector(Right(Transport.Answer(200, """{"job":"merge-one","state":"running"}"""))),
      deadline = false
    )
    assertEquals(merge(exchange, JobProjection.Wait.Return), Right(Exit.Done))
    assertEquals(exchange.sent.size, 1)
