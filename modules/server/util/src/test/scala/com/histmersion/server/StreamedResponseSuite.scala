package com.histmersion
package server

import api.kernel.operation.{
  Catalogue,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Rationale,
  Requires,
  Surface,
  Surfaces
}
import api.kernel.problem.Problem as WireProblem
import domain.kernel.principal.Principal
import domain.kernel.problem.{Problem, Problems}
import operations.grant.{Authorizer, Grant}
import operations.registry.{Answers, Authentication, Handlers, Registry, Tool}
import util.nonempty.NonEmptyVector
import util.runtime.{Response, Scope}

import munit.FunSuite
import sttp.client4.{asByteArrayAlways, asInputStreamUnsafe, basicRequest, DefaultSyncBackend}
import sttp.model.{HttpVersion, Uri}
import sttp.tapir.model.ServerRequest
import sttp.tapir.server.netty.sync.NettySyncServer

import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicInteger

final class StreamedResponseSuite extends FunSuite:
  sealed private trait Download[I, O]
  private case object Archive extends Download[Unit, Unit] with Requires[Permission.SettingsRead]

  private def catalogue(size: Long): Catalogue[Download] = new Catalogue[Download]:
    def operations: Vector[Catalogue.Declared[Download, ?, ?]] = Vector(declare(Archive))
    def operation[I, O](declared: Download[I, O]): Operation[I, O] = declared match
      case Archive =>
        Operation(
          Operation.Id("download"),
          Operation.Summary("download an archive"),
          Surfaces.Only(NonEmptyVector.of(Surface.Rest, Surface.Cli), Rationale("binary downloads use HTTP")),
          Exchange.get(
            Input.empty.at("archive"),
            Output.empty.streamed(_ =>
              Output.Download(
                "application/octet-stream",
                "attachment; filename=\"archive.dump\"",
                Some(Output.Download.Bytes.of(size))
              )
            )
          )
        )

  private def served[A](producer: Response.Producer^, size: Long, allowed: Boolean = true)(
      work: (Uri, Registry) -> A
  ): A =
    val handlers = new Handlers[Download]:
      override def streamChunkSize: Response.ChunkSize = Response.ChunkSize(1024)
      def answer[I, O](operation: Download[I, O], input: I, principal: Principal): Either[Problems, O] =
        operation match
          case Archive =>
            if allowed then Right(()) else Left(NonEmptyVector.one(Response.Refused.Closed))
      override def stream[I, O](
          operation: Download[I, O],
          input: I,
          principal: Principal,
          response: Response^
      ): Either[Problems, Unit] =
        producer.produce(response)
    val registry = Registry(
      new Authentication:
        def principal(request: ServerRequest): Either[Problems, Principal] = Right(Principal.Local)
        def reached(request: ServerRequest): Either[Problems, Unit] = Right(())
      ,
      Authorizer(new Authorizer.Policy:
        def permits(principal: Principal): Set[Grant.Name] = Set(Grant.SettingsRead.name)),
      new Answers:
        def wire(problem: Problem): WireProblem =
          WireProblem(WireProblem.Group("stream"), WireProblem.Case("refused"), WireProblem.Text("stream refused"))
    )
    Scope.supervisedWith(handlers) {
      val endpoints = registry.rest(catalogue(size), handlers, Response.Transport.within(summon[Scope]))
      val binding = summon[Scope].lendingWith(handlers)(
        NettySyncServer()
          .host("127.0.0.1")
          .port(0)
          .addEndpoints(endpoints.toList)
          .start()
      )
      work(Uri.unsafeParse(s"http://127.0.0.1:${binding.port.toString}/archive"), registry)
    }

  test("REST sends exact bytes in a chunked body with the declared media type and attachment"):
    val bytes = Vector.tabulate[Byte](20000)(_.toByte)
    val producer = new Response.Producer:
      def produce(response: Response^): Either[Problems, Unit] = response.write(bytes)
    served(producer, bytes.size.toLong) { (url, registry) =>
      val backend = DefaultSyncBackend()
      try
        val answer = basicRequest.get(url).httpVersion(HttpVersion.HTTP_1_1).response(asByteArrayAlways).send(backend)
        assertEquals(answer.code.code, 200)
        assertEquals(answer.body.toVector, bytes)
        assertEquals(answer.header("Content-Type"), Some("application/octet-stream"))
        assertEquals(answer.header("Content-Disposition"), Some("attachment; filename=\"archive.dump\""))
        assertEquals(answer.header("Transfer-Encoding"), Some("chunked"))
        assertEquals(answer.header("Content-Length"), None)
        assertEquals(registry.tools(catalogue(bytes.size.toLong), Tool.Rendering.json).size, 0)
        assertEquals(registry.commands(catalogue(bytes.size.toLong)).size, 1)
      finally backend.close()
    }

  test("refusal is JSON before any source is opened"):
    val started = AtomicInteger(0)
    val producer = new Response.Producer:
      def produce(response: Response^): Either[Problems, Unit] =
        val _ = started.incrementAndGet()
        Right(())
    served(producer, 0L, allowed = false) { (url, _) =>
      val backend = DefaultSyncBackend()
      try
        val answer = basicRequest.get(url).send(backend)
        assertEquals(answer.code.code, 503)
        assert(answer.header("Content-Type").exists(_.startsWith("application/json")))
        assertEquals(started.get(), 0)
      finally backend.close()
    }

  test("a real client disconnect ends the source bracket"):
    val ended = CountDownLatch(1)
    val reads = AtomicInteger(0)
    val producer = new Response.Producer:
      def produce(response: Response^): Either[Problems, Unit] =
        try
          var result: Either[Problems, Unit] = Right(())
          while result.isRight do
            val _ = reads.incrementAndGet()
            result = response.write(Vector.fill[Byte](1024)(1))
          result
        finally ended.countDown()
    served(producer, Long.MaxValue) { (url, _) =>
      val backend = DefaultSyncBackend()
      try
        val answer = basicRequest.get(url).response(asInputStreamUnsafe).send(backend)
        val body = answer.body.fold(sentence => fail(sentence), identity)
        assertEquals(body.read(), 1)
        body.close()
        assert(ended.await(10, TimeUnit.SECONDS), "disconnect left the producer running")
        val stopped = reads.get()
        assert(stopped > 0)
      finally backend.close()
    }

  test("a producer error closes its bracket and aborts the HTTP body"):
    val ended = CountDownLatch(1)
    val producer = new Response.Producer:
      def produce(response: Response^): Either[Problems, Unit] =
        try
          response.write(Vector.fill[Byte](1024)(1)).flatMap(_ => Left(NonEmptyVector.one(Response.Refused.Closed)))
        finally ended.countDown()
    served(producer, 20000L) { (url, _) =>
      val backend = DefaultSyncBackend()
      try
        val _ = intercept[Exception](basicRequest.get(url).response(asByteArrayAlways).send(backend))
        assert(ended.await(10, TimeUnit.SECONDS), "the failed producer did not close its bracket")
      finally backend.close()
    }
