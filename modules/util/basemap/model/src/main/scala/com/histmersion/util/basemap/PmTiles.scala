package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem}
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.io.{ByteArrayOutputStream, InputStream, IOException}
import java.nio.charset.StandardCharsets
import java.util.Locale
import scala.math.round
import java.util.zip.{GZIPInputStream, GZIPOutputStream}
import scala.collection.mutable.ArrayBuffer
import scala.caps.SharedCapability

object PmTiles:
  private def HeaderLength: Int = 127
  private def MaxDirectoryEntries: Long = Int.MaxValue.toLong
  private def Version: Int = 3

  type Zoom = Zoom.T
  object Zoom extends Newtype[Int, Pure]:
    private[basemap] def lifted(raw: Int): Zoom = carry(raw)
    private[basemap] def rawOf(value: Zoom): Int = unwrap(value)

  type TileColumn = TileColumn.T
  object TileColumn extends Newtype[Long, Pure]:
    private[basemap] def lifted(raw: Long): TileColumn = carry(raw)
    private[basemap] def rawOf(value: TileColumn): Long = unwrap(value)

  type TileRow = TileRow.T
  object TileRow extends Newtype[Long, Pure]:
    private[basemap] def lifted(raw: Long): TileRow = carry(raw)
    private[basemap] def rawOf(value: TileRow): Long = unwrap(value)

  type ByteOffset = ByteOffset.T
  object ByteOffset extends Newtype[Long, Pure]:
    private[basemap] def lifted(raw: Long): ByteOffset = carry(raw)
    private[basemap] def rawOf(value: ByteOffset): Long = unwrap(value)

  type ByteCount = ByteCount.T
  object ByteCount extends Newtype[Long, Pure]:
    private[basemap] def lifted(raw: Long): ByteCount = carry(raw)
    private[basemap] def rawOf(value: ByteCount): Long = unwrap(value)

  enum Compression(val code: Compression.Code) derives CanEqual:
    case Unknown extends Compression(Compression.Code(0))
    case None extends Compression(Compression.Code(1))
    case Gzip extends Compression(Compression.Code(2))
    case Brotli extends Compression(Compression.Code(3))
    case Zstd extends Compression(Compression.Code(4))

  object Compression:
    type Code = Code.T
    object Code extends Newtype[Int, Pure]:
      private[basemap] def lifted(raw: Int): Code = carry(raw)
      private[basemap] def rawOf(value: Code): Int = unwrap(value)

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
    object Code extends Newtype[Int, Pure]:
      private[basemap] def lifted(raw: Int): Code = carry(raw)
      private[basemap] def rawOf(value: Code): Int = unwrap(value)

    type Mime = Mime.T
    object Mime extends Newtype[String, Pure]:
      private[basemap] def lifted(raw: String): Mime = carry(raw)
      private[basemap] def rawOf(value: Mime): String = unwrap(value)

    def of(code: Code): TileType = values.find(_.code == code).getOrElse(Unknown)

  final case class Header(
      rootOffset: ByteOffset,
      rootLength: ByteCount,
      metadataOffset: ByteOffset,
      metadataLength: ByteCount,
      leafOffset: ByteOffset,
      leafLength: ByteCount,
      dataOffset: ByteOffset,
      dataLength: ByteCount,
      addressedTiles: Header.AddressedTiles,
      tileEntries: Header.TileEntries,
      tileContents: Header.TileContents,
      clustered: Header.Clustered,
      internalCompression: Compression,
      tileCompression: Compression,
      tileType: TileType,
      minZoom: Zoom,
      maxZoom: Zoom,
      minLon: Header.E7,
      minLat: Header.E7,
      maxLon: Header.E7,
      maxLat: Header.E7,
      centerZoom: Zoom,
      centerLon: Header.E7,
      centerLat: Header.E7
  )

  object Header:
    type AddressedTiles = AddressedTiles.T
    object AddressedTiles extends Newtype[Long, Pure]:
      private[basemap] def lifted(raw: Long): AddressedTiles = carry(raw)
      private[basemap] def rawOf(value: AddressedTiles): Long = unwrap(value)

    type TileEntries = TileEntries.T
    object TileEntries extends Newtype[Long, Pure]:
      private[basemap] def lifted(raw: Long): TileEntries = carry(raw)
      private[basemap] def rawOf(value: TileEntries): Long = unwrap(value)

    type TileContents = TileContents.T
    object TileContents extends Newtype[Long, Pure]:
      private[basemap] def lifted(raw: Long): TileContents = carry(raw)
      private[basemap] def rawOf(value: TileContents): Long = unwrap(value)

    enum Clustered derives CanEqual:
      case Clustered, Unclustered

    type E7 = E7.T
    object E7 extends Newtype[Double, Pure]:
      private[basemap] def lifted(raw: Double): E7 = carry(raw)
      private[basemap] def rawOf(value: E7): Double = unwrap(value)

  final case class Entry(tileId: Entry.TileId, offset: ByteOffset, length: Entry.Length, runLength: Entry.RunLength):
    private[PmTiles] def isLeaf: Boolean = Entry.RunLength.rawOf(runLength) == 0L

  object Entry:
    type TileId = TileId.T
    object TileId extends Newtype[Long, Pure]:
      private[basemap] def lifted(raw: Long): TileId = carry(raw)
      private[basemap] def rawOf(value: TileId): Long = unwrap(value)

    type Length = Length.T
    object Length extends Newtype[Int, Pure]:
      private[basemap] def lifted(raw: Int): Length = carry(raw)
      private[basemap] def rawOf(value: Length): Int = unwrap(value)

    type RunLength = RunLength.T
    object RunLength extends Newtype[Int, Pure]:
      private[basemap] def lifted(raw: Int): RunLength = carry(raw)
      private[basemap] def rawOf(value: RunLength): Long = unwrap(value).toLong

  type Damage = Damage.T
  object Damage extends Newtype[String, Pure]:
    private[basemap] def lifted(raw: String): Damage = carry(raw)
    private[basemap] def rawOf(value: Damage): String = unwrap(value)

  enum Problem extends KernelProblem derives CanEqual:
    case TooShort(expected: Long, found: Long)
    case ForeignMagic
    case UnsupportedVersion(found: Int, expected: Int)
    case NegativeOffset(at: Long)
    case NegativeLength(at: Long)
    case RootOutside(file: Long)
    case DirectorySize(count: Long)
    case NegativeEntry(at: Long)
    case TruncatedDirectory
    case VarintTooLong
    case OffsetOutside(count: Long)
    case UnsupportedCompression(found: Damage, expected: Damage)
    case Inflate(damage: Damage)
    case Read(damage: Damage)

    def outcome: Outcome = Outcome.Fault

  private def Magic: Vector[Byte] = Vector.from("PMTiles".getBytes(StandardCharsets.US_ASCII))

  private def u8(bytes: Vector[Byte], at: Int): Int = bytes(at) & 0xff

  private def intLE(bytes: Vector[Byte], at: Int): Int =
    (0 until 4).foldLeft(0)((acc, i) => acc | ((bytes(at + i) & 0xff) << (8 * i)))

  private def longLE(bytes: Vector[Byte], at: Int): Long =
    (0 until 8).foldLeft(0L)((acc, i) => acc | ((bytes(at + i) & 0xffL) << (8 * i)))

  private def e7(bytes: Vector[Byte], at: Int): Double = intLE(bytes, at) / 1e7

  def parseHeader(bytes: Vector[Byte]): Either[Problem, Header] =
    if bytes.length < HeaderLength then
      Left(Problem.TooShort(expected = HeaderLength.toLong, found = bytes.length.toLong))
    else if bytes.take(7) != Magic then Left(Problem.ForeignMagic)
    else if u8(bytes, 7) != Version then Left(Problem.UnsupportedVersion(found = u8(bytes, 7), expected = Version))
    else
      def offset(at: Int): Either[Problem, ByteOffset] =
        val raw = longLE(bytes, at)
        if raw < 0L then Left(Problem.NegativeOffset(at = at.toLong)) else Right(ByteOffset.lifted(raw))
      def count(at: Int): Either[Problem, ByteCount] =
        val raw = longLE(bytes, at)
        if raw < 0L then Left(Problem.NegativeLength(at = at.toLong)) else Right(ByteCount.lifted(raw))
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
        rootOffset = rootOffset,
        rootLength = rootLength,
        metadataOffset = metadataOffset,
        metadataLength = metadataLength,
        leafOffset = leafOffset,
        leafLength = leafLength,
        dataOffset = dataOffset,
        dataLength = dataLength,
        addressedTiles = Header.AddressedTiles.lifted(longLE(bytes, 72)),
        tileEntries = Header.TileEntries.lifted(longLE(bytes, 80)),
        tileContents = Header.TileContents.lifted(longLE(bytes, 88)),
        clustered = if u8(bytes, 96) == 1 then Header.Clustered.Clustered else Header.Clustered.Unclustered,
        internalCompression = Compression.of(Compression.Code.lifted(u8(bytes, 97))),
        tileCompression = Compression.of(Compression.Code.lifted(u8(bytes, 98))),
        tileType = TileType.of(TileType.Code.lifted(u8(bytes, 99))),
        minZoom = Zoom.lifted(u8(bytes, 100)),
        maxZoom = Zoom.lifted(u8(bytes, 101)),
        minLon = Header.E7.lifted(e7(bytes, 102)),
        minLat = Header.E7.lifted(e7(bytes, 106)),
        maxLon = Header.E7.lifted(e7(bytes, 110)),
        maxLat = Header.E7.lifted(e7(bytes, 114)),
        centerZoom = Zoom.lifted(u8(bytes, 118)),
        centerLon = Header.E7.lifted(e7(bytes, 119)),
        centerLat = Header.E7.lifted(e7(bytes, 123))
      )

  def encodeHeader(header: Header): Vector[Byte] =
    val out = ArrayBuffer.empty[Byte]
    out ++= Magic
    out += Version.toByte
    def long(value: Long): Unit = (0 until 8).foreach(i => out += ((value >> (8 * i)) & 0xffL).toByte)
    def int(value: Int): Unit = (0 until 4).foreach(i => out += ((value >> (8 * i)) & 0xff).toByte)
    def e7(value: Double): Unit = int(round(value * 1e7).toInt)
    long(ByteOffset.rawOf(header.rootOffset))
    long(ByteCount.rawOf(header.rootLength))
    long(ByteOffset.rawOf(header.metadataOffset))
    long(ByteCount.rawOf(header.metadataLength))
    long(ByteOffset.rawOf(header.leafOffset))
    long(ByteCount.rawOf(header.leafLength))
    long(ByteOffset.rawOf(header.dataOffset))
    long(ByteCount.rawOf(header.dataLength))
    long(Header.AddressedTiles.rawOf(header.addressedTiles))
    long(Header.TileEntries.rawOf(header.tileEntries))
    long(Header.TileContents.rawOf(header.tileContents))
    out += (if header.clustered == Header.Clustered.Clustered then 1 else 0).toByte
    out += Compression.Code.rawOf(header.internalCompression.code).toByte
    out += Compression.Code.rawOf(header.tileCompression.code).toByte
    out += TileType.Code.rawOf(header.tileType.code).toByte
    out += Zoom.rawOf(header.minZoom).toByte
    out += Zoom.rawOf(header.maxZoom).toByte
    e7(Header.E7.rawOf(header.minLon))
    e7(Header.E7.rawOf(header.minLat))
    e7(Header.E7.rawOf(header.maxLon))
    e7(Header.E7.rawOf(header.maxLat))
    out += Zoom.rawOf(header.centerZoom).toByte
    e7(Header.E7.rawOf(header.centerLon))
    e7(Header.E7.rawOf(header.centerLat))
    out.toVector

  def zoomBase(zoom: Zoom): Entry.TileId =
    Entry.TileId.lifted(((1L << (2 * Zoom.rawOf(zoom))) - 1L) / 3L)

  def tileId(zoom: Zoom, x: TileColumn, y: TileRow): Entry.TileId =
    val zv = Zoom.rawOf(zoom)
    val xv = TileColumn.rawOf(x)
    val yv = TileRow.rawOf(y)
    val n = 1L << zv
    var tx = xv
    var ty = yv
    var d = 0L
    var s = n >> 1
    while s > 0 do
      val rx = if (tx & s) != 0L then 1L else 0L
      val ry = if (ty & s) != 0L then 1L else 0L
      d += s * s * ((3L * rx) ^ ry)
      if ry == 0L then
        if rx == 1L then
          tx = s - 1L - tx
          ty = s - 1L - ty
        val t = tx
        tx = ty
        ty = t
      s >>= 1
    Entry.TileId.lifted(Entry.TileId.rawOf(zoomBase(zoom)) + d)

  def zxy(id: Entry.TileId): (Zoom, TileColumn, TileRow) =
    val idv = Entry.TileId.rawOf(id)
    var z = 0
    while Entry.TileId.rawOf(zoomBase(Zoom.lifted(z + 1))) <= idv do z += 1
    val n = 1L << z
    var t = idv - Entry.TileId.rawOf(zoomBase(Zoom.lifted(z)))
    var tx = 0L
    var ty = 0L
    var s = 1L
    while s < n do
      val rx = 1L & (t / 2L)
      val ry = 1L & (t ^ rx)
      if ry == 0L then
        if rx == 1L then
          tx = s - 1L - tx
          ty = s - 1L - ty
        val tmp = tx
        tx = ty
        ty = tmp
      tx += s * rx
      ty += s * ry
      t /= 4L
      s <<= 1
    (Zoom.lifted(z), TileColumn.lifted(tx), TileRow.lifted(ty))

  private def writeVarint(out: ArrayBuffer[Byte], value: Long): Unit =
    var x = value
    while (x & ~0x7fL) != 0L do
      out += (((x & 0x7fL) | 0x80L) & 0xffL).toByte
      x >>>= 7
    out += x.toByte

  def encodeDirectory(entries: Vector[Entry]): Vector[Byte] =
    val out = ArrayBuffer.empty[Byte]
    writeVarint(out, entries.size.toLong)
    var last = 0L
    entries.foreach { entry =>
      writeVarint(out, Entry.TileId.rawOf(entry.tileId) - last)
      last = Entry.TileId.rawOf(entry.tileId)
    }
    entries.foreach(entry => writeVarint(out, Entry.RunLength.rawOf(entry.runLength)))
    entries.foreach(entry => writeVarint(out, Entry.Length.rawOf(entry.length).toLong))
    entries.zipWithIndex.foreach { (entry, i) =>
      if i > 0 &&
        ByteOffset.rawOf(entry.offset) == ByteOffset.rawOf(entries(i - 1).offset) + Entry.Length
          .rawOf(entries(i - 1).length)
          .toLong
      then writeVarint(out, 0L)
      else writeVarint(out, ByteOffset.rawOf(entry.offset) + 1L)
    }
    out.toVector

  type Pos = Pos.T
  object Pos extends Newtype[Int, Pure]:
    private[basemap] def lifted(raw: Int): Pos = carry(raw)
    private[basemap] def rawOf(value: Pos): Int = unwrap(value)

  private def varintAt(bytes: Vector[Byte], from: Pos): Either[Problem, (Long, Pos)] =
    def loop(pos: Pos, result: Long, shift: Int): Either[Problem, (Long, Pos)] =
      val at = Pos.rawOf(pos)
      if at >= bytes.length then Left(Problem.TruncatedDirectory)
      else
        val byte = bytes(at) & 0xff
        val accumulated = result | ((byte & 0x7fL) << shift)
        if shift > 63 && (byte & 0x80) != 0 then Left(Problem.VarintTooLong)
        else if (byte & 0x80) != 0 then loop(pos = Pos.lifted(at + 1), result = accumulated, shift = shift + 7)
        else Right((accumulated, Pos.lifted(at + 1)))
    loop(pos = from, result = 0L, shift = 0)

  final private case class Read(values: Vector[Long], next: Pos)

  def decodeDirectory(bytes: Vector[Byte]): Either[Problem, Vector[Entry]] =
    def readAll(from: Pos, count: Long): Either[Problem, Read] =
      if count <= 0L then Right(Read(Vector.empty, from))
      else
        varintAt(bytes, from).flatMap { read =>
          val value = read._1
          val next = read._2
          readAll(next, count - 1L).map { readBack =>
            Read(value +: readBack.values, readBack.next)
          }
        }
    varintAt(bytes, Pos.lifted(0)).flatMap { first =>
      val n = first._1
      val afterN = first._2
      Either
        .cond(n >= 0L && n <= MaxDirectoryEntries, (), Problem.DirectorySize(count = n))
        .flatMap { _ =>
          readAll(afterN, n).flatMap { idsRaw =>
            val deltas = idsRaw.values
            val ids = deltas.scanLeft(0L)(_ + _).drop(1)
            readAll(idsRaw.next, n).flatMap { runs =>
              val runValues = runs.values
              readAll(runs.next, n).flatMap { lens =>
                val lenValues = lens.values
                readAll(lens.next, n).flatMap { offsRaw =>
                  val offValues = offsRaw.values
                  val offs = offValues.zipWithIndex.foldLeft(Vector.empty[Long]) { (acc, pair) =>
                    val raw = pair._1
                    val i = pair._2
                    val offset = if raw == 0L && i > 0 then acc(i - 1) + lenValues(i - 1) else raw - 1L
                    acc :+ offset
                  }
                  Either
                    .cond(offs.forall(_ >= 0L), (), Problem.NegativeEntry(at = offs.indexWhere(_ < 0L).toLong))
                    .map { _ =>
                      ids.indices.toVector.map { i =>
                        Entry(
                          tileId = Entry.TileId.lifted(ids(i)),
                          offset = ByteOffset.lifted(offs(i)),
                          length = Entry.Length.lifted(lenValues(i).toInt),
                          runLength = Entry.RunLength.lifted(runValues(i).toInt)
                        )
                      }
                    }
                }
              }
            }
          }
        }
    }

  def find(entries: Vector[Entry], id: Entry.TileId): Option[Entry] =
    val target = Entry.TileId.rawOf(id)
    var lo = 0
    var hi = entries.size - 1
    var at = -1
    while lo <= hi do
      val mid = (lo + hi) >>> 1
      if Entry.TileId.rawOf(entries(mid).tileId) <= target then
        at = mid
        lo = mid + 1
      else hi = mid - 1
    if at < 0 then None
    else
      val entry = entries(at)
      if entry.isLeaf || target < Entry.TileId.rawOf(entry.tileId) + Entry.RunLength.rawOf(entry.runLength)
      then Some(entry)
      else None

  def slice(bytes: Vector[Byte], offset: ByteOffset, count: ByteCount): Either[Problem, Vector[Byte]] =
    val from = ByteOffset.rawOf(offset)
    val length = ByteCount.rawOf(count)
    if from < 0L || length < 0L || from + length > bytes.length.toLong then
      Left(Problem.RootOutside(file = bytes.length.toLong))
    else Right(bytes.slice(from.toInt, (from + length).toInt))

  private[basemap] def isGzip(bytes: Vector[Byte]): Boolean =
    bytes.length >= 2 && (bytes(0) & 0xff) == 0x1f && (bytes(1) & 0xff) == 0x8b

  def gzip(bytes: Vector[Byte]): Vector[Byte] =
    val out = new ByteArrayOutputStream()
    val compressed = new GZIPOutputStream(out)
    bytes.foreach(byte => compressed.write(byte.toInt))
    compressed.close()
    out.toByteArray.toVector

  final private class ByteInput(bytes: Vector[Byte]) extends InputStream:
    private val iterator = bytes.iterator
    override def read(): Int = if iterator.hasNext then iterator.next().toInt & 0xff else -1

  def gunzip(bytes: Vector[Byte]): Either[Problem, Vector[Byte]] =
    gunzip(bytes, ByteCount.lifted(Int.MaxValue.toLong - 1L))

  def gunzip(bytes: Vector[Byte], maximum: ByteCount): Either[Problem, Vector[Byte]] =
    val limit = ByteCount.rawOf(maximum).max(0L).min(Int.MaxValue.toLong - 1L).toInt
    try
      val input = new GZIPInputStream(new ByteInput(bytes))
      try
        val plain = input.readNBytes(limit + 1)
        Either.cond(
          plain.length <= limit,
          plain.toVector,
          Problem.Inflate(damage = Damage.lifted("the gzip stream exceeds its byte budget"))
        )
      finally input.close()
    catch case _: IOException => Left(Problem.Inflate(damage = Damage.lifted("the gzip stream is damaged")))

  def decompress(bytes: Vector[Byte], compression: Compression): Either[Problem, Vector[Byte]] =
    compression match
      case Compression.None | Compression.Unknown => Right(bytes)
      case Compression.Gzip                       => gunzip(bytes)
      case Compression.Brotli | Compression.Zstd  =>
        Left(
          Problem.UnsupportedCompression(
            found = Damage.lifted(compression.productPrefix.toLowerCase(Locale.ROOT)),
            expected = Damage.lifted("gzip")
          )
        )

  def compress(bytes: Vector[Byte], compression: Compression): Vector[Byte] =
    compression match
      case Compression.Gzip                                                               => gzip(bytes)
      case Compression.None | Compression.Unknown | Compression.Brotli | Compression.Zstd => bytes

  trait Reader extends SharedCapability:
    def read(offset: ByteOffset, count: ByteCount): Either[Problem, Vector[Byte]]

  final class Index private (val header: Header, root: Vector[Entry]):
    def entries(reader: Reader^, maximum: Zoom): Either[Problem, Vector[Entry]] =
      val ceiling = Entry.TileId.rawOf(zoomBase(Zoom.lifted(Zoom.rawOf(maximum).min(26) + 1)))
      def walk(directory: Vector[Entry], depth: Int): Either[Problem, Vector[Entry]] =
        directory.foldLeft[Either[Problem, Vector[Entry]]](Right(Vector.empty)) { (before, entry) =>
          before.flatMap { found =>
            if Entry.TileId.rawOf(entry.tileId) >= ceiling then Right(found)
            else if !entry.isLeaf then Right(found :+ entry)
            else if depth >= 3 then Left(Problem.TruncatedDirectory)
            else
              for
                raw <- reader.read(
                  ByteOffset.lifted(ByteOffset.rawOf(header.leafOffset) + ByteOffset.rawOf(entry.offset)),
                  ByteCount.lifted(Entry.Length.rawOf(entry.length).toLong)
                )
                plain <- decompress(raw, header.internalCompression)
                leaf <- decodeDirectory(plain)
                contents <- walk(leaf, depth + 1)
              yield found ++ contents
          }
        }
      walk(root, 0)

    def tile(zoom: Zoom, x: TileColumn, y: TileRow, reader: Reader^): Either[Problem, Option[Vector[Byte]]] =
      val z = Zoom.rawOf(zoom)
      if z < 0 || z > 26 || z < Zoom.rawOf(header.minZoom) || z > Zoom.rawOf(header.maxZoom) ||
        TileColumn.rawOf(x) < 0L || TileRow.rawOf(y) < 0L || TileColumn.rawOf(x) >= (1L << z) ||
        TileRow.rawOf(y) >= (1L << z)
      then Right(None)
      else
        val id = tileId(zoom, x, y)
        def walk(directory: Vector[Entry], depth: Int): Either[Problem, Option[Vector[Byte]]] =
          find(directory, id) match
            case None                         => Right(None)
            case Some(found) if !found.isLeaf =>
              reader
                .read(
                  ByteOffset.lifted(ByteOffset.rawOf(header.dataOffset) + ByteOffset.rawOf(found.offset)),
                  ByteCount.lifted(Entry.Length.rawOf(found.length).toLong)
                )
                .map(Some(_))
            case Some(_) if depth >= 3 => Left(Problem.TruncatedDirectory)
            case Some(found)           =>
              for
                raw <- reader.read(
                  ByteOffset.lifted(ByteOffset.rawOf(header.leafOffset) + ByteOffset.rawOf(found.offset)),
                  ByteCount.lifted(Entry.Length.rawOf(found.length).toLong)
                )
                plain <- decompress(raw, header.internalCompression)
                leaf <- decodeDirectory(plain)
                answer <- walk(leaf, depth + 1)
              yield answer
        walk(root, 0)

  object Index:
    def open(reader: Reader^): Either[Problem, Index] =
      for
        bytes <- reader.read(ByteOffset.lifted(0L), ByteCount.lifted(HeaderLength.toLong))
        header <- parseHeader(bytes)
        raw <- reader.read(header.rootOffset, header.rootLength)
        plain <- decompress(raw, header.internalCompression)
        root <- decodeDirectory(plain)
      yield Index(header, root)

  final class File private (val header: Header, data: Vector[Byte], root: Vector[Entry]):
    private def read(at: ByteOffset, length: Int): Either[Problem, Vector[Byte]] =
      slice(data, at, ByteCount.lifted(length.toLong))

    private def leaf(entry: Entry): Either[Problem, Vector[Entry]] =
      val at = ByteOffset.lifted(ByteOffset.rawOf(header.leafOffset) + ByteOffset.rawOf(entry.offset))
      for
        _ <- Either.cond(
          ByteOffset.rawOf(at) <= data.length.toLong,
          (),
          Problem.OffsetOutside(count = ByteOffset.rawOf(entry.offset))
        )
        raw <- read(at, Entry.Length.rawOf(entry.length))
        plain <- decompress(raw, header.internalCompression)
        directory <- decodeDirectory(plain)
      yield directory

    def entry(zoom: Zoom, x: TileColumn, y: TileRow): Either[Problem, Option[Entry]] =
      val z = Zoom.rawOf(zoom)
      if z < Zoom.rawOf(header.minZoom) || z > Zoom.rawOf(header.maxZoom) || TileColumn.rawOf(x) < 0L ||
        TileRow.rawOf(y) < 0L || TileColumn.rawOf(x) >= (1L << z) || TileRow.rawOf(y) >= (1L << z)
      then Right(None)
      else
        val id = tileId(zoom, x, y)
        def walk(directory: Vector[Entry], depth: Int): Either[Problem, Option[Entry]] =
          find(directory, id) match
            case None                         => Right(None)
            case Some(found) if !found.isLeaf => Right(Some(found))
            case Some(_) if depth >= 3        => Left(Problem.TruncatedDirectory)
            case Some(found)                  => leaf(found).flatMap(walk(_, depth + 1))
        walk(root, 0)

    def tile(zoom: Zoom, x: TileColumn, y: TileRow): Either[Problem, Option[Vector[Byte]]] =
      entry(zoom, x, y).flatMap {
        case None        => Right(None)
        case Some(found) =>
          val at = ByteOffset.lifted(ByteOffset.rawOf(header.dataOffset) + ByteOffset.rawOf(found.offset))
          read(at, Entry.Length.rawOf(found.length)).map(Some(_))
      }

  object File:
    def open(bytes: Vector[Byte]): Either[Problem, File] =
      for
        header <- parseHeader(bytes)
        _ <- Either.cond(
          ByteOffset.rawOf(header.rootOffset) + ByteCount.rawOf(header.rootLength) <= bytes.length.toLong,
          (),
          Problem.RootOutside(file = bytes.length.toLong)
        )
        rawRoot <- slice(bytes, header.rootOffset, header.rootLength)
        plainRoot <- decompress(rawRoot, header.internalCompression)
        root <- decodeDirectory(plainRoot)
      yield File(header, bytes, root)
