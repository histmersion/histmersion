package com.histmersion
package util.basemap
import com.histmersion.util.problem.{External, Problem}

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

object Vp8l:

  private val AtStream: Problem.Where = Problem.Where("the VP8L stream")

  private val AtChunks: Problem.Where = Problem.Where("the chunks")
  export PmTiles.TileBytes as Bitstream

  final case class Image(width: Image.Width, height: Image.Height, pixels: Image.Pixels)

  object Image:
    type Pixels = Pixels.T
    object Pixels extends Newtype[Array[Int], Pure]

    type Width = Width.T
    object Width extends Newtype[Int, Pure]
    type Height = Height.T
    object Height extends Newtype[Int, Pure]

    extension (i: Image)
      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def isSquare: Boolean = i.width.value == i.height.value

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def decode(bytes: Bitstream): Either[Problem, Image] =
    val raw: Array[Byte] = bytes.value
    vp8lChunk(raw).flatMap { (off, len) =>
      try Right(Decoder(raw, off, off + len).image())
      catch
        case e: Vp8lError                      => Left(e.problem)
        case e: ArrayIndexOutOfBoundsException =>
          Left(
            Problem.Io.Damage.Unreadable(External.Reported.of(e)).in(Problem.Io.Format.WebP, AtStream)
          )
    }

  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  final private class Vp8lError(val problem: Problem) extends Exception(null, null, false, false):
    def this(flaw: Problem.Io.Flaw) =
      this(
        flaw.in(Problem.Io.Format.WebP, AtStream)
      )

  private[basemap] def vp8lChunk(b: Array[Byte]): Either[Problem, (Int, Int)] =
    def le32(i: Int) = (b(i) & 0xff) | (b(i + 1) & 0xff) << 8 | (b(i + 2) & 0xff) << 16 | (b(i + 3) & 0xff) << 24
    def tag(i: Int) = new String(b, i, 4, "US-ASCII")
    if b.length >= 5 && (b(0) & 0xff) == 0x2f then Right((0, b.length))
    else if b.length < 20 || tag(0) != "RIFF" || tag(8) != "WEBP" then
      Left(Problem.Io.Damage.Foreign.in(Problem.Io.Format.WebP, Problem.Where("the RIFF header")))
    else
      var i = 12
      var found: Either[Problem, (Int, Int)] =
        Left(
          Problem.Io.Variant.NoLossless.in(Problem.Io.Format.WebP, AtChunks)
        )
      var done = false
      while !done && i + 8 <= b.length do
        val t = tag(i)
        val n = le32(i + 4)
        if n < 0 || i + 8 + n > b.length then {
          found = Left(
            Problem.Io.Flaw.ChunkTruncated.in(Problem.Io.Format.WebP, AtChunks)
          );
          done = true
        } else if t == "VP8L" then { found = Right((i + 8, n)); done = true }
        else if t == "VP8 " then {
          found = Left(
            Problem.Io.Variant.LossyWebP.in(Problem.Io.Format.WebP, AtChunks)
          );
          done = true
        } else i += 8 + n + (n & 1)
      found

  final private[basemap] class Bits(b: Array[Byte], from: Int, until: Int):
    private var buf: Long = 0L
    private var nbits: Int = 0
    private var pos: Int = from

    private def fill(): Unit =
      while nbits <= 56 do
        val byte = if pos < until then b(pos) & 0xff else 0
        pos += 1
        buf |= byte.toLong << nbits
        nbits += 8

    def peek(n: Int): Int =
      if nbits < n then fill()
      (buf & ((1L << n) - 1)).toInt

    def skip(n: Int): Unit =
      buf >>>= n
      nbits -= n

    def read(n: Int): Int =
      if n == 0 then 0
      else
        val v = peek(n)
        skip(n)
        v

    def overrun: Boolean = pos - 8 > until

  final private[basemap] class Code(root: Array[Int], subs: Array[Array[Int]], subBits: Array[Int], val single: Int):
    def read(r: Bits): Int =
      if single >= 0 then single
      else
        val p = r.peek(15)
        val e = root(p & RootMask)
        if e >= 0 then
          r.skip(e & 0xf)
          e >>> 4
        else
          val k = -e - 1
          val s = subs(k)((p >>> Root) & ((1 << subBits(k)) - 1))
          if s < 0 then throw Vp8lError(Problem.Io.Flaw.PrefixInvalid)
          r.skip(s & 0xf)
          s >>> 4

  private val Root = 8
  private val RootMask = (1 << Root) - 1

  private def reverse(code: Int, len: Int): Int =
    var c = code
    var r = 0
    var i = 0
    while i < len do
      r = (r << 1) | (c & 1)
      c >>= 1
      i += 1
    r

  private[basemap] def build(lengths: Array[Int]): Either[Problem, Code] =
    val used = lengths.indices.filter(lengths(_) > 0)
    if used.isEmpty then Right(Code(Array.empty, Array.empty, Array.empty, single = 0))
    else if used.size == 1 then Right(Code(Array.empty, Array.empty, Array.empty, single = used.head))
    else
      val maxLen = used.map(lengths(_)).max
      if maxLen > 15 then
        Left(
          Problem.Io.Flaw.PrefixTooLong.in(Problem.Io.Format.WebP, AtStream)
        )
      else
        val count = new Array[Int](16)
        used.foreach(s => count(lengths(s)) += 1)
        val next = new Array[Int](16)
        var code = 0
        var l = 1
        while l <= 15 do
          code = (code + count(l - 1)) << 1
          next(l) = code
          l += 1
        val kraft = used.map(s => 1L << (15 - lengths(s))).sum
        if kraft != (1L << 15) then
          Left(
            Problem.Io.Flaw.PrefixIncomplete.in(Problem.Io.Format.WebP, AtStream)
          )
        else
          val root = Array.fill(1 << Root)(Int.MinValue)
          val subLen = scala.collection.mutable.HashMap.empty[Int, Int]
          val codes = used.map { s =>
            val len = lengths(s)
            val c = next(len)
            next(len) += 1
            (s, len, reverse(c, len))
          }
          codes.foreach { (_, len, rev) =>
            if len > Root then
              val p = rev & RootMask
              subLen(p) = math.max(subLen.getOrElse(p, 0), len - Root)
          }
          val prefixes = subLen.keys.toArray.sorted
          val subs = prefixes.map(p => Array.fill(1 << subLen(p))(-1))
          val subBits = prefixes.map(subLen(_))
          prefixes.zipWithIndex.foreach((p, k) => root(p) = -k - 1)
          codes.foreach { (s, len, rev) =>
            if len <= Root then
              var i = rev
              while i < (1 << Root) do
                root(i) = s << 4 | len
                i += 1 << len
            else
              val k = prefixes.indexOf(rev & RootMask)
              val bits = subBits(k)
              val rest = len - Root
              var i = rev >>> Root
              while i < (1 << bits) do
                subs(k)(i) = s << 4 | len
                i += 1 << rest
          }
          Right(Code(root, subs, subBits, single = -1))

  private val CodeLengthOrder = Array(17, 18, 0, 1, 2, 3, 4, 5, 16, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15)

  private val DistanceMap: Array[Int] = Array(0, 1, 1, 0, 1, 1, -1, 1, 0, 2, 2, 0, 1, 2, -1, 2, 2, 1, -2, 1, 2, 2, -2,
    2, 0, 3, 3, 0, 1, 3, -1, 3, 3, 1, -3, 1, 2, 3, -2, 3, 3, 2, -3, 2, 0, 4, 4, 0, 1, 4, -1, 4, 4, 1, -4, 1, 3, 3, -3,
    3, 2, 4, -2, 4, 4, 2, -4, 2, 0, 5, 3, 4, -3, 4, 4, 3, -4, 3, 5, 0, 1, 5, -1, 5, 5, 1, -5, 1, 2, 5, -2, 5, 5, 2, -5,
    2, 4, 4, -4, 4, 3, 5, -3, 5, 5, 3, -5, 3, 0, 6, 6, 0, 1, 6, -1, 6, 6, 1, -6, 1, 2, 6, -2, 6, 6, 2, -6, 2, 4, 5, -4,
    5, 5, 4, -5, 4, 3, 6, -3, 6, 6, 3, -6, 3, 0, 7, 7, 0, 1, 7, -1, 7, 5, 5, -5, 5, 7, 1, -7, 1, 4, 6, -4, 6, 6, 4, -6,
    4, 2, 7, -2, 7, 7, 2, -7, 2, 3, 7, -3, 7, 7, 3, -7, 3, 5, 6, -5, 6, 6, 5, -6, 5, 8, 0, 4, 7, -4, 7, 7, 4, -7, 4, 8,
    1, 8, 2, 6, 6, -6, 6, 8, 3, 5, 7, -5, 7, 7, 5, -7, 5, 8, 4, 6, 7, -6, 7, 7, 6, -7, 6, 8, 5, 7, 7, -7, 7, 8, 6, 8, 7)

  private[basemap] def distance(code: Int, width: Int): Int =
    if code > 120 then code - 120
    else
      val d = DistanceMap(2 * (code - 1)) + DistanceMap(2 * (code - 1) + 1) * width
      if d < 1 then 1 else d

  final private class Group(val green: Code, val red: Code, val blue: Code, val alpha: Code, val dist: Code)

  final private case class Transform(kind: Int, width: Int, bits: Int, data: Array[Int])

  final private class Decoder(b: Array[Byte], from: Int, until: Int):
    private val r = Bits(b, from, until)

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def image(): Image =
      if r.read(8) != 0x2f then throw Vp8lError(Problem.Io.Flaw.NotVp8l)
      val w = r.read(14) + 1
      val h = r.read(14) + 1
      val _ = r.read(1)
      if r.read(3) != 0 then
        throw Vp8lError(
          Problem.Io.Variant.Vp8lVersion.in(Problem.Io.Format.WebP, AtStream)
        )
      var width = w
      val transforms = scala.collection.mutable.ListBuffer.empty[Transform]
      var seen = Set.empty[Int]
      while r.read(1) == 1 do
        val kind = r.read(2)
        if seen(kind) then throw Vp8lError(Problem.Io.Flaw.TransformTwice)
        seen += kind
        kind match
          case 0 | 1 =>
            val bits = r.read(3) + 2
            val data = entropyImage(sub(width, bits), sub(h, bits), top = false)
            transforms += Transform(kind, width, bits, data)
          case 2 => transforms += Transform(kind, width, 0, Array.emptyIntArray)
          case _ =>
            val size = r.read(8) + 1
            val table = entropyImage(size, 1, top = false)
            var i = 1
            while i < size do
              table(i) = addPixels(table(i), table(i - 1))
              i += 1
            val bits = if size <= 2 then 3 else if size <= 4 then 2 else if size <= 16 then 1 else 0
            transforms += Transform(kind, width, bits, table)
            width = sub(width, bits)
      var px = entropyImage(width, h, top = true)
      transforms.reverseIterator.foreach(t => px = undo(t, px, h))
      if r.overrun then throw Vp8lError(Problem.Io.Flaw.StreamTruncated)
      Image(Image.Width(w), Image.Height(h), Image.Pixels(px))

    private def sub(size: Int, bits: Int): Int = (size + (1 << bits) - 1) >> bits

    private def entropyImage(w: Int, h: Int, top: Boolean): Array[Int] =
      val cacheBits = if r.read(1) == 1 then
        val c = r.read(4)
        if c < 1 || c > 11 then throw Vp8lError(Problem.Io.Flaw.CacheSize)
        c
      else 0
      val (metaBits, meta) =
        if top && r.read(1) == 1 then
          val bits = r.read(3) + 2
          (bits, entropyImage(sub(w, bits), sub(h, bits), top = false))
        else (0, Array.emptyIntArray)
      val groupCount = if meta.isEmpty then 1 else meta.iterator.map(m => (m >> 8) & 0xffff).max + 1
      val cacheSize = if cacheBits > 0 then 1 << cacheBits else 0
      val groups =
        Array.tabulate(groupCount)(_ => Group(code(256 + 24 + cacheSize), code(256), code(256), code(256), code(40)))
      pixels(w, h, groups, metaBits, meta, cacheBits)

    private def code(size: Int): Code =
      val lengths = new Array[Int](size)
      if r.read(1) == 1 then
        val two = r.read(1) == 1
        val first = r.read(if r.read(1) == 1 then 8 else 1)
        if first >= size then throw Vp8lError(Problem.Io.Flaw.SymbolOutside)
        lengths(first) = 1
        if two then
          val second = r.read(8)
          if second >= size then throw Vp8lError(Problem.Io.Flaw.SymbolOutside)
          lengths(second) = 1
        else lengths(first) = 0
        if two then build(lengths).fold(p => throw Vp8lError(p), identity)
        else Code(Array.empty, Array.empty, Array.empty, single = first)
      else
        val clLengths = new Array[Int](19)
        val n = r.read(4) + 4
        var i = 0
        while i < n do
          clLengths(CodeLengthOrder(i)) = r.read(3)
          i += 1
        val cl = build(clLengths).fold(p => throw Vp8lError(p), identity)
        var max =
          if r.read(1) == 1 then
            val nbits = 2 + 2 * r.read(3)
            val m = 2 + r.read(nbits)
            if m > size then throw Vp8lError(Problem.Io.Flaw.CodeLengthsOver)
            m
          else size
        var s = 0
        var prev = 8
        while s < size && max > 0 do
          max -= 1
          val c = cl.read(r)
          if c < 16 then
            lengths(s) = c
            if c != 0 then prev = c
            s += 1
          else
            val (repeat, value) = c match
              case 16 => (3 + r.read(2), prev)
              case 17 => (3 + r.read(3), 0)
              case _  => (11 + r.read(7), 0)
            if s + repeat > size then throw Vp8lError(Problem.Io.Flaw.CodeLengthsPast)
            var k = 0
            while k < repeat do
              lengths(s) = value
              s += 1
              k += 1
        build(lengths).fold(p => throw Vp8lError(p), identity)

    private def prefixValue(symbol: Int): Int =
      if symbol < 4 then symbol + 1
      else
        val extra = (symbol - 2) >> 1
        val offset = (2 + (symbol & 1)) << extra
        offset + r.read(extra) + 1

    private def pixels(
        w: Int,
        h: Int,
        groups: Array[Group],
        metaBits: Int,
        meta: Array[Int],
        cacheBits: Int
    ): Array[Int] =
      val out = new Array[Int](w * h)
      val cache = if cacheBits > 0 then new Array[Int](1 << cacheBits) else null
      val cacheShift = 32 - cacheBits
      val metaW = if metaBits > 0 then sub(w, metaBits) else 0
      val total = w * h
      var pos = 0
      var cached = 0
      def groupAt(p: Int): Group =
        if meta.isEmpty then groups(0)
        else
          val x = p % w
          val y = p / w
          groups((meta((y >> metaBits) * metaW + (x >> metaBits)) >> 8) & 0xffff)
      while pos < total do
        val g = groupAt(pos)
        val s = g.green.read(r)
        if s < 256 then
          val red = g.red.read(r)
          val blue = g.blue.read(r)
          val alpha = g.alpha.read(r)
          out(pos) = alpha << 24 | red << 16 | s << 8 | blue
          pos += 1
        else if s < 256 + 24 then
          val length = prefixValue(s - 256)
          val distCode = prefixValue(g.dist.read(r))
          val d = distance(distCode, w)
          if d > pos || pos + length > total then throw Vp8lError(Problem.Io.Flaw.ReferenceOutside)
          var k = 0
          while k < length do
            out(pos) = out(pos - d)
            pos += 1
            k += 1
        else
          if cache == null then throw Vp8lError(Problem.Io.Flaw.CacheWithout)
          val idx = s - 280
          if idx >= cache.length then throw Vp8lError(Problem.Io.Flaw.CacheIndexOutside)
          out(pos) = cache(idx)
          pos += 1
        if cache != null then
          while cached < pos do
            val c = out(cached)
            cache((0x1e35a7bd * c) >>> cacheShift) = c
            cached += 1
        if r.overrun then throw Vp8lError(Problem.Io.Flaw.StreamTruncated)
      out

    private def undo(t: Transform, px: Array[Int], h: Int): Array[Int] = t.kind match
      case 0 => predict(t, px, h); px
      case 1 => colour(t, px, h); px
      case 2 =>
        var i = 0
        while i < px.length do
          val p = px(i)
          val g = (p >> 8) & 0xff
          val red = (((p >> 16) & 0xff) + g) & 0xff
          val blue = ((p & 0xff) + g) & 0xff
          px(i) = (p & 0xff00ff00) | red << 16 | blue
          i += 1
        px
      case _ => unindex(t, px, h)

  private[basemap] def addPixels(a: Int, b: Int): Int =
    (((a & 0xff00ff00) + (b & 0xff00ff00)) & 0xff00ff00) | (((a & 0x00ff00ff) + (b & 0x00ff00ff)) & 0x00ff00ff)

  private[basemap] def average2(a: Int, b: Int): Int =
    (((a ^ b) & 0xfefefefe) >>> 1) + (a & b)

  private def ch(p: Int, s: Int): Int = (p >>> s) & 0xff

  private def clamp(v: Int): Int = if v < 0 then 0 else if v > 255 then 255 else v

  private[basemap] def select(l: Int, t: Int, tl: Int): Int =
    var pl = 0
    var pt = 0
    var s = 0
    while s < 32 do
      val p = ch(l, s) + ch(t, s) - ch(tl, s)
      pl += math.abs(p - ch(l, s))
      pt += math.abs(p - ch(t, s))
      s += 8
    if pl < pt then l else t

  private[basemap] def clampFull(a: Int, b: Int, c: Int): Int =
    var out = 0
    var s = 0
    while s < 32 do
      out |= clamp(ch(a, s) + ch(b, s) - ch(c, s)) << s
      s += 8
    out

  private[basemap] def clampHalf(a: Int, b: Int): Int =
    var out = 0
    var s = 0
    while s < 32 do
      val x = ch(a, s)
      out |= clamp(x + (x - ch(b, s)) / 2) << s
      s += 8
    out

  private[basemap] def predictor(m: Int, l: Int, t: Int, tr: Int, tl: Int): Int = m match
    case 0  => 0xff000000
    case 1  => l
    case 2  => t
    case 3  => tr
    case 4  => tl
    case 5  => average2(average2(l, tr), t)
    case 6  => average2(l, tl)
    case 7  => average2(l, t)
    case 8  => average2(tl, t)
    case 9  => average2(t, tr)
    case 10 => average2(average2(l, tl), average2(t, tr))
    case 11 => select(l, t, tl)
    case 12 => clampFull(l, t, tl)
    case 13 => clampHalf(average2(l, t), tl)
    case _  => 0xff000000

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  private def predict(t: Transform, px: Array[Int], h: Int): Unit =
    val w = t.width
    val bw = (w + (1 << t.bits) - 1) >> t.bits
    px(0) = addPixels(px(0), 0xff000000)
    var x = 1
    while x < w do
      px(x) = addPixels(px(x), px(x - 1))
      x += 1
    var y = 1
    while y < h do
      val row = y * w
      px(row) = addPixels(px(row), px(row - w))
      var x = 1
      while x < w do
        val i = row + x
        val m = (t.data((y >> t.bits) * bw + (x >> t.bits)) >> 8) & 0xf
        px(i) = addPixels(px(i), predictor(m, px(i - 1), px(i - w), px(i - w + 1), px(i - w - 1)))
        x += 1
      y += 1

  private def delta(t: Int, c: Int): Int = (t.toByte * c.toByte) >> 5

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  private def colour(t: Transform, px: Array[Int], h: Int): Unit =
    val w = t.width
    val bw = (w + (1 << t.bits) - 1) >> t.bits
    var y = 0
    while y < h do
      var x = 0
      while x < w do
        val e = t.data((y >> t.bits) * bw + (x >> t.bits))
        val greenToRed = e & 0xff
        val greenToBlue = (e >> 8) & 0xff
        val redToBlue = (e >> 16) & 0xff
        val i = y * w + x
        val p = px(i)
        val g = (p >> 8) & 0xff
        val red = (((p >> 16) & 0xff) + delta(greenToRed, g)) & 0xff
        val blue = ((p & 0xff) + delta(greenToBlue, g) + delta(redToBlue, red)) & 0xff
        px(i) = (p & 0xff00ff00) | red << 16 | blue
        x += 1
      y += 1

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  private def unindex(t: Transform, px: Array[Int], h: Int): Array[Int] =
    val w = t.width
    val packed = (w + (1 << t.bits) - 1) >> t.bits
    val out = new Array[Int](w * h)
    val perPixel = 8 >> t.bits
    val mask = (1 << perPixel) - 1
    var y = 0
    while y < h do
      var x = 0
      while x < w do
        val g = (px(y * packed + (x >> t.bits)) >> 8) & 0xff
        val idx = (g >> ((x & ((1 << t.bits) - 1)) * perPixel)) & mask
        out(y * w + x) = if idx < t.data.length then t.data(idx) else 0
        x += 1
      y += 1
    out
