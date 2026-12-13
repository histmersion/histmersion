package com.histmersion
package util.runtime

import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import munit.FunSuite

import java.io.{InputStream, IOException}
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

import scala.caps.SharedCapability

final class ResponseSuite extends FunSuite, SharedCapability:
  private val chunk = Response.ChunkSize(7)

  private def withInput[A](producer: Response.Producer^, size: Option[Response.Size] = None)(
      work: (InputStream^ -> A)^{this}
  ): A =
    final class Use(
        source: Response.Producer,
        bound: Response.ChunkSize,
        expected: Option[Response.Size],
        useBody: (InputStream^ -> A)^{ResponseSuite.this}
    ) extends SharedCapability:
      def run()(using scope: Scope): A =
        val input = Response.Transport.within(scope).input(source, bound, expected)
        try useBody(input)
        finally input.close()
    val use = Use(producer, chunk, size, work)
    Scope.supervisedWith(use)(use.run())

  test("the bracket bounds chunks and closes its sink on success"):
    val parts = AtomicReference(Vector.empty[Vector[Byte]])
    val closes = AtomicInteger(0)
    val sink = new Response.Sink:
      def write(bytes: Vector[Byte]): Either[Problems, Unit] =
        val _ = parts.updateAndGet(_ :+ bytes)
        Right(())
      def close(): Unit =
        val _ = closes.incrementAndGet()
    val bytes = Vector.tabulate[Byte](25)(_.toByte)
    val result = Response.lend(sink, chunk)(summon[Response].write(bytes))
    assertEquals(result, Right(()))
    assertEquals(parts.get().map(_.size), Vector(7, 7, 7, 4))
    assertEquals(parts.get().flatten, bytes)
    assertEquals(closes.get(), 1)

  test("the bracket closes on a refused write and on a thrown failure"):
    val closes = AtomicInteger(0)
    val problems = NonEmptyVector.one(Response.Refused.Closed)
    val sink = new Response.Sink:
      def write(bytes: Vector[Byte]): Either[Problems, Unit] = Left(problems)
      def close(): Unit =
        val _ = closes.incrementAndGet()
    assertEquals(Response.lend(sink, chunk)(summon[Response].write(Vector[Byte](1))), Left(problems))
    val failure = IllegalStateException("failed producer")
    assertEquals(intercept[IllegalStateException](Response.lend(sink, chunk)(throw failure)), failure)
    assertEquals(closes.get(), 2)

  test("a failed sink receives no later write within the bracket"):
    val writes = AtomicInteger(0)
    val closes = AtomicInteger(0)
    val sink = new Response.Sink:
      def write(bytes: Vector[Byte]): Either[Problems, Unit] =
        val _ = writes.incrementAndGet()
        Left(NonEmptyVector.one(Response.Refused.SizeMismatch))
      def close(): Unit =
        val _ = closes.incrementAndGet()
    Response.lend(sink, chunk) {
      assert(summon[Response].write(Vector[Byte](1)).isLeft)
      assertEquals(summon[Response].write(Vector[Byte](2)), Left(NonEmptyVector.one(Response.Refused.Closed)))
    }
    assertEquals(writes.get(), 1)
    assertEquals(closes.get(), 1)

  test("a transport starts lazily and receives exactly the produced bytes"):
    val started = AtomicInteger(0)
    val bytes = Vector.tabulate[Byte](1024)(_.toByte)
    val producer = new Response.Producer:
      def produce(response: Response^): Either[Problems, Unit] =
        val _ = started.incrementAndGet()
        response.write(bytes)
    withInput(producer) { input =>
      assertEquals(started.get(), 0)
      assertEquals(input.readAllBytes().toVector, bytes)
      input.close()
      assertEquals(started.get(), 1)
      val _ = intercept[IOException](input.read())
    }

  test("producer errors and exceptions fail the body rather than appearing as successful EOF"):
    val refused = new Response.Producer:
      def produce(response: Response^): Either[Problems, Unit] = Left(NonEmptyVector.one(Response.Refused.Closed))
    val failed = new Response.Producer:
      def produce(response: Response^): Either[Problems, Unit] = throw IllegalStateException("producer failed")
    Vector(refused, failed).foreach { producer =>
      withInput(producer) { input =>
        val _ = intercept[IOException](input.readAllBytes())
      }
    }

  test("cancel closes the producer bracket before returning and never restarts it"):
    val ended = CountDownLatch(1)
    val reads = AtomicInteger(0)
    val producer = new Response.Producer:
      def produce(response: Response^): Either[Problems, Unit] =
        try
          var result: Either[Problems, Unit] = Right(())
          while result.isRight do
            val _ = reads.incrementAndGet()
            result = response.write(Vector.fill[Byte](7)(1))
          result
        finally ended.countDown()
    withInput(producer) { input =>
      assertEquals(input.read(), 1)
      assert(reads.get() <= 2, "the producer read beyond its bounded pipe and pending chunk")
      input.close()
      assert(ended.await(10, TimeUnit.SECONDS))
      val stopped = reads.get()
      val _ = intercept[IOException](input.read())
      input.close()
      assertEquals(reads.get(), stopped)
    }

  test("cancel before the first read never starts the producer"):
    val started = AtomicInteger(0)
    val producer = new Response.Producer:
      def produce(response: Response^): Either[Problems, Unit] =
        val _ = started.incrementAndGet()
        Right(())
    withInput(producer) { input =>
      input.close()
      val _ = intercept[IOException](input.read())
      assertEquals(started.get(), 0)
    }

  test("ending the owning scope stops an unclosed transport's producer"):
    val ended = CountDownLatch(1)
    val producer = new Response.Producer:
      def produce(response: Response^): Either[Problems, Unit] =
        try
          var result: Either[Problems, Unit] = Right(())
          while result.isRight do result = response.write(Vector.fill[Byte](7)(1))
          result
        finally ended.countDown()
    val received = AtomicInteger(0)
    final class Use(source: Response.Producer, bound: Response.ChunkSize, result: AtomicInteger)
        extends SharedCapability:
      def run()(using scope: Scope): Unit =
        val input = Response.Transport.within(scope).input(source, bound)
        result.set(input.read())
    val use = Use(producer, chunk, received)
    Scope.supervisedWith(use)(use.run())
    assertEquals(received.get(), 1)
    assert(ended.await(10, TimeUnit.SECONDS), "a producer survived its transport's scope")

  test("the transport requires exactly the declared size, including an empty body"):
    Vector(Response.Size(0L), Response.Size(3L), Response.Size(6L)).foreach { expected =>
      val producer = new Response.Producer:
        def produce(response: Response^): Either[Problems, Unit] = response.write(Vector[Byte](1, 2, 3))
      withInput(producer, Some(expected)) { input =>
        if expected == Response.Size(3L) then assertEquals(input.readAllBytes().toVector, Vector[Byte](1, 2, 3))
        else
          val _ = intercept[IOException](input.readAllBytes())
      }
    }
    val empty = new Response.Producer:
      def produce(response: Response^): Either[Problems, Unit] = Right(())
    withInput(empty, Some(Response.Size(0L)))(input => assertEquals(input.read(), -1))
