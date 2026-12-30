package com.histmersion
package util.data.exchange

import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import munit.FunSuite

import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

final class StoredTarSuite extends FunSuite:
  private val chunk = Bundle.Chunk(73)
  private val limit = Bundle.Bytes(1048576L)

  final private class Input(bytes: Vector[Byte]) extends Bundle.Input:
    private val at = AtomicInteger(0)
    def next(): Either[Problems, Option[Bundle.Part]] =
      val offset = at.getAndAdd(29)
      Right(Option.when(offset < bytes.size)(Bundle.Part.from(bytes.slice(offset, offset + 29))))

  private def archive(entries: Vector[(StoredTar.Header, Vector[Byte])]): Either[Problems, Vector[Byte]] =
    val collected = AtomicReference(Vector.empty[Byte])
    val sink = new Bundle.Output:
      def write(bytes: Bundle.Part): Either[Problems, Unit] =
        val _ = collected.updateAndGet(_ ++ Bundle.Part.vector(bytes))
        Right(())
    val sources = new StoredTar.Sources:
      def open[A](header: StoredTar.Header)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
        entries
          .find(_._1.path == header.path)
          .map(_._2)
          .toRight(NonEmptyVector.one(Bundle.Refused.MissingEntry(header.path)))
          .flatMap(bytes => work(Input(bytes)))
    StoredTar.write(entries.map(_._1), sources, sink, chunk).map(_ => collected.get())

  private def contents(bytes: Vector[Byte]): Either[Problems, Vector[(StoredTar.Header, Vector[Byte])]] =
    val collected = AtomicReference(Vector.empty[(StoredTar.Header, Vector[Byte])])
    StoredTar
      .read(Input(bytes), chunk, limit) { (header, input) =>
        val body = Vector.newBuilder[Byte]
        var ended = false
        var result: Either[Problems, Unit] = Right(())
        while !ended && result.isRight do
          input.next() match
            case Left(problems)    => result = Left(problems)
            case Right(None)       => ended = true
            case Right(Some(next)) => body ++= Bundle.Part.vector(next)
        result.map { _ =>
          val kept = body.result()
          val _ = collected.updateAndGet(_ :+ (header, kept))
        }
      }
      .map(_ => collected.get())

  private def entries: Vector[(StoredTar.Header, Vector[Byte])] = Vector(
    StoredTar.Header(Entry.Name("a"), Bundle.Bytes(0L)) -> Vector.empty,
    StoredTar.Header(Entry.Name("b/c"), Bundle.Bytes(1L)) -> Vector(1.toByte),
    StoredTar.Header(Entry.Name("d"), Bundle.Bytes(512L)) -> Vector.fill(512)(2.toByte),
    StoredTar.Header(Entry.Name("e"), Bundle.Bytes(513L)) -> Vector.fill(513)(3.toByte)
  )

  test("bounded gzip and tar preserve empty, one-byte, aligned and unaligned entries deterministically"):
    val written = archive(entries).fold(problems => fail(problems.toString), identity)
    assertEquals(contents(written), Right(entries))
    assertEquals(archive(entries), Right(written))

  test("headers verify checksums and refuse links and unsafe paths"):
    val header = StoredTar.header(entries.head._1).fold(problems => fail(problems.toString), identity)
    assertEquals(StoredTar.parse(header), Right(Some(entries.head._1)))
    assert(StoredTar.parse(header.updated(0, 'z'.toByte)).isLeft)
    val link = checksummed(header.updated(156, '2'.toByte))
    assertEquals(StoredTar.parse(link).left.map(_.head), Left(Bundle.Refused.InvalidHeader))
    assertEquals(
      StoredTar.header(StoredTar.Header(Entry.Name("../escape"), Bundle.Bytes(0L))).left.toOption.map(_.head),
      Some(Bundle.Refused.InvalidPath(Entry.Name("../escape")))
    )
    assert(StoredTar.header(StoredTar.Header(Entry.Name("/absolute"), Bundle.Bytes(0L))).isLeft)
    assert(StoredTar.header(StoredTar.Header(Entry.Name("a\\b"), Bundle.Bytes(0L))).isLeft)

  test("reading the first entry bounds its body without visiting later entries"):
    val written = archive(entries.drop(1)).fold(problems => fail(problems.toString), identity)
    assertEquals(StoredTar.first(Input(written), chunk, limit), Right(StoredTar.First(entries(1)._1, entries(1)._2)))
    assertEquals(
      StoredTar.first(Input(written), chunk, Bundle.Bytes(0L)).left.map(_.head),
      Left(Bundle.Refused.SizeExceeded)
    )

  test("a body that differs from its declared size refuses"):
    assert(archive(Vector(entries(1)._1 -> Vector.empty)).isLeft)
    assert(archive(Vector(entries.head._1 -> Vector(1.toByte))).isLeft)

  test("truncation and gzip corruption refuse instead of accepting a short archive"):
    val written = archive(entries).fold(problems => fail(problems.toString), identity)
    assert(contents(written.dropRight(4)).isLeft)
    assert(contents(written.updated(0, 0.toByte)).isLeft)

  test("the expanded byte budget includes headers and padding"):
    val written = archive(entries).fold(problems => fail(problems.toString), identity)
    val result = StoredTar.read(Input(written), chunk, Bundle.Bytes(512L))((_, _) => Right(()))
    assertEquals(result.left.toOption.map(_.head), Some(Bundle.Refused.SizeExceeded))

  private def checksummed(bytes: Vector[Byte]): Vector[Byte] =
    val blank = bytes.zipWithIndex.map((byte, index) => if index >= 148 && index < 156 then 32.toByte else byte)
    val checksum = Integer.toOctalString(blank.iterator.map(_ & 255).sum).reverse.padTo(6, '0').reverse + "\u0000 "
    blank.zipWithIndex.map((byte, index) =>
      if index >= 148 && index < 156 then checksum.charAt(index - 148).toByte else byte
    )
