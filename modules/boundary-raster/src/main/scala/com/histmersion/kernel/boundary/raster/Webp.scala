package com.histmersion
package kernel.boundary.raster

import scala.collection.mutable.ArrayBuffer
import scala.math.abs
import scala.util.boundary
import scala.util.boundary.break

object Webp:
  final private case class Prefix(single: Option[Int], codes: Vector[Map[Int, Int]], symbols: Int)
  final private case class Group(green: Prefix, red: Prefix, blue: Prefix, alpha: Prefix, distance: Prefix)

  private enum Transform:
    case Predictor(width: Int, bits: Int, modes: Vector[Int])
    case Colour(width: Int, bits: Int, coefficients: Vector[Int])
    case Green
    case Palette(width: Int, bits: Int, colours: Vector[Int])

  def recognises(bytes: Vector[Byte]): Boolean =
    bytes.size >= 12 && tag(bytes, 0) == "RIFF" && tag(bytes, 8) == "WEBP"

  def decode(bytes: Vector[Byte], budget: Raster.Budget): Either[Raster.Problem, Raster] = boundary:
    def reject(problem: Raster.Problem): Nothing = break(Left(problem))
    if !recognises(bytes) then reject(Raster.Problem.Signature)
    val length = little(bytes, 4) + 8L
    if length > bytes.size.toLong then reject(Raster.Problem.Truncated)
    if length < bytes.size.toLong then reject(Raster.Problem.Trailing)
    var cursor = 12
    var payload: Option[(Int, Int)] = None
    var canvas: Option[(Int, Int)] = None
    while cursor < bytes.size do
      if bytes.size - cursor < 8 then reject(Raster.Problem.Truncated)
      val kind = tag(bytes, cursor)
      val size = little(bytes, cursor + 4)
      val end = cursor.toLong + 8L + size
      val padded = end + (size & 1L)
      if padded > bytes.size.toLong then reject(Raster.Problem.Truncated)
      if kind == "ANIM" || kind == "ANMF" || kind == "VP8 " then reject(Raster.Problem.Unsupported)
      if kind == "VP8X" then
        if size != 10L || canvas.isDefined then reject(Raster.Problem.Header)
        val flags = bytes(cursor + 8).toInt & 255
        if (flags & 2) != 0 then reject(Raster.Problem.Unsupported)
        if (flags & 0xc1) != 0 || bytes.slice(cursor + 9, cursor + 12).exists(_ != 0) then reject(Raster.Problem.Header)
        val width = (little(bytes, cursor + 12) & 0xffffffL).toInt + 1
        val height = ((bytes(cursor + 15).toInt & 255) | ((bytes(cursor + 16).toInt & 255) << 8) |
          ((bytes(cursor + 17).toInt & 255) << 16)) + 1
        canvas = Some((width, height))
      if kind == "VP8L" then
        if payload.isDefined then reject(Raster.Problem.Layout)
        payload = Some((cursor + 8, end.toInt))
      cursor = padded.toInt
    val (start, end) = payload.getOrElse(reject(Raster.Problem.Unsupported))
    if end - start < 5 then reject(Raster.Problem.Truncated)
    if bytes(start) != 0x2f.toByte then reject(Raster.Problem.Signature)
    var bit = (start.toLong + 1L) * 8L
    val bitLimit = end.toLong * 8L
    def read(count: Int): Int =
      if count < 0 || count > 24 || bit + count.toLong > bitLimit then reject(Raster.Problem.Truncated)
      var value = 0
      var shift = 0
      while shift < count do
        value |= (((bytes((bit >>> 3).toInt).toInt & 255) >>> (bit & 7L).toInt) & 1) << shift
        bit += 1L
        shift += 1
      value
    val width = read(14) + 1
    val height = read(14) + 1
    val _ = read(1)
    if read(3) != 0 then reject(Raster.Problem.Unsupported)
    if canvas.exists((w, h) => w != width || h != height) then reject(Raster.Problem.Dimensions)
    if !Raster.Budget.admits(width = width, height = height, budget = budget) then reject(Raster.Problem.BudgetExceeded)
    val distanceMap = distances

    def prefix(lengths: Vector[Int]): Prefix =
      val counts = Array.fill(16)(0)
      lengths.foreach { length =>
        if length < 0 || length > 15 then reject(Raster.Problem.Layout)
        if length > 0 then counts(length) += 1
      }
      val nonzero = lengths.count(_ > 0)
      if nonzero == 0 then reject(Raster.Problem.Layout)
      if nonzero == 1 then
        if !lengths.contains(1) then reject(Raster.Problem.Layout)
        Prefix(Some(lengths.indexWhere(_ > 0)), Vector.empty, nonzero)
      else
        var space = 1
        var length = 1
        while length <= 15 do
          space = space * 2 - counts(length)
          if space < 0 then reject(Raster.Problem.Layout)
          length += 1
        if space != 0 then reject(Raster.Problem.Layout)
        val next = Array.fill(16)(0)
        var code = 0
        length = 1
        while length <= 15 do
          code = (code + counts(length - 1)) << 1
          next(length) = code
          length += 1
        val codes = Array.fill(16)(Map.empty[Int, Int])
        lengths.zipWithIndex.foreach { (length, symbol) =>
          if length > 0 then
            codes(length) = codes(length).updated(next(length), symbol)
            next(length) += 1
        }
        Prefix(None, codes.toVector, nonzero)

    def symbol(tree: Prefix): Int = tree.single.getOrElse {
      var length = 1
      var code = 0
      var found: Option[Int] = None
      while length <= 15 && found.isEmpty do
        code = (code << 1) | read(1)
        found = tree.codes(length).get(code)
        length += 1
      found.getOrElse(reject(Raster.Problem.Layout))
    }

    def tree(alphabet: Int): Prefix =
      val lengths = Array.fill(alphabet)(0)
      if read(1) == 1 then
        val count = read(1) + 1
        val first = read(1 + 7 * read(1))
        if first >= alphabet then reject(Raster.Problem.Layout)
        lengths(first) = 1
        if count == 2 then
          val second = read(8)
          if second >= alphabet then reject(Raster.Problem.Layout)
          lengths(second) = 1
      else
        val order = Vector(17, 18, 0, 1, 2, 3, 4, 5, 16, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15)
        val count = read(4) + 4
        val codeLengths = Array.fill(19)(0)
        var index = 0
        while index < count do
          codeLengths(order(index)) = read(3)
          index += 1
        val codeTree = prefix(codeLengths.toVector)
        val maximum = if read(1) == 0 then alphabet else read(2 + 2 * read(3)) + 2
        if maximum > alphabet then reject(Raster.Problem.Layout)
        var tokens = 0
        var at = 0
        var previous = 8
        while at < alphabet && tokens < maximum do
          val value = symbol(codeTree)
          tokens += 1
          if value < 16 then
            lengths(at) = value
            if value != 0 then previous = value
            at += 1
          else
            val repetitions = value match
              case 16 => read(2) + 3
              case 17 => read(3) + 3
              case 18 => read(7) + 11
              case _  => reject(Raster.Problem.Layout)
            if repetitions > alphabet - at then reject(Raster.Problem.Layout)
            val repeated = if value == 16 then previous else 0
            var remaining = repetitions
            while remaining > 0 do
              lengths(at) = repeated
              at += 1
              remaining -= 1
      prefix(lengths.toVector)

    def integer(code: Int): Int =
      if code < 4 then code + 1
      else
        val extra = (code - 2) >>> 1
        ((2 + (code & 1)) << extra) + read(extra) + 1

    def image(width: Int, height: Int, main: Boolean): Vector[Int] =
      if !Raster.Budget.admits(width = width, height = height, budget = budget) && width * height > 256 then
        reject(Raster.Problem.BudgetExceeded)
      val cacheEnabled = read(1) == 1
      val cacheBits = if cacheEnabled then read(4) else 0
      if cacheEnabled && (cacheBits < 1 || cacheBits > 11) then reject(Raster.Problem.Layout)
      val cacheSize = if cacheBits == 0 then 0 else 1 << cacheBits
      val cache = Array.fill(cacheSize)(0)
      val entropy = if main && read(1) == 1 then
        val bits = read(3) + 2
        val columns = subsize(size = width, bits = bits)
        Some((bits, columns, image(width = columns, height = subsize(size = height, bits = bits), main = false)))
      else None
      val groupIds = entropy.map(_._3.map(pixel => (pixel >>> 8) & 0xffff)).getOrElse(Vector(0))
      val wanted = groupIds.toSet
      val count = groupIds.max + 1
      val groups = Map.newBuilder[Int, Group]
      var retained = 0
      var group = 0
      while group < count do
        val green = tree(280 + cacheSize)
        val red = tree(256)
        val blue = tree(256)
        val alpha = tree(256)
        val distance = tree(40)
        if wanted.contains(group) then
          retained += green.symbols + red.symbols + blue.symbols + alpha.symbols + distance.symbols
          if retained > 256 && !Raster.Budget.admits(width = (retained - 256 + 31) / 32, height = 1, budget = budget)
          then reject(Raster.Problem.BudgetExceeded)
          val _ = groups += ((group, Group(green = green, red = red, blue = blue, alpha = alpha, distance = distance)))
        group += 1
      val books = groups.result()
      val output = Array.fill(width * height)(0)
      var at = 0
      def append(pixel: Int): Unit =
        if at >= output.length then reject(Raster.Problem.Layout)
        output(at) = pixel
        at += 1
        if cacheBits != 0 then cache((0x1e35a7bd * pixel) >>> (32 - cacheBits)) = pixel
      while at < output.length do
        val id = entropy.fold(0) { (bits, columns, pixels) =>
          (pixels((at / width >>> bits) * columns + (at % width >>> bits)) >>> 8) & 0xffff
        }
        val codes = books.getOrElse(id, reject(Raster.Problem.Layout))
        val green = symbol(codes.green)
        if green < 256 then
          val red = symbol(codes.red)
          val blue = symbol(codes.blue)
          val alpha = symbol(codes.alpha)
          append((alpha << 24) | (red << 16) | (green << 8) | blue)
        else if green < 280 then
          val length = integer(green - 256)
          val encodedDistance = integer(symbol(codes.distance))
          val distance = if encodedDistance > 120 then encodedDistance - 120
          else
            val (x, y) = distanceMap(encodedDistance - 1)
            (x + y * width).max(1)
          if distance > at || length > output.length - at then reject(Raster.Problem.Layout)
          var left = length
          while left > 0 do
            append(output(at - distance))
            left -= 1
        else
          val index = green - 280
          if index >= cache.length then reject(Raster.Problem.Layout)
          append(cache(index))
      output.toVector

    val transforms = ArrayBuffer.empty[Transform]
    var transformedWidth = width
    var used = Set.empty[Int]
    while read(1) == 1 do
      val kind = read(2)
      if used.contains(kind) then reject(Raster.Problem.Layout)
      used += kind
      kind match
        case 0 | 1 =>
          val bits = read(3) + 2
          val columns = subsize(size = transformedWidth, bits = bits)
          val data = image(width = columns, height = subsize(size = height, bits = bits), main = false)
          if kind == 0 then
            if data.exists(pixel => ((pixel >>> 8) & 255) > 13) then reject(Raster.Problem.Layout)
            transforms += Transform.Predictor(width = transformedWidth, bits = bits, modes = data)
          else transforms += Transform.Colour(width = transformedWidth, bits = bits, coefficients = data)
        case 2 => transforms += Transform.Green
        case 3 =>
          val count = read(8) + 1
          val delta = image(width = count, height = 1, main = false)
          val colours = ArrayBuffer.empty[Int]
          var previous = 0
          delta.foreach { pixel =>
            previous = add(a = previous, b = pixel)
            colours += previous
          }
          val bits = if count <= 2 then 3 else if count <= 4 then 2 else if count <= 16 then 1 else 0
          transforms += Transform.Palette(width = transformedWidth, bits = bits, colours = colours.toVector)
          transformedWidth = subsize(size = transformedWidth, bits = bits)
        case _ => reject(Raster.Problem.Layout)
    var pixels = image(width = transformedWidth, height = height, main = true)
    transforms.reverseIterator.foreach {
      case Transform.Green =>
        pixels = pixels.map { pixel =>
          val green = (pixel >>> 8) & 255
          (pixel & 0xff00ff00) | ((((pixel >>> 16) + green) & 255) << 16) | ((pixel + green) & 255)
        }
      case Transform.Palette(originalWidth, bits, colours) =>
        val packedWidth = subsize(size = originalWidth, bits = bits)
        val perPixel = 1 << bits
        val componentBits = 8 >>> bits
        val mask = (1 << componentBits) - 1
        val packed = pixels
        pixels = Vector.tabulate(originalWidth * height) { index =>
          val x = index % originalWidth
          val value = packed(index / originalWidth * packedWidth + (x >>> bits))
          val colour = ((value >>> 8) >>> ((x % perPixel) * componentBits)) & mask
          colours.lift(colour).getOrElse(0)
        }
      case Transform.Colour(originalWidth, bits, coefficients) =>
        val columns = subsize(size = originalWidth, bits = bits)
        pixels = pixels.zipWithIndex.map { (pixel, index) =>
          val coefficient = coefficients((index / originalWidth >>> bits) * columns + (index % originalWidth >>> bits))
          val green = (pixel >>> 8) & 255
          val red = (((pixel >>> 16) & 255) + colourDelta(coefficient = coefficient & 255, value = green)) & 255
          val blue = ((pixel & 255) + colourDelta(coefficient = (coefficient >>> 8) & 255, value = green) + colourDelta(
            coefficient = (coefficient >>> 16) & 255,
            value = red
          )) & 255
          (pixel & 0xff00ff00) | (red << 16) | blue
        }
      case Transform.Predictor(originalWidth, bits, modes) =>
        val decoded = pixels.toArray
        val columns = subsize(size = originalWidth, bits = bits)
        var index = 0
        while index < decoded.length do
          val x = index % originalWidth
          val y = index / originalWidth
          val predicted =
            if index == 0 then 0xff000000
            else if y == 0 then decoded(index - 1)
            else if x == 0 then decoded(index - originalWidth)
            else
              val left = decoded(index - 1)
              val top = decoded(index - originalWidth)
              val topLeft = decoded(index - originalWidth - 1)
              val topRight =
                if x + 1 == originalWidth then decoded(y * originalWidth) else decoded(index - originalWidth + 1)
              val mode = (modes((y >>> bits) * columns + (x >>> bits)) >>> 8) & 255
              predict(mode = mode, left = left, top = top, topLeft = topLeft, topRight = topRight)
          decoded(index) = add(a = decoded(index), b = predicted)
          index += 1
        pixels = decoded.toVector
    }
    Raster.from(width = width, height = height, pixels = pixels.map(Raster.Pixel.argb), budget = budget)

  private def tag(bytes: Vector[Byte], offset: Int): String =
    bytes.slice(offset, offset + 4).map(byte => (byte.toInt & 255).toChar).mkString

  private def little(bytes: Vector[Byte], offset: Int): Long =
    (0 until 4).map(index => (bytes(offset + index).toLong & 255L) << (index * 8)).sum

  private def subsize(size: Int, bits: Int): Int = (size + (1 << bits) - 1) >>> bits

  private def add(a: Int, b: Int): Int =
    val rb = ((a & 0x00ff00ff) + (b & 0x00ff00ff)) & 0x00ff00ff
    val ag = (((a >>> 8) & 0x00ff00ff) + ((b >>> 8) & 0x00ff00ff)) & 0x00ff00ff
    rb | (ag << 8)

  private def average(a: Int, b: Int): Int = (a & b) + (((a ^ b) & 0xfefefefe) >>> 1)

  private def colourDelta(coefficient: Int, value: Int): Int =
    val signedCoefficient = if coefficient < 128 then coefficient else coefficient - 256
    val signedValue = if value < 128 then value else value - 256
    (signedCoefficient * signedValue) >> 5

  private def channels(a: Int, b: Int, c: Int, half: Boolean): Int =
    (0 until 4)
      .map { component =>
        val shift = component * 8
        val x = (a >>> shift) & 255
        val y = (b >>> shift) & 255
        val z = (c >>> shift) & 255
        val value = if half then x + (x - y) / 2 else x + y - z
        value.max(0).min(255) << shift
      }
      .reduce(_ | _)

  private def predict(mode: Int, left: Int, top: Int, topLeft: Int, topRight: Int): Int = mode match
    case 0  => 0xff000000
    case 1  => left
    case 2  => top
    case 3  => topRight
    case 4  => topLeft
    case 5  => average(a = average(a = left, b = topRight), b = top)
    case 6  => average(a = left, b = topLeft)
    case 7  => average(a = left, b = top)
    case 8  => average(a = topLeft, b = top)
    case 9  => average(a = top, b = topRight)
    case 10 => average(a = average(a = left, b = topLeft), b = average(a = top, b = topRight))
    case 11 =>
      val distances = (0 until 4).map { component =>
        val shift = component * 8
        val l = (left >>> shift) & 255
        val t = (top >>> shift) & 255
        val tl = (topLeft >>> shift) & 255
        (abs(t - tl), abs(l - tl))
      }
      if distances.map(_._1).sum < distances.map(_._2).sum then left else top
    case 12 => channels(a = left, b = top, c = topLeft, half = false)
    case 13 => channels(a = average(a = left, b = top), b = topLeft, c = 0, half = true)
    case _  => 0

  private def distances: Vector[(Int, Int)] = Vector(
    (0, 1),
    (1, 0),
    (1, 1),
    (-1, 1),
    (0, 2),
    (2, 0),
    (1, 2),
    (-1, 2),
    (2, 1),
    (-2, 1),
    (2, 2),
    (-2, 2),
    (0, 3),
    (3, 0),
    (1, 3),
    (-1, 3),
    (3, 1),
    (-3, 1),
    (2, 3),
    (-2, 3),
    (3, 2),
    (-3, 2),
    (0, 4),
    (4, 0),
    (1, 4),
    (-1, 4),
    (4, 1),
    (-4, 1),
    (3, 3),
    (-3, 3),
    (2, 4),
    (-2, 4),
    (4, 2),
    (-4, 2),
    (0, 5),
    (3, 4),
    (-3, 4),
    (4, 3),
    (-4, 3),
    (5, 0),
    (1, 5),
    (-1, 5),
    (5, 1),
    (-5, 1),
    (2, 5),
    (-2, 5),
    (5, 2),
    (-5, 2),
    (4, 4),
    (-4, 4),
    (3, 5),
    (-3, 5),
    (5, 3),
    (-5, 3),
    (0, 6),
    (6, 0),
    (1, 6),
    (-1, 6),
    (6, 1),
    (-6, 1),
    (2, 6),
    (-2, 6),
    (6, 2),
    (-6, 2),
    (4, 5),
    (-4, 5),
    (5, 4),
    (-5, 4),
    (3, 6),
    (-3, 6),
    (6, 3),
    (-6, 3),
    (0, 7),
    (7, 0),
    (1, 7),
    (-1, 7),
    (5, 5),
    (-5, 5),
    (7, 1),
    (-7, 1),
    (4, 6),
    (-4, 6),
    (6, 4),
    (-6, 4),
    (2, 7),
    (-2, 7),
    (7, 2),
    (-7, 2),
    (3, 7),
    (-3, 7),
    (7, 3),
    (-7, 3),
    (5, 6),
    (-5, 6),
    (6, 5),
    (-6, 5),
    (8, 0),
    (4, 7),
    (-4, 7),
    (7, 4),
    (-7, 4),
    (8, 1),
    (8, 2),
    (6, 6),
    (-6, 6),
    (8, 3),
    (5, 7),
    (-5, 7),
    (7, 5),
    (-7, 5),
    (8, 4),
    (6, 7),
    (-6, 7),
    (7, 6),
    (-7, 6),
    (8, 5),
    (7, 7),
    (-7, 7),
    (8, 6),
    (8, 7)
  )
