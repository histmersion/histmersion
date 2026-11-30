package com.histmersion
package util.basemap
import com.histmersion.util.json.RawJson
import hearth.kindlings.jsoniterjson.Json
import com.histmersion.util.problem.{External, Problem}

import java.io.{ByteArrayInputStream, ByteArrayOutputStream}
import java.nio.{ByteBuffer, ByteOrder}
import java.nio.charset.StandardCharsets
import java.util.zip.{GZIPInputStream, GZIPOutputStream}
import scala.util.Using
import com.histmersion.{ByteCount, ByteOffset}
import com.histmersion.util.storage.{Blob, RandomReader}
import java.util.concurrent.ConcurrentHashMap
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.TwoCases

@tolerated(LintRule.FileSystem, "pending G23 (files only through util.storage)")
object PmTiles:

  private val AtHeader: Problem.Where = Problem.Where("the header")

  private val AtDirectory: Problem.Where = Problem.Where("a directory")
  type ByteLength = ByteLength.T
  object ByteLength extends Newtype[Int, Pure]
  type CompressedBytes = CompressedBytes.T
  object CompressedBytes extends Newtype[Array[Byte], Pure]:
    extension (bytes: CompressedBytes) def asStored: TileBytes = TileBytes(bytes.value)
  type HeaderBytes = HeaderBytes.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object HeaderBytes extends Newtype[Array[Byte], Pure]
  type PlainBytes = PlainBytes.T
  object PlainBytes extends Newtype[Array[Byte], Pure]
  type TileBytes = TileBytes.T
  object TileBytes extends Newtype[Array[Byte], Pure]:
    extension (bytes: TileBytes)
      def asCompressed: CompressedBytes = CompressedBytes(bytes.value)
      def asPlain: PlainBytes = PlainBytes(bytes.value)
  type TileColumn = TileColumn.T
  object TileColumn extends Newtype[Long, Pure]
  type TileRow = TileRow.T
  object TileRow extends Newtype[Long, Pure]
  type Zoom = Zoom.T
  object Zoom extends Newtype[Int, Pure]

  val HeaderLength = 127

  val RootBytes = 16384

  enum Compression(val code: Compression.Code) derives CanEqual:
    case Unknown extends Compression(Compression.Code(0))
    case None extends Compression(Compression.Code(1))
    case Gzip extends Compression(Compression.Code(2))
    case Brotli extends Compression(Compression.Code(3))
    case Zstd extends Compression(Compression.Code(4))

  object Compression:
    type Code = Code.T
    object Code extends Newtype[Int, Pure]

    def of(code: Code): Compression = values.find(_.code == code).getOrElse(Unknown)

  enum TileType(val code: TileType.Code, val mime: TileType.Mime) derives CanEqual:
    case Unknown extends TileType(TileType.Code(0), TileType.Mime("application/octet-stream"))
    case Mvt extends TileType(TileType.Code(1), TileType.Mime("application/vnd.mapbox-vector-tile"))
    case Png extends TileType(TileType.Code(2), TileType.Mime("image/png"))
    case Jpeg extends TileType(TileType.Code(3), TileType.Mime("image/jpeg"))
    case Webp extends TileType(TileType.Code(4), TileType.Mime("image/webp"))
    case Avif extends TileType(TileType.Code(5), TileType.Mime("image/avif"))

  object TileType:
    type Code = Code.T
    object Code extends Newtype[Int, Pure]
    type Mime = Mime.T
    object Mime extends Newtype[String, Pure]

    def of(code: Code): TileType = values.find(_.code == code).getOrElse(Unknown)

  final case class Header(
      rootOffset: Header.RootOffset,
      rootLength: Header.RootLength,
      metadataOffset: Header.MetadataOffset,
      metadataLength: Header.MetadataLength,
      leafOffset: Header.LeafOffset,
      leafLength: Header.LeafLength,
      dataOffset: Header.DataOffset,
      dataLength: Header.DataLength,
      addressedTiles: Header.AddressedTiles,
      tileEntries: Header.TileEntries,
      tileContents: Header.TileContents,
      clustered: Header.Clustered,
      internalCompression: Compression,
      tileCompression: Compression,
      tileType: TileType,
      minZoom: Header.MinZoom,
      maxZoom: Header.MaxZoom,
      minLon: Header.MinLon,
      minLat: Header.MinLat,
      maxLon: Header.MaxLon,
      maxLat: Header.MaxLat,
      centerZoom: Header.CenterZoom,
      centerLon: Header.CenterLon,
      centerLat: Header.CenterLat
  )

  object Header:
    @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
    type RootOffset = ByteOffset
    val RootOffset: ByteOffset.type = ByteOffset
    @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
    type RootLength = ByteCount
    val RootLength: ByteCount.type = ByteCount
    @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
    type MetadataOffset = ByteOffset
    val MetadataOffset: ByteOffset.type = ByteOffset
    @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
    type MetadataLength = ByteCount
    val MetadataLength: ByteCount.type = ByteCount
    @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
    type LeafOffset = ByteOffset
    val LeafOffset: ByteOffset.type = ByteOffset
    @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
    type LeafLength = ByteCount
    val LeafLength: ByteCount.type = ByteCount
    @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
    type DataOffset = ByteOffset
    val DataOffset: ByteOffset.type = ByteOffset
    @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
    type DataLength = ByteCount
    val DataLength: ByteCount.type = ByteCount
    type AddressedTiles = AddressedTiles.T
    object AddressedTiles extends Newtype[Long, Pure]
    type TileEntries = TileEntries.T
    object TileEntries extends Newtype[Long, Pure]
    type TileContents = TileContents.T
    object TileContents extends Newtype[Long, Pure]
    enum Clustered derives CanEqual:
      case Clustered, Unclustered
    object Clustered extends TwoCases[Clustered]:
      extension (clustered: Clustered) def clustered: Boolean = clustered == Clustered
    export PmTiles.{Zoom as MaxZoom, Zoom as MinZoom}
    type MinLon = MinLon.T
    object MinLon extends Newtype[Double, Pure]
    type MinLat = MinLat.T
    object MinLat extends Newtype[Double, Pure]
    type MaxLon = MaxLon.T
    object MaxLon extends Newtype[Double, Pure]
    type MaxLat = MaxLat.T
    object MaxLat extends Newtype[Double, Pure]
    export PmTiles.Zoom as CenterZoom
    type CenterLon = CenterLon.T
    object CenterLon extends Newtype[Double, Pure]
    type CenterLat = CenterLat.T
    object CenterLat extends Newtype[Double, Pure]

  final case class Entry(tileId: Entry.TileId, offset: Entry.Offset, length: Entry.Length, runLength: Entry.RunLength):
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def isLeaf: Boolean = runLength.value == 0

  object Entry:

    type TileId = TileId.T
    object TileId extends Newtype[Long, Pure]
    @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
    type Offset = ByteOffset
    val Offset: ByteOffset.type = ByteOffset
    type Length = Length.T
    object Length extends Newtype[Int, Pure]
    type RunLength = RunLength.T
    object RunLength extends Newtype[Int, Pure]

  private val Magic = "PMTiles".getBytes(StandardCharsets.US_ASCII)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def parseHeader(b: HeaderBytes): Either[Problem, Header] =
    val a: Array[Byte] = b.value
    if a.length < HeaderLength then
      Left(
        Problem.Io.Damage
          .Bytes(Problem.Count(HeaderLength.toLong), Problem.Count(a.length.toLong))
          .in(Problem.Io.Format.PmTiles, AtHeader)
      )
    else if !a.take(7).sameElements(Magic) then Left(Problem.Io.Damage.Foreign.in(Problem.Io.Format.PmTiles, AtHeader))
    else if a(7) != 3 then
      Left(
        Problem.Io.Variant
          .SpecVersion(Problem.Count(a(7).toLong), Problem.Count(3L))
          .in(Problem.Io.Format.PmTiles, AtHeader)
      )
    else
      val bb = ByteBuffer.wrap(a).order(ByteOrder.LITTLE_ENDIAN)
      def l(at: Int) = bb.getLong(at)
      def e7(at: Int) = bb.getInt(at) / 1e7
      def u8(at: Int) = a(at) & 0xff
      def offset(at: Int): Either[Problem, ByteOffset] =
        ByteOffset
          .either(l(at))
          .left
          .map(_ =>
            Problem.Io.Flaw
              .NegativeAt(Problem.Io.Quantity.Offset, Problem.Count(at.toLong))
              .in(Problem.Io.Format.PmTiles, AtHeader)
          )
      def count(at: Int): Either[Problem, ByteCount] =
        ByteCount
          .either(l(at))
          .left
          .map(_ =>
            Problem.Io.Flaw
              .NegativeAt(Problem.Io.Quantity.Length, Problem.Count(at.toLong))
              .in(Problem.Io.Format.PmTiles, AtHeader)
          )
      for
        rootOffset <- offset(8)
        rootLength <- count(16)
        metadataOffset <- offset(24)
        metadataLength <- count(32)
        leafOffset <- offset(40)
        leafLength <- count(48)
        dataOffset <- offset(56)
        dataLength <- count(64)
      yield Header(
        rootOffset,
        rootLength,
        metadataOffset,
        metadataLength,
        leafOffset,
        leafLength,
        dataOffset,
        dataLength,
        Header.AddressedTiles(l(72)),
        Header.TileEntries(l(80)),
        Header.TileContents(l(88)),
        (if u8(96) == 1 then Header.Clustered.Clustered else Header.Clustered.Unclustered),
        Compression.of(Compression.Code(u8(97))),
        Compression.of(Compression.Code(u8(98))),
        TileType.of(TileType.Code(u8(99))),
        Header.MinZoom(u8(100)),
        Header.MaxZoom(u8(101)),
        Header.MinLon(e7(102)),
        Header.MinLat(e7(106)),
        Header.MaxLon(e7(110)),
        Header.MaxLat(e7(114)),
        Header.CenterZoom(u8(118)),
        Header.CenterLon(e7(119)),
        Header.CenterLat(e7(123))
      )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def encodeHeader(h: Header): HeaderBytes =
    val bb = ByteBuffer.allocate(HeaderLength).order(ByteOrder.LITTLE_ENDIAN)
    bb.put(Magic).put(3.toByte)
    List[Long](
      h.rootOffset.value,
      h.rootLength.value,
      h.metadataOffset.value,
      h.metadataLength.value,
      h.leafOffset.value,
      h.leafLength.value,
      h.dataOffset.value,
      h.dataLength.value,
      h.addressedTiles.value,
      h.tileEntries.value,
      h.tileContents.value
    ).foreach(bb.putLong)
    bb.put((if h.clustered.clustered then 1 else 0).toByte)
      .put(h.internalCompression.code.value.toByte)
      .put(h.tileCompression.code.value.toByte)
      .put(h.tileType.code.value.toByte)
      .put(h.minZoom.value.toByte)
      .put(h.maxZoom.value.toByte)
    def e7(d: Double) = bb.putInt(math.round(d * 1e7).toInt)
    e7(h.minLon.value); e7(h.minLat.value); e7(h.maxLon.value); e7(h.maxLat.value)
    bb.put(h.centerZoom.value.toByte)
    e7(h.centerLon.value); e7(h.centerLat.value)
    HeaderBytes(bb.array())

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def zoomBase(z: Zoom): Entry.TileId = Entry.TileId(((1L << (2 * z.value)) - 1) / 3)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def tileId(z: Zoom, x: TileColumn, y: TileRow): Entry.TileId =
    val zv: Int = z.value
    val xv: Long = x.value
    val yv: Long = y.value
    require(zv >= 0 && zv <= 26, s"zoom $zv out of range")
    val n = 1L << zv
    require(xv >= 0 && xv < n && yv >= 0 && yv < n, s"tile $zv/$xv/$yv out of range")
    var tx = xv
    var ty = yv
    var d = 0L
    var s = n >> 1
    while s > 0 do
      val rx = if (tx & s) != 0 then 1L else 0L
      val ry = if (ty & s) != 0 then 1L else 0L
      d += s * s * ((3L * rx) ^ ry)
      if ry == 0 then
        if rx == 1 then
          tx = s - 1 - tx
          ty = s - 1 - ty
        val t = tx
        tx = ty
        ty = t
      s >>= 1
    Entry.TileId(zoomBase(z).value + d)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def zxy(id: Entry.TileId): (Zoom, TileColumn, TileRow) =
    val idv: Long = id.value
    var z = 0
    while zoomBase(Zoom(z + 1)).value <= idv do z += 1
    val n = 1L << z
    var t: Long = idv - zoomBase(Zoom(z)).value
    var tx = 0L
    var ty = 0L
    var s = 1L
    while s < n do
      val rx = 1L & (t / 2)
      val ry = 1L & (t ^ rx)
      if ry == 0 then
        if rx == 1 then
          tx = s - 1 - tx
          ty = s - 1 - ty
        val tmp = tx
        tx = ty
        ty = tmp
      tx += s * rx
      ty += s * ry
      t /= 4
      s <<= 1
    (Zoom(z), TileColumn(tx), TileRow(ty))

  private def writeVarint(out: ByteArrayOutputStream, v: Long): Unit =
    var x = v
    while (x & ~0x7fL) != 0 do
      out.write(((x & 0x7f) | 0x80).toInt)
      x >>>= 7
    out.write(x.toInt)

  final private class Varints(b: Array[Byte]):
    private var pos = 0
    def next(): Long =
      var result = 0L
      var shift = 0
      var more = true
      while more do
        if pos >= b.length then throw IllegalArgumentException("truncated PMTiles directory")
        val byte = b(pos) & 0xff
        pos += 1
        result |= (byte & 0x7fL) << shift
        shift += 7
        more = (byte & 0x80) != 0
        if shift > 63 && more then throw IllegalArgumentException("varint too long in PMTiles directory")
      result

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def encodeDirectory(entries: IndexedSeq[Entry]): PlainBytes =
    val out = ByteArrayOutputStream()
    writeVarint(out, entries.size.toLong)
    var last = 0L
    entries.foreach { e => writeVarint(out, e.tileId.value - last); last = e.tileId.value }
    entries.foreach(e => writeVarint(out, e.runLength.value.toLong))
    entries.foreach(e => writeVarint(out, e.length.value.toLong))
    entries.indices.foreach { i =>
      val e = entries(i)
      if i > 0 && e.offset.value == entries(i - 1).offset.value + entries(i - 1).length.value then writeVarint(out, 0)
      else writeVarint(out, e.offset.value + 1)
    }
    PlainBytes(out.toByteArray)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def decodeDirectory(b: PlainBytes): Either[Problem, Vector[Entry]] =
    try
      val v = Varints(b.value)
      val n = v.next()
      if n < 0 || n > 50_000_000 then
        Left(
          Problem.Io.Flaw.DirectorySize(Problem.Count(n)).in(Problem.Io.Format.PmTiles, AtDirectory)
        )
      else
        val k = n.toInt
        val ids = new Array[Long](k)
        var last = 0L
        for i <- 0 until k do
          last += v.next()
          ids(i) = last
        val runs = Array.fill(k)(v.next().toInt)
        val lens = Array.fill(k)(v.next().toInt)
        val offs = new Array[Long](k)
        for i <- 0 until k do
          val raw = v.next()
          offs(i) = if raw == 0 && i > 0 then offs(i - 1) + lens(i - 1) else raw - 1
        val negative = offs.indexWhere(_ < 0)
        if negative >= 0 then
          Left(
            Problem.Io.Flaw.NegativeEntry(Problem.Count(negative.toLong)).in(Problem.Io.Format.PmTiles, AtDirectory)
          )
        else
          Right(
            Vector.tabulate(k)(i =>
              Entry(
                Entry.TileId(ids(i)),
                ByteOffset.applyUnsafe(offs(i)),
                Entry.Length(lens(i)),
                Entry.RunLength(runs(i))
              )
            )
          )
    catch
      case e: IllegalArgumentException =>
        Left(
          Problem.Io.Damage.Unreadable(External.Reported.of(e)).in(Problem.Io.Format.PmTiles, AtDirectory)
        )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def find(entries: IndexedSeq[Entry], id: Entry.TileId): Option[Entry] =
    var lo = 0
    var hi = entries.size - 1
    var at = -1
    while lo <= hi do
      val mid = (lo + hi) >>> 1
      if entries(mid).tileId <= id then
        at = mid
        lo = mid + 1
      else hi = mid - 1
    if at < 0 then None
    else
      val e = entries(at)
      if e.isLeaf || id.value < e.tileId.value + e.runLength.value then Some(e) else None

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def range(section: ByteOffset, e: Entry): Either[Problem, (ByteOffset, ByteCount)] =
    for
      at <- ByteOffset
        .either(section.value + e.offset.value)
        .left
        .map(_ => Problem.Io.Flaw.OffsetOutside(Problem.Count.of(e.offset)).in(Problem.Io.Format.PmTiles, AtDirectory))
      n <- ByteCount
        .either(e.length.value.toLong)
        .left
        .map(_ => Problem.Io.Flaw.NegativeLength(Problem.Count.of(e.length)).in(Problem.Io.Format.PmTiles, AtDirectory))
    yield (at, n)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def gzip(b: PlainBytes): CompressedBytes =
    val out = ByteArrayOutputStream()
    Using.resource(GZIPOutputStream(out))(_.write(b.value: Array[Byte]))
    CompressedBytes(out.toByteArray)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def gunzip(b: CompressedBytes): Either[Problem, PlainBytes] =
    try Right(PlainBytes(Using.resource(GZIPInputStream(ByteArrayInputStream(b.value: Array[Byte])))(_.readAllBytes())))
    catch
      case e: java.io.IOException =>
        Left(
          Problem.Io.Damage
            .Inflate(External.Reported.of(e))
            .in(Problem.Io.Format.Gzip, Problem.Where("compressed data"))
        )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def isGzip(b: TileBytes): Boolean =
    val a: Array[Byte] = b.value
    a.length >= 2 && (a(0) & 0xff) == 0x1f && (a(1) & 0xff) == 0x8b

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def decompress(b: CompressedBytes, c: Compression): Either[Problem, PlainBytes] = c match
    case Compression.None | Compression.Unknown => Right(PlainBytes(b.value))
    case Compression.Gzip                       => gunzip(b)
    case other                                  =>
      Left(
        Problem.Io.Variant
          .Compression(Problem.Raw(other.productPrefix.toLowerCase(java.util.Locale.ROOT)), Problem.Raw("gzip"))
          .in(Problem.Io.Format.PmTiles, AtHeader)
      )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def compress(b: PlainBytes, c: Compression): CompressedBytes = c match
    case Compression.Gzip => gzip(b)
    case _                => CompressedBytes(b.value)

  final class File private (
      val where: File.Where,
      reader: RandomReader,
      val header: Header,
      root: Vector[Entry],
      val metadata: Json,
      maxLeaves: File.MaxLeaves
  ) extends AutoCloseable:

    private val leaves = ConcurrentHashMap[Long, Vector[Entry]]()

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    private def read(at: ByteOffset, e: Entry): Array[Byte] = reader.read(at, ByteLength(e.length.value)).value

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    private def leaf(e: Entry): Either[Problem, Vector[Entry]] =
      Option(leaves.get(e.offset.value)).map(Right(_)).getOrElse {
        range(header.leafOffset, e)
          .flatMap((at, _) => decompress(CompressedBytes(read(at, e)), header.internalCompression))
          .flatMap(decodeDirectory)
          .map { d =>
            if leaves.size >= maxLeaves.value then leaves.clear()
            leaves.put(e.offset.value, d)
            d
          }
      }

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def entry(z: Zoom, x: TileColumn, y: TileRow): Either[Problem, Option[Entry]] =
      val zoom: Int = z.value
      if zoom < header.minZoom.value || zoom > header.maxZoom.value || x.value < 0 || y.value < 0 || x.value >= (1L << zoom) || y.value >= (1L << zoom)
      then Right(None)
      else
        val id = tileId(z, x, y)
        def walk(dir: Vector[Entry], depth: Int): Either[Problem, Option[Entry]] =
          find(dir, id) match
            case None                  => Right(None)
            case Some(e) if !e.isLeaf  => Right(Some(e))
            case Some(_) if depth >= 3 =>
              Left(
                Problem.Io.Flaw.TooDeep.in(Problem.Io.Format.PmTiles, Problem.Where.of(where))
              )
            case Some(e) => leaf(e).flatMap(walk(_, depth + 1))
        walk(root, 0)

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def tile(z: Zoom, x: TileColumn, y: TileRow): Either[Problem, Option[TileBytes]] =
      entry(z, x, y).flatMap {
        case None    => Right(None)
        case Some(e) => range(header.dataOffset, e).map((at, _) => Some(TileBytes(read(at, e))))
      }

    def size: ByteCount = reader.size

    def close(): Unit = reader.close()

  object File:
    export Blob.Location as Where
    type MaxLeaves = MaxLeaves.T
    object MaxLeaves extends Newtype[Int, Pure]

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def open(blob: Blob, maxLeaves: MaxLeaves = MaxLeaves(256)): Either[Problem, File] =
      val where = blob.where
      def unread(e: java.io.IOException): Problem =
        Problem.Io.File(Problem.Io.Access.Read, Problem.Io.Path.of(where), External.Reported.of(e))
      val opened: Either[Problem, File] =
        try
          val reader = blob.reader()
          val read: Either[Problem, File] =
            try
              val bytes: Array[Byte] = reader.readUpTo(ByteOffset.applyUnsafe(0L), ByteLength(RootBytes)).value
              for
                h <- parseHeader(HeaderBytes(bytes))
                _ <- Either.cond(
                  h.rootOffset.value + h.rootLength.value <= bytes.length,
                  (),
                  Problem.Io.Flaw.RootOutside.in(Problem.Io.Format.PmTiles, Problem.Where("the root directory"))
                )
                root <- decompress(
                  CompressedBytes(
                    bytes.slice(h.rootOffset.value.toInt, (h.rootOffset.value + h.rootLength.value).toInt)
                  ),
                  h.internalCompression
                )
                  .flatMap(decodeDirectory)
                meta <- metadata(reader, h)
              yield new File(where, reader, h, root, meta, maxLeaves)
            catch case e: java.io.IOException => Left(unread(e))
          if read.isLeft then reader.close()
          read
        catch case e: java.io.IOException => Left(unread(e))
      opened.left.map(_.inside(Problem.Where.of(where)))

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    private def metadata(reader: RandomReader, h: Header): Either[Problem, Json] =
      if h.metadataLength.value <= 0 then Right(Json.obj())
      else if h.metadataLength.value > 16L * 1024 * 1024 then
        Left(
          Problem.Io.Flaw.MetadataOver.in(Problem.Io.Format.PmTiles, Problem.Where("the metadata"))
        )
      else
        val length = h.metadataLength.value.toInt
        val bytes = java.util.Arrays.copyOf(
          (reader.readUpTo(h.metadataOffset, ByteLength(length)).value: Array[Byte]),
          length
        )
        decompress(CompressedBytes(bytes), h.internalCompression)
          .flatMap(b =>
            RawJson
              .parse(String(b.value: Array[Byte], "UTF-8"))
              .left
              .map(e =>
                Problem.Io.Damage
                  .Unreadable(External.Reported.of(s"$e"))
                  .in(Problem.Io.Format.Json, Problem.Where("the PMTiles metadata"))
              )
          )
