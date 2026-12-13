package com.histmersion
package util.runtime

import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Not
import io.github.iltotore.iron.constraint.numeric.{Negative, Positive}

import java.io.{InputStream, IOException, PipedInputStream, PipedOutputStream}
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.{AtomicLong, AtomicReference}

import scala.caps.SharedCapability
import scala.util.control.NonFatal

trait Response extends SharedCapability:
  def write(bytes: Vector[Byte]): Either[Problems, Unit]

object Response:
  type ChunkSize = ChunkSize.T
  object ChunkSize extends Newtype[Int, Positive]:
    private[runtime] def count(size: ChunkSize): Int = unwrap(size)

  type Size = Size.T
  object Size extends Newtype[Long, Not[Negative]]:
    private[runtime] def count(size: Size): Long = unwrap(size)

  trait Sink extends SharedCapability:
    def write(bytes: Vector[Byte]): Either[Problems, Unit]
    def close(): Unit

  trait Producer extends SharedCapability:
    def produce(response: Response^): Either[Problems, Unit]

  trait Transport extends SharedCapability:
    def input(producer: Producer^, chunk: ChunkSize, size: Option[Size] = None): InputStream^

  object Transport:
    def within(scope: Scope^): Transport^ = Scoped(scope)
    def unavailable: Transport = new Transport:
      def input(producer: Producer^, chunk: ChunkSize, size: Option[Size]): InputStream^ =
        throw UnsupportedOperationException("streamed responses need a supervised transport")

    final private class Scoped(scope: Scope) extends Transport:
      private val dispatch = scope.dispatcher()
      def input(producer: Producer^, chunk: ChunkSize, size: Option[Size]): InputStream^ =
        Incoming(producer, chunk, size, dispatch)

  final private class Incoming(producer: Producer, chunk: ChunkSize, size: Option[Size], dispatch: Scope.Dispatcher)
      extends InputStream,
        SharedCapability:
    private val incoming = PipedInputStream(ChunkSize.count(chunk))
    private val outgoing = PipedOutputStream(incoming)
    private val failure = AtomicReference(Option.empty[Throwable])
    private val closed = AtomicBoolean(false)
    private val running = AtomicReference(Option.empty[Thread])
    private val started = AtomicBoolean(false)
    private val ended = CountDownLatch(1)
    private val lifecycle = Serial()
    private val written = AtomicLong(0L)

    private def start(): Unit = lifecycle {
      if closed.get() then throw IOException("response closed")
      if started.compareAndSet(false, true) then
        try
          dispatch.submit {
            running.set(Some(Thread.currentThread()))
            try
              if !closed.get() then
                Thread.currentThread().setName(Generation.Worker.threadName(Generation.Worker("response")))
                produce()
            finally ended.countDown()
          }
        catch
          case NonFatal(cause) =>
            ended.countDown()
            try close()
            finally throw cause
    }

    private def produce(): Unit =
      val sink = new Sink:
        def write(bytes: Vector[Byte]): Either[Problems, Unit] =
          if closed.get() then Left(NonEmptyVector.one(Refused.Closed))
          else if size.exists(limit => bytes.size.toLong > Size.count(limit) - written.get()) then
            Left(NonEmptyVector.one(Refused.SizeMismatch))
          else
            bytes.foreach(byte => outgoing.write(byte.toInt & 0xff))
            val _ = written.addAndGet(bytes.size.toLong)
            Right(())
        def close(): Unit = outgoing.close()
      lend(sink, chunk) {
        try
          val result = producer.produce(summon[Response]).flatMap { _ =>
            if size.exists(limit => Size.count(limit) != written.get()) then
              Left(NonEmptyVector.one(Refused.SizeMismatch))
            else Right(())
          }
          result.left.foreach(problems => failure.set(Some(Failed(problems))))
        catch
          case NonFatal(cause)             => failure.set(Some(cause))
          case cause: InterruptedException => failure.set(Some(cause))
          case cause: LinkageError         => failure.set(Some(cause))
      }

    override def read(): Int =
      start()
      val value = incoming.read()
      if value < 0 then failure.get().foreach(cause => throw IOException("response failed", cause))
      value

    override def close(): Unit = lifecycle {
      if closed.compareAndSet(false, true) then
        incoming.close()
        outgoing.close()
        running.get().foreach { worker =>
          worker.interrupt()
          ended.await()
        }
    }

  def lend[A](sink: Sink^, chunk: ChunkSize)(work: (Response^ ?-> A)^): A =
    val closed = AtomicBoolean(false)
    val serial = Serial()
    val response = new Response:
      def write(bytes: Vector[Byte]): Either[Problems, Unit] = serial {
        if closed.get() then Left(NonEmptyVector.one(Refused.Closed))
        else
          bytes.grouped(ChunkSize.count(chunk)).foldLeft[Either[Problems, Unit]](Right(())) { (sent, part) =>
            sent.flatMap { _ =>
              if closed.get() then Left(NonEmptyVector.one(Refused.Closed))
              else
                try
                  val result = sink.write(part)
                  if result.isLeft then closed.set(true)
                  result
                catch
                  case NonFatal(cause) =>
                    closed.set(true)
                    throw cause
                  case cause: InterruptedException =>
                    closed.set(true)
                    throw cause
            }
          }
      }
    try work(using response)
    finally
      closed.set(true)
      sink.close()

  enum Refused extends Problem derives CanEqual:
    case Closed, SizeMismatch
    def outcome: Outcome = Outcome.Unavailable

  final case class Failed(problems: Problems) extends IOException("response failed")
