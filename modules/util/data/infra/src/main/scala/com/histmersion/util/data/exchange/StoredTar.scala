package com.histmersion
package util.data.exchange

import domain.kernel.problem.{Problem, Problems}
import kernel.Newtype
import kernel.boundary.faults.Faults
import util.nonempty.NonEmptyVector
import util.storage.{Content, Key}

import io.github.iltotore.iron.constraint.any.Pure

import java.io.{BufferedOutputStream, EOFException, InputStream, OutputStream}
import java.lang.Long.{parseLong, toOctalString}
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.charset.StandardCharsets.{US_ASCII, UTF_8}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicLong, AtomicReference}
import java.util.zip.{GZIPInputStream, GZIPOutputStream, ZipException}

import scala.caps.SharedCapability
import scala.collection.immutable.ArraySeq
import scala.math.min
import scala.util.Try

private[exchange] object StoredTar:
  final case class Header(path: Entry.Name, bytes: Bundle.Bytes) derives CanEqual
  final case class First(header: Header, bytes: Vector[Byte]) derives CanEqual

  trait Sources extends SharedCapability:
    def open[A](header: Header)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A]

  def first(input: Bundle.Input^, chunk: Bundle.Chunk, limit: Bundle.Bytes): Either[Problems, First] =
    reached {
      val gzip = GZIPInputStream(Receiving(input), Bundle.Chunk.count(chunk))
      try
        for
          header <- parse(gzip.readNBytes(512).toVector)
            .flatMap(_.toRight(NonEmptyVector.one(Bundle.Refused.InvalidManifest)))
          size = Size.number(header.bytes)
          _ <-
            if size > Size.number(limit) || size > Int.MaxValue.toLong then refused(Bundle.Refused.SizeExceeded)
            else Right(())
          bytes = gzip.readNBytes(size.toInt).toVector
          _ <- if bytes.size.toLong == size then Right(()) else refused(Bundle.Refused.Truncated)
        yield First(header, bytes)
      finally gzip.close()
    }

  trait Packing extends SharedCapability:
    def beat(): Either[Problems, Unit]
    def pack(headers: Vector[Header], source: Sources): Either[Problems, Unit]

  def write(
      headers: Vector[Header],
      source: Sources,
      output: Bundle.Output^,
      chunk: Bundle.Chunk
  ): Either[Problems, Unit] =
    packing(output, chunk)(_.pack(headers, source))

  def packing[A](output: Bundle.Output^, chunk: Bundle.Chunk)(
      work: (Packing^ -> Either[Problems, A])^
  ): Either[Problems, A] =
    reached {
      val gzip = GZIPOutputStream(Sending(output), Bundle.Chunk.count(chunk), true)
      val packed = BufferedOutputStream(gzip, Bundle.Chunk.count(chunk))
      try work(Packed(gzip, packed))
      finally packed.close()
    }

  final private class Packed(gzip: GZIPOutputStream, packed: BufferedOutputStream) extends Packing:
    def beat(): Either[Problems, Unit] = reached {
      packed.flush()
      Right(())
    }

    def pack(headers: Vector[Header], source: Sources): Either[Problems, Unit] =
      reached {
        val channel = Channels.newChannel(packed)
        headers.foreach { item =>
          val encoded = header(item).fold(problems => throw Problem.Raised(problems), identity)
          encoded.foreach(byte => packed.write(byte & 255))
          val written = source.open(item) { input =>
            var count = 0L
            var ended = false
            var result: Either[Problems, Unit] = Right(())
            while !ended && result.isRight do
              input.next() match
                case Left(problems)     => result = Left(problems)
                case Right(None)        => ended = true
                case Right(Some(bytes)) =>
                  val buffer = Bundle.Part.buffer(bytes)
                  val size = buffer.remaining().toLong
                  if size > Size.number(item.bytes) - count then result = refused(Bundle.Refused.SizeExceeded)
                  else
                    while buffer.hasRemaining do
                      val _ = channel.write(buffer)
                    count += size
            result.flatMap(_ =>
              if count == Size.number(item.bytes) then Right(()) else refused(Bundle.Refused.Truncated)
            )
          }
          written.fold(problems => throw Problem.Raised(problems), identity)
          (0 until padding(Size.number(item.bytes))).foreach(_ => packed.write(0))
        }
        (0 until 1024).foreach(_ => packed.write(0))
        packed.flush()
        gzip.finish()
        Right(())
      }

  def read(input: Bundle.Input^, chunk: Bundle.Chunk, limit: Bundle.Bytes)(
      entry: (Header, Bundle.Input^) => Either[Problems, Unit]
  ): Either[Problems, Unit] = reached {
    val gzip = GZIPInputStream(Receiving(input), Bundle.Chunk.count(chunk))
    val expanded = AtomicLong(0L)
    def exact(size: Int): Array[Byte] =
      if size.toLong > Size.number(limit) - expanded.get() then
        throw Problem.Raised(NonEmptyVector.one(Bundle.Refused.SizeExceeded))
      val bytes = gzip.readNBytes(size)
      if bytes.length != size then throw EOFException("bundle ended before its declared length")
      val _ = expanded.addAndGet(size.toLong)
      bytes
    try
      var ended = false
      var result: Either[Problems, Unit] = Right(())
      while !ended && result.isRight do
        parse(exact(512).toVector) match
          case Left(problems) => result = Left(problems)
          case Right(None)    =>
            if !exact(512).forall(_ == 0.toByte) then result = refused(Bundle.Refused.InvalidHeader)
            else
              var next = gzip.read()
              while next >= 0 && result.isRight do
                if next != 0 then result = refused(Bundle.Refused.InvalidHeader)
                else if expanded.incrementAndGet() > Size.number(limit) then
                  result = refused(Bundle.Refused.SizeExceeded)
                else next = gzip.read()
            ended = true
          case Right(Some(header)) =>
            val remaining = AtomicLong(Size.number(header.bytes))
            val active = AtomicBoolean(true)
            val body = new Bundle.Input:
              def next(): Either[Problems, Option[Bundle.Part]] =
                if !active.get() then refused(Bundle.Refused.Closed)
                else if remaining.get() == 0L then Right(None)
                else
                  reached {
                    val count = min(remaining.get(), Bundle.Chunk.count(chunk).toLong).toInt
                    val bytes = exact(count)
                    val _ = remaining.addAndGet(-count.toLong)
                    Right(Some(Bundle.Part.of(ArraySeq.unsafeWrapArray(bytes))))
                  }
            try result = entry(header, body)
            finally active.set(false)
            if result.isRight then
              while remaining.get() > 0L do
                val count = min(remaining.get(), Bundle.Chunk.count(chunk).toLong).toInt
                val _ = exact(count)
                val _ = remaining.addAndGet(-count.toLong)
              if !exact(padding(Size.number(header.bytes))).forall(_ == 0.toByte) then
                result = refused(Bundle.Refused.InvalidHeader)
      result
    finally gzip.close()
  }

  def header(item: Header): Either[Problems, Vector[Byte]] =
    val name = Name.text(item.path).getBytes(UTF_8)
    val size = Size.number(item.bytes)
    for
      _ <- path(item.path)
      _ <-
        if name.length <= 100 && size >= 0L && toOctalString(size).length <= 11 then Right(())
        else refused(Bundle.Refused.SizeExceeded)
    yield
      val bytes = new Array[Byte](512)
      def put(at: Int, text: String): Unit =
        val encoded = text.getBytes(US_ASCII)
        Array.copy(encoded, 0, bytes, at, encoded.length)
      Array.copy(name, 0, bytes, 0, name.length)
      put(100, "0000644\u0000")
      put(108, "0000000\u0000")
      put(116, "0000000\u0000")
      put(124, octal(size, width = 11) + "\u0000")
      put(136, "00000000000\u0000")
      put(148, "        ")
      bytes(156) = '0'.toByte
      put(257, "ustar\u0000")
      put(263, "00")
      put(148, octal(bytes.iterator.map(_ & 0xff).sum.toLong, width = 6) + "\u0000 ")
      bytes.toVector

  def parse(bytes: Vector[Byte]): Either[Problems, Option[Header]] =
    if bytes.length != 512 then refused(Bundle.Refused.InvalidHeader)
    else if bytes.forall(_ == 0.toByte) then Right(None)
    else
      def field(at: Int, length: Int): String =
        Content.from(bytes.iterator.drop(at).take(length).takeWhile(_ != 0.toByte)).text
      def number(at: Int, length: Int): Option[Long] =
        val value = field(at = at, length = length).trim
        if value.isEmpty then Some(0L) else Try(parseLong(value, 8)).toOption
      val sum = bytes.iterator.zipWithIndex
        .map((value, index) => if index >= 148 && index < 156 then 32L else (value & 0xff).toLong)
        .sum
      val prefix = field(at = 345, length = 155)
      val name =
        Name.read(if prefix.isEmpty then field(at = 0, length = 100) else prefix + "/" + field(at = 0, length = 100))
      for
        _ <-
          if number(at = 148, length = 8).contains(sum) && (bytes(156) == 0.toByte || bytes(156) == '0'.toByte) then
            Right(())
          else refused(Bundle.Refused.InvalidHeader)
        _ <- path(name)
        raw <- number(at = 124, length = 12)
          .filter(value => value >= 0L && toOctalString(value).length <= 11)
          .toRight(NonEmptyVector.one(Bundle.Refused.SizeExceeded))
        size <- Size.read(raw)
      yield Some(Header(name, size))

  private def path(name: Entry.Name): Either[Problems, Unit] =
    if Name.text(name).isEmpty || Name.text(name).contains('\\') then refused(Bundle.Refused.InvalidPath(name))
    else Key.lift.parsed(name).left.map(_ => NonEmptyVector.one(Bundle.Refused.InvalidPath(name))).map(_ => ())

  private def octal(value: Long, width: Int): String =
    val text = toOctalString(value)
    "0" * (width - text.length) + text

  private def padding(size: Long): Int = ((512L - size % 512L) % 512L).toInt

  private def refused[A](problem: Bundle.Refused): Either[Problems, A] = Left(NonEmptyVector.one(problem))

  private def reached[A](work: => Either[Problems, A]): Either[Problems, A] =
    try work
    catch
      case raised: Problem.Raised => Left(raised.problems)
      case _: EOFException        => refused(Bundle.Refused.Truncated)
      case _: ZipException        => refused(Bundle.Refused.InvalidCompression)
      case Faults.Caught(fault)   => Left(NonEmptyVector.one(fault))

  private object Name extends Newtype[String, Pure]:
    def text(name: Entry.Name): String = unwrap(lift.carried(name))
    def read(name: String): Entry.Name = Entry.Name.lift.carried(carry(name))

  private object Size extends Newtype[Long, Pure]:
    def number(size: Bundle.Bytes): Long = unwrap(lift.carried(size))
    def read(size: Long): Either[Problems, Bundle.Bytes] =
      Bundle.Bytes.lift.parsed(carry(size)).left.map(_ => NonEmptyVector.one(Bundle.Refused.SizeExceeded))

  final private class Sending(output: Bundle.Output) extends OutputStream, SharedCapability:
    override def write(value: Int): Unit = write(Array(value.toByte), offset = 0, length = 1)
    override def write(bytes: Array[Byte], offset: Int, length: Int): Unit =
      output
        .write(Bundle.Part.of(ArraySeq.unsafeWrapArray(bytes.slice(offset, offset + length))))
        .fold(problems => throw Problem.Raised(problems), identity)

  final private class Receiving(input: Bundle.Input) extends InputStream, SharedCapability:
    private val current: AtomicReference[ByteBuffer] = AtomicReference(ByteBuffer.allocate(0))
    private val ended = AtomicBoolean(false)
    private def filled(): Boolean =
      while !ended.get() && !current.get().hasRemaining do
        input.next().fold(problems => throw Problem.Raised(problems), identity) match
          case None       => ended.set(true)
          case Some(next) => current.set(Bundle.Part.buffer(next))
      !ended.get()
    override def read(): Int = if filled() then current.get().get() & 255 else -1
    override def read(into: Array[Byte], offset: Int, length: Int): Int =
      if length == 0 then 0
      else if !filled() then -1
      else
        val chunk = current.get()
        val count = min(length, chunk.remaining())
        System.arraycopy(chunk.array(), chunk.position(), into, offset, count)
        val _ = chunk.position(chunk.position() + count)
        count
