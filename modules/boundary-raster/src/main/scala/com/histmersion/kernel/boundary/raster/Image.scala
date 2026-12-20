package com.histmersion
package kernel.boundary.raster

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive

import java.awt.{Color, Rectangle, RenderingHints}
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.{ByteArrayInputStream, IOException}
import java.nio.ByteBuffer
import javax.imageio.{ImageIO, ImageReader}
import javax.imageio.stream.{ImageOutputStreamImpl, MemoryCacheImageInputStream}

import scala.annotation.tailrec
import scala.collection.immutable.ArraySeq
import scala.util.control.NonFatal

final class Image private (private val pixels: BufferedImage):
  def extent: Image.Extent =
    Image.Extent(width = Image.Dimension.of(pixels.getWidth), height = Image.Dimension.of(pixels.getHeight))

  def whole: Image.Crop =
    Image.Crop(Image.Coordinate(0), Image.Coordinate(0), width = extent.width, height = extent.height)

  def render(
      crop: Image.Crop,
      size: Image.Extent,
      format: Image.Format,
      budget: Image.Budget
  ): Either[Image.Problem, ArraySeq[Byte]] =
    val x = Image.Coordinate.int(crop.x)
    val y = Image.Coordinate.int(crop.y)
    val cw = Image.Dimension.int(crop.width)
    val ch = Image.Dimension.int(crop.height)
    val width = Image.Dimension.int(size.width)
    val height = Image.Dimension.int(size.height)
    if x < 0 || y < 0 || cw <= 0 || ch <= 0 || x.toLong + cw > pixels.getWidth || y.toLong + ch > pixels.getHeight then
      Left(Image.Problem.Region)
    else if !Image.PixelBudget.admits(size, budget.outputPixels) then Left(Image.Problem.Budget)
    else
      try
        val clipped = pixels.getSubimage(x, y, cw, ch)
        val scaled =
          if width == cw && height == ch then clipped
          else
            val kind =
              if clipped.getColorModel.hasAlpha then BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB
            val output = new BufferedImage(width, height, kind)
            val graphics = output.createGraphics()
            try
              graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
              graphics.drawRenderedImage(
                clipped,
                AffineTransform.getScaleInstance(width.toDouble / cw, height.toDouble / ch)
              )
            finally graphics.dispose()
            output
        val encoded = format match
          case Image.Format.Jpeg if scaled.getColorModel.hasAlpha =>
            val output = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
            val graphics = output.createGraphics()
            try
              graphics.setColor(Color.WHITE)
              graphics.fillRect(0, 0, width, height)
              graphics.drawRenderedImage(scaled, new AffineTransform())
            finally graphics.dispose()
            output
          case Image.Format.Jpeg | Image.Format.Png => scaled
        Image.encode(encoded, format, budget.outputBytes)
      catch case NonFatal(_) => Left(Image.Problem.Encoding)

object Image:
  enum Encoding derives CanEqual:
    case Jpeg, Png, Gif, Webp

  object Encoding:
    def sniff(bytes: Vector[Byte]): Option[Encoding] =
      def at(index: Int): Int = bytes.lift(index).fold(-1)(byte => byte & 0xff)
      if at(0) == 0xff && at(1) == 0xd8 then Some(Encoding.Jpeg)
      else if at(0) == 0x89 && at(1) == 'P' && at(2) == 'N' && at(3) == 'G' then Some(Encoding.Png)
      else if at(0) == 'G' && at(1) == 'I' && at(2) == 'F' then Some(Encoding.Gif)
      else if bytes.length >= 12 && bytes.slice(8, 12) == Vector[Byte]('W', 'E', 'B', 'P') then Some(Encoding.Webp)
      else None

  final case class Header(width: Header.Width, height: Header.Height)

  object Header:
    type Width = Width.T
    object Width extends Newtype[Int, Pure]:
      private[raster] def of(value: Int): Width = carry(value)
      def int(value: Width): Int = unwrap(value)

    type Height = Height.T
    object Height extends Newtype[Int, Pure]:
      private[raster] def of(value: Int): Height = carry(value)
      def int(value: Height): Int = unwrap(value)

    def measure(bytes: Vector[Byte]): Option[Header] =
      def unsigned(index: Int): Int = bytes(index) & 0xff
      def bigShort(index: Int): Int = (unsigned(index) << 8) | unsigned(index + 1)
      def littleShort(index: Int): Int = unsigned(index) | (unsigned(index + 1) << 8)
      def bigInt(index: Int): Int = (bigShort(index) << 16) | bigShort(index + 2)
      def dimensions(width: Int, height: Int): Header = Header(Width.of(width), Height.of(height))

      @tailrec def jpeg(offset: Int): Option[Header] =
        if offset.toLong + 9L >= bytes.length.toLong || unsigned(offset) != 0xff then None
        else
          val marker = unsigned(offset + 1)
          val length = bigShort(offset + 2)
          if length < 2 then None
          else if marker >= 0xc0 && marker <= 0xcf && marker != 0xc4 && marker != 0xc8 && marker != 0xcc then
            Some(dimensions(width = bigShort(offset + 7), height = bigShort(offset + 5)))
          else jpeg(offset + length + 2)

      if bytes.length >= 24 && unsigned(0) == 0x89 && bytes(1) == 'P' && bytes(2) == 'N' && bytes(3) == 'G' then
        Some(dimensions(width = bigInt(16), height = bigInt(20)))
      else if bytes.length >= 10 && bytes(0) == 'G' && bytes(1) == 'I' && bytes(2) == 'F' then
        Some(dimensions(width = littleShort(6), height = littleShort(8)))
      else if bytes.length >= 4 && unsigned(0) == 0xff && unsigned(1) == 0xd8 then jpeg(2)
      else None

  enum Problem derives CanEqual:
    case Corrupt, Unsupported, Budget, Region, Encoding

  enum Format derives CanEqual:
    case Jpeg, Png

  type Dimension = Dimension.T
  object Dimension extends Newtype[Int, Positive]:
    def int(value: Dimension): Int = unwrap(value)
    private[raster] def of(value: Int): Dimension =
      refine(value).fold(_ => throw new IllegalArgumentException("image dimension"), identity)

  type Coordinate = Coordinate.T
  object Coordinate extends Newtype[Int, Pure]:
    private[raster] def int(value: Coordinate): Int = unwrap(value)

  final case class Extent(width: Dimension, height: Dimension)
  final case class Crop(x: Coordinate, y: Coordinate, width: Dimension, height: Dimension)

  type PixelBudget = PixelBudget.T
  object PixelBudget extends Newtype[Long, Positive]:
    private[raster] def admits(size: Extent, limit: PixelBudget): Boolean =
      Dimension.int(size.width).toLong * Dimension.int(size.height) <= unwrap(limit)
    private[raster] def admits(width: Int, height: Int, limit: PixelBudget): Boolean =
      width > 0 && height > 0 && width.toLong * height <= unwrap(limit)

  type ByteBudget = ByteBudget.T
  object ByteBudget extends Newtype[Int, Positive]:
    private[raster] def int(value: ByteBudget): Int = unwrap(value)

  final case class Budget(
      inputBytes: ByteBudget,
      inputPixels: PixelBudget,
      outputPixels: PixelBudget,
      outputBytes: ByteBudget
  )

  def decode(bytes: ArraySeq[Byte], budget: Budget): Either[Problem, Image] =
    admitted(bytes, budget) { reader =>
      Option(reader.read(0)).map(image => new Image(image)).toRight(Problem.Corrupt)
    }

  def decode(bytes: ArraySeq[Byte], budget: Budget, crop: Crop): Either[Problem, Image] =
    admitted(bytes, budget) { reader =>
      val x = Coordinate.int(crop.x)
      val y = Coordinate.int(crop.y)
      val width = Dimension.int(crop.width)
      val height = Dimension.int(crop.height)
      if x < 0 || y < 0 || x.toLong + width > reader.getWidth(0) || y.toLong + height > reader.getHeight(0) then
        Left(Problem.Region)
      else
        val region = reader.getDefaultReadParam()
        region.setSourceRegion(new Rectangle(x, y, width, height))
        Option(reader.read(0, region)).map(image => new Image(image)).toRight(Problem.Corrupt)
    }

  def measure(bytes: ArraySeq[Byte], budget: Budget): Either[Problem, Extent] =
    admitted(bytes, budget) { reader =>
      Right(Extent(width = Dimension.of(reader.getWidth(0)), height = Dimension.of(reader.getHeight(0))))
    }

  private def admitted[A](bytes: ArraySeq[Byte], budget: Budget)(
      read: ImageReader => Either[Problem, A]
  ): Either[Problem, A] =
    if bytes.isEmpty then Left(Problem.Corrupt)
    else if bytes.size > ByteBudget.int(budget.inputBytes) then Left(Problem.Budget)
    else
      val content = ByteBuffer.allocate(bytes.size).array()
      val _ = bytes.copyToArray(content)
      val input = new MemoryCacheImageInputStream(new ByteArrayInputStream(content))
      try
        val readers = ImageIO.getImageReaders(input)
        if !readers.hasNext then Left(Problem.Unsupported)
        else
          val reader = readers.next()
          try
            reader.setInput(input, true, true)
            if !PixelBudget.admits(width = reader.getWidth(0), height = reader.getHeight(0), limit = budget.inputPixels)
            then Left(Problem.Budget)
            else read(reader)
          finally reader.dispose()
      catch case NonFatal(_) => Left(Problem.Corrupt)
      finally input.close()

  private def encode(image: BufferedImage, format: Format, limit: ByteBudget): Either[Problem, ArraySeq[Byte]] =
    var bytes = ByteBuffer.allocate(0)
    var used = 0
    var exceeded = false
    val output = new ImageOutputStreamImpl:
      private def reserve(count: Int): Unit =
        checkClosed()
        if count < 0 || streamPos + count > ByteBudget.int(limit) then
          exceeded = true
          throw new IOException("image output budget")
        val needed = (streamPos + count).toInt
        if needed > bytes.capacity() then
          val grown = ByteBuffer.allocate((bytes.capacity().toLong * 2).max(needed).min(ByteBudget.int(limit)).toInt)
          val _ = grown.put(bytes.position(0).limit(used))
          bytes = grown
        used = used.max(needed)
      override def write(value: Int): Unit =
        reserve(1)
        val _ = bytes.put(streamPos.toInt, value.toByte)
        streamPos += 1
        bitOffset = 0
      override def write(data: Array[Byte], offset: Int, count: Int): Unit =
        reserve(count)
        var index = 0
        while index < count do
          val _ = bytes.put(streamPos.toInt + index, data(offset + index))
          index += 1
        streamPos += count
        bitOffset = 0
      override def read(): Int =
        checkClosed()
        bitOffset = 0
        if streamPos >= used then -1
        else
          val result = bytes.get(streamPos.toInt) & 255
          streamPos += 1
          result
      override def read(data: Array[Byte]^, offset: Int, count: Int): Int =
        checkClosed()
        bitOffset = 0
        if count == 0 then 0
        else if streamPos >= used then -1
        else
          val available = count.min(used - streamPos.toInt)
          var index = 0
          while index < available do
            data(offset + index) = bytes.get(streamPos.toInt + index)
            index += 1
          streamPos += available
          available
    val writers = ImageIO.getImageWritersByFormatName(format match
      case Format.Jpeg => "JPEG"
      case Format.Png  => "PNG")
    if !writers.hasNext then
      output.close()
      Left(Problem.Unsupported)
    else
      val writer = writers.next()
      try
        writer.setOutput(output)
        writer.write(image)
        output.flush()
        val result = ByteBuffer.allocate(used).array()
        val _ = bytes.duplicate().position(0).get(result, 0, used)
        Right(ArraySeq.unsafeWrapArray(result))
      catch case NonFatal(_) => Left(if exceeded then Problem.Budget else Problem.Encoding)
      finally
        writer.dispose()
        output.close()
