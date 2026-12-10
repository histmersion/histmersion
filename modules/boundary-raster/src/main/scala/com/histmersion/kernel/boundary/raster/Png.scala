package com.histmersion.kernel.boundary.raster

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.numeric.Interval
import java.io.ByteArrayOutputStream
import java.nio.{ByteBuffer, ByteOrder}
import java.nio.charset.StandardCharsets
import java.util.zip.{CRC32, DataFormatException, Deflater, Inflater}
import scala.math.abs

object Png:
  type Compression = Compression.T
  object Compression extends Newtype[Int, Interval.Closed[0, 9]]:
    private[raster] def int(value: Compression): Int = unwrap(value)

  private def signature: Vector[Byte] = Vector[Byte](0x89.toByte, 80, 78, 71, 13, 10, 26, 10)

  def recognises(bytes: Vector[Byte]): Boolean = bytes.startsWith(signature)

  def encode(image: Raster, compression: Compression): Vector[Byte] =
    val width = Raster.Width.int(image.width)
    val height = Raster.Height.int(image.height)
    val alpha = image.pixels.exists(pixel => (Raster.Pixel.int(pixel) >>> 24) != 255)
    val channels = if alpha then 4 else 3
    val stride = width * channels
    val raw = ByteBuffer.allocate(height * (stride + 1))
    var y = 0
    while y < height do
      val _ = raw.put(1.toByte)
      var x = 0
      while x < width do
        val pixel = Raster.Pixel.int(image.pixels(y * width + x))
        val previous = if x == 0 then 0 else Raster.Pixel.int(image.pixels(y * width + x - 1))
        val _ = raw
          .put(((pixel >>> 16) - (previous >>> 16)).toByte)
          .put(((pixel >>> 8) - (previous >>> 8)).toByte)
          .put((pixel - previous).toByte)
        if alpha then
          val _ = raw.put(((pixel >>> 24) - (previous >>> 24)).toByte)
        x += 1
      y += 1
    val compressed = ByteArrayOutputStream()
    val deflater = Deflater(Compression.int(compression))
    try
      deflater.setInput(raw.flip())
      deflater.finish()
      val buffer = ByteBuffer.allocate(65536)
      while !deflater.finished() do
        val _ = deflater.deflate(buffer)
        remaining(buffer.flip()).foreach(byte => compressed.write(byte.toInt))
        val _ = buffer.clear()
    finally deflater.end()
    val out = ByteArrayOutputStream()
    signature.foreach(byte => out.write(byte.toInt))
    val header = ByteBuffer.allocate(13).order(ByteOrder.BIG_ENDIAN)
    val _ = header
      .putInt(width)
      .putInt(height)
      .put(8.toByte)
      .put((if alpha then 6 else 2).toByte)
      .put(0.toByte)
      .put(0.toByte)
      .put(0.toByte)
    chunk(out, "IHDR", remaining(header.flip()))
    chunk(out, "IDAT", compressed.toByteArray.toVector)
    chunk(out, "IEND", Vector.empty)
    out.toByteArray.toVector

  private def chunk(out: ByteArrayOutputStream, kind: String, data: Vector[Byte]): Unit =
    val tag = kind.getBytes(StandardCharsets.US_ASCII).toVector
    val crc = CRC32()
    tag.foreach(byte => crc.update(byte.toInt))
    data.foreach(byte => crc.update(byte.toInt))
    remaining(ByteBuffer.allocate(4).putInt(data.size).flip()).foreach(byte => out.write(byte.toInt))
    tag.foreach(byte => out.write(byte.toInt))
    data.foreach(byte => out.write(byte.toInt))
    remaining(ByteBuffer.allocate(4).putInt(crc.getValue.toInt).flip()).foreach(byte => out.write(byte.toInt))

  private def remaining(buffer: ByteBuffer): Vector[Byte] =
    val bytes = Vector.newBuilder[Byte]
    while buffer.hasRemaining do bytes += buffer.get()
    bytes.result()

  def decode(bytes: Vector[Byte], budget: Raster.Budget): Either[Raster.Problem, Raster] =
    if !recognises(bytes) then Left(Raster.Problem.Signature)
    else
      val input = bytes
      val data = Vector.newBuilder[Byte]
      var at = signature.size
      var width = 0
      var height = 0
      var channels = 0
      var header = false
      var ended = false
      var imageData = false
      var dataEnded = false
      var failure: Option[Raster.Problem] = None
      def int(offset: Int): Int =
        ((input(offset) & 255) << 24) | ((input(offset + 1) & 255) << 16) |
          ((input(offset + 2) & 255) << 8) | (input(offset + 3) & 255)
      while at < input.length && !ended && failure.isEmpty do
        if input.length - at < 12 then failure = Some(Raster.Problem.Truncated)
        else
          val length = int(at)
          if length < 0 || length.toLong + 12L > input.length.toLong - at.toLong then
            failure = Some(Raster.Problem.Truncated)
          else
            val kind = input.slice(at + 4, at + 8).map(_.toChar).mkString
            val crc = CRC32()
            input.iterator.slice(at + 4, at + 8 + length).foreach(byte => crc.update(byte.toInt))
            if crc.getValue.toInt != int(at + 8 + length) then failure = Some(Raster.Problem.Checksum)
            else if !header && kind != "IHDR" then failure = Some(Raster.Problem.Header)
            else
              kind match
                case "IHDR" =>
                  if header || length != 13 then failure = Some(Raster.Problem.Header)
                  else
                    width = int(at + 8)
                    height = int(at + 12)
                    channels = (input(at + 17) & 255) match
                      case 2 => 3
                      case 6 => 4
                      case _ => 0
                    if width <= 0 || height <= 0 then failure = Some(Raster.Problem.Dimensions)
                    else if !Raster.Budget.admits(width = width, height = height, budget = budget) then
                      failure = Some(Raster.Problem.BudgetExceeded)
                    else if input(at + 16) != 8 || channels == 0 || input(at + 18) != 0 ||
                      input(at + 19) != 0 || input(at + 20) != 0
                    then failure = Some(Raster.Problem.Unsupported)
                    else header = true
                case "IDAT" =>
                  if dataEnded then failure = Some(Raster.Problem.Layout)
                  else
                    imageData = true
                    data ++= input.slice(at + 8, at + 8 + length)
                case "IEND" =>
                  if !imageData || length != 0 then failure = Some(Raster.Problem.Layout)
                  else ended = true
                case "PLTE" =>
                  if imageData || length == 0 || length % 3 != 0 || length > 768 then
                    failure = Some(Raster.Problem.Layout)
                case _ =>
                  if (input(at + 4) & 32) == 0 then failure = Some(Raster.Problem.Unsupported)
                  else if imageData then dataEnded = true
            at += length + 12
      failure match
        case Some(problem)              => Left(problem)
        case None if !ended             => Left(Raster.Problem.Truncated)
        case None if at != input.length => Left(Raster.Problem.Trailing)
        case None                       =>
          inflate(data.result(), height * (width * channels + 1)).flatMap { raw =>
            unfilter(raw, width = width, height = height, channels = channels)
              .flatMap(pixels => Raster.from(width = width, height = height, pixels = pixels, budget = budget))
          }

  private def inflate(bytes: Vector[Byte], expected: Int): Either[Raster.Problem, Vector[Byte]] =
    val inflater = Inflater()
    try
      val input = ByteBuffer.allocate(bytes.size)
      bytes.foreach { byte =>
        val _ = input.put(byte)
      }
      inflater.setInput(input.flip())
      val raw = ByteBuffer.allocate(expected)
      var written = 0
      var stalled = false
      while written < expected && !inflater.finished() && !stalled do
        val count = inflater.inflate(raw)
        written += count
        stalled = count == 0
      val extra = ByteBuffer.allocate(1)
      val excess = if written == expected then inflater.inflate(extra) else 0
      if excess != 0 then Left(Raster.Problem.Layout)
      else if written != expected || !inflater.finished() then Left(Raster.Problem.Truncated)
      else if inflater.getRemaining != 0 then Left(Raster.Problem.Trailing)
      else Right(remaining(raw.flip()))
    catch case _: DataFormatException => Left(Raster.Problem.Deflate)
    finally inflater.end()

  private def unfilter(
      raw: Vector[Byte],
      width: Int,
      height: Int,
      channels: Int
  ): Either[Raster.Problem, Vector[Raster.Pixel]] =
    val stride = width * channels
    val pixels = Vector.newBuilder[Raster.Pixel]
    val previous = new Array[Int](stride)
    val current = new Array[Int](stride)
    var y = 0
    var failure: Option[Raster.Problem] = None
    while y < height && failure.isEmpty do
      val row = y * (stride + 1)
      val filter = raw(row) & 255
      if filter > 4 then failure = Some(Raster.Problem.Filter)
      else
        var x = 0
        while x < stride do
          val left = if x >= channels then current(x - channels) else 0
          val up = previous(x)
          val corner = if x >= channels then previous(x - channels) else 0
          val predicted = filter match
            case 0 => 0
            case 1 => left
            case 2 => up
            case 3 => (left + up) / 2
            case _ => paeth(left = left, up = up, corner = corner)
          current(x) = ((raw(row + 1 + x) & 255) + predicted) & 255
          x += 1
        var column = 0
        while column < width do
          val at = column * channels
          val alpha = if channels == 4 then current(at + 3) else 255
          pixels += Raster.Pixel.argb((alpha << 24) | (current(at) << 16) | (current(at + 1) << 8) | current(at + 2))
          column += 1
        var index = 0
        while index < stride do
          previous(index) = current(index)
          index += 1
      y += 1
    failure.toLeft(pixels.result())

  private def paeth(left: Int, up: Int, corner: Int): Int =
    val prediction = left + up - corner
    val horizontal = abs(prediction - left)
    val vertical = abs(prediction - up)
    val diagonal = abs(prediction - corner)
    if horizontal <= vertical && horizontal <= diagonal then left
    else if vertical <= diagonal then up
    else corner
