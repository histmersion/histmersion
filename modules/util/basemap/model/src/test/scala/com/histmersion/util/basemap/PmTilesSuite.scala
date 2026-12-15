package com.histmersion
package util.basemap

import munit.FunSuite

import java.util.concurrent.atomic.AtomicReference

final class PmTilesSuite extends FunSuite:
  private def obtained[E, A](answer: Either[E, A]): A = answer match
    case Right(found)  => found
    case Left(problem) => fail(problem.toString)

  private def headerOf(root: Vector[Byte], data: Vector[Byte]): PmTiles.Header =
    PmTiles.Header(
      rootOffset = PmTiles.ByteOffset.lifted(127L),
      rootLength = PmTiles.ByteCount.lifted(root.length.toLong),
      metadataOffset = PmTiles.ByteOffset.lifted(0L),
      metadataLength = PmTiles.ByteCount.lifted(0L),
      leafOffset = PmTiles.ByteOffset.lifted(0L),
      leafLength = PmTiles.ByteCount.lifted(0L),
      dataOffset = PmTiles.ByteOffset.lifted((127L + root.length).toLong),
      dataLength = PmTiles.ByteCount.lifted(data.length.toLong),
      addressedTiles = PmTiles.Header.AddressedTiles.lifted(2L),
      tileEntries = PmTiles.Header.TileEntries.lifted(2L),
      tileContents = PmTiles.Header.TileContents.lifted(2L),
      clustered = PmTiles.Header.Clustered.Unclustered,
      internalCompression = PmTiles.Compression.Gzip,
      tileCompression = PmTiles.Compression.Gzip,
      tileType = PmTiles.TileType.Mvt,
      minZoom = PmTiles.Zoom.lifted(0),
      maxZoom = PmTiles.Zoom.lifted(1),
      minLon = PmTiles.Header.E7.lifted(-180.0),
      minLat = PmTiles.Header.E7.lifted(-85.0),
      maxLon = PmTiles.Header.E7.lifted(180.0),
      maxLat = PmTiles.Header.E7.lifted(85.0),
      centerZoom = PmTiles.Zoom.lifted(0),
      centerLon = PmTiles.Header.E7.lifted(0.0),
      centerLat = PmTiles.Header.E7.lifted(0.0)
    )

  private def archive: Vector[Byte] =
    val tile00 = Vector[Byte](1, 2, 3, 4)
    val tile10 = Vector[Byte](5, 6, 7)
    val data = tile00 ++ tile10
    val entries = Vector(
      PmTiles.Entry(
        tileId = PmTiles.tileId(PmTiles.Zoom.lifted(0), PmTiles.TileColumn.lifted(0L), PmTiles.TileRow.lifted(0L)),
        offset = PmTiles.ByteOffset.lifted(0L),
        length = PmTiles.Entry.Length.lifted(tile00.length),
        runLength = PmTiles.Entry.RunLength.lifted(1)
      ),
      PmTiles.Entry(
        tileId = PmTiles.tileId(PmTiles.Zoom.lifted(1), PmTiles.TileColumn.lifted(1L), PmTiles.TileRow.lifted(0L)),
        offset = PmTiles.ByteOffset.lifted(tile00.length.toLong),
        length = PmTiles.Entry.Length.lifted(tile10.length),
        runLength = PmTiles.Entry.RunLength.lifted(1)
      )
    )
    val root = PmTiles.gzip(PmTiles.encodeDirectory(entries))
    PmTiles.encodeHeader(headerOf(root = root, data = data)) ++ root ++ data

  test("the header round trips through encode and parse"):
    val parsed = PmTiles.parseHeader(archive)
    assertEquals(parsed.map(_.maxZoom), Right(PmTiles.Zoom.lifted(1)))
    assertEquals(parsed.map(_.tileType), Right(PmTiles.TileType.Mvt))
    assertEquals(parsed.map(_.internalCompression), Right(PmTiles.Compression.Gzip))
    assertEquals(parsed.map(_.addressedTiles), Right(PmTiles.Header.AddressedTiles.lifted(2L)))
    assertEquals(parsed.map(h => PmTiles.Header.E7.rawOf(h.minLon)), Right(-180.0))

  test("a too short buffer, a foreign magic and a foreign version are refused"):
    assertEquals(
      PmTiles.parseHeader(Vector(1, 2, 3)).left.toOption,
      Some(PmTiles.Problem.TooShort(expected = 127L, found = 3L))
    )
    val foreign = PmTiles.encodeHeader(headerOf(root = Vector.empty, data = Vector.empty)).updated(0, 'X'.toByte)
    assertEquals(PmTiles.parseHeader(foreign), Left(PmTiles.Problem.ForeignMagic))
    val versioned = PmTiles.encodeHeader(headerOf(root = Vector.empty, data = Vector.empty)).updated(7, 9.toByte)
    assertEquals(
      PmTiles.parseHeader(versioned),
      Left(PmTiles.Problem.UnsupportedVersion(found = 9, expected = 3))
    )

  test("tileId and zxy invert each other for a spread of coordinates"):
    val coords = for
      z <- 0 to 3
      x <- 0L until (1L << z)
      y <- 0L until (1L << z)
    yield (PmTiles.Zoom.lifted(z), PmTiles.TileColumn.lifted(x), PmTiles.TileRow.lifted(y))
    coords.foreach { (z, x, y) =>
      val back = PmTiles.zxy(PmTiles.tileId(z, x, y))
      assertEquals(back._1, z)
      assertEquals(back._2, x)
      assertEquals(back._3, y)
    }

  test("the directory round trips through encode and decode"):
    val entries = Vector(
      PmTiles.Entry(
        tileId = PmTiles.Entry.TileId.lifted(0L),
        offset = PmTiles.ByteOffset.lifted(0L),
        length = PmTiles.Entry.Length.lifted(10),
        runLength = PmTiles.Entry.RunLength.lifted(1)
      ),
      PmTiles.Entry(
        tileId = PmTiles.Entry.TileId.lifted(5L),
        offset = PmTiles.ByteOffset.lifted(10L),
        length = PmTiles.Entry.Length.lifted(3),
        runLength = PmTiles.Entry.RunLength.lifted(0)
      )
    )
    assertEquals(PmTiles.decodeDirectory(PmTiles.encodeDirectory(entries)), Right(entries))

  test("find returns the entry covering an id, and none outside"):
    val entries = Vector(
      PmTiles.Entry(
        tileId = PmTiles.Entry.TileId.lifted(0L),
        offset = PmTiles.ByteOffset.lifted(0L),
        length = PmTiles.Entry.Length.lifted(10),
        runLength = PmTiles.Entry.RunLength.lifted(4)
      ),
      PmTiles.Entry(
        tileId = PmTiles.Entry.TileId.lifted(9L),
        offset = PmTiles.ByteOffset.lifted(10L),
        length = PmTiles.Entry.Length.lifted(3),
        runLength = PmTiles.Entry.RunLength.lifted(0)
      )
    )
    assertEquals(
      PmTiles.find(entries, PmTiles.Entry.TileId.lifted(3L)).map(_.tileId),
      Some(PmTiles.Entry.TileId.lifted(0L))
    )
    assertEquals(PmTiles.find(entries, PmTiles.Entry.TileId.lifted(4L)), None)
    assertEquals(
      PmTiles.find(entries, PmTiles.Entry.TileId.lifted(9L)).map(_.tileId),
      Some(PmTiles.Entry.TileId.lifted(9L))
    )

  test("an opened archive serves its tiles and answers none for a missing one"):
    val opened = PmTiles.File.open(archive)
    assert(opened.isRight, opened)
    val file = obtained(opened)
    val found = file.tile(PmTiles.Zoom.lifted(0), PmTiles.TileColumn.lifted(0L), PmTiles.TileRow.lifted(0L))
    assertEquals(found, Right(Some(Vector[Byte](1, 2, 3, 4))))
    val deeper = file.tile(PmTiles.Zoom.lifted(1), PmTiles.TileColumn.lifted(1L), PmTiles.TileRow.lifted(0L))
    assertEquals(deeper, Right(Some(Vector[Byte](5, 6, 7))))
    val missing = file.tile(PmTiles.Zoom.lifted(1), PmTiles.TileColumn.lifted(0L), PmTiles.TileRow.lifted(0L))
    assertEquals(missing, Right(None))
    val outside = file.tile(PmTiles.Zoom.lifted(5), PmTiles.TileColumn.lifted(0L), PmTiles.TileRow.lifted(0L))
    assertEquals(outside, Right(None))

  test("gzip and gunzip invert each other, and isGzip tells them apart"):
    val bytes = Vector.from("the quick brown fox".getBytes("UTF-8"))
    val zipped = PmTiles.gzip(bytes)
    assert(PmTiles.isGzip(zipped))
    assert(!PmTiles.isGzip(bytes))
    assertEquals(PmTiles.gunzip(zipped), Right(bytes))
    assertEquals(PmTiles.decompress(bytes, PmTiles.Compression.None), Right(bytes))
    assertEquals(
      PmTiles
        .decompress(bytes, PmTiles.Compression.Zstd)
        .left
        .toOption,
      Some(
        PmTiles.Problem.UnsupportedCompression(
          found = PmTiles.Damage.lifted("zstd"),
          expected = PmTiles.Damage.lifted("gzip")
        )
      )
    )

  test("a corrupt archive is refused"):
    assertEquals(
      PmTiles.File.open(Vector.empty).left.toOption,
      Some(PmTiles.Problem.TooShort(expected = 127L, found = 0L))
    )
    val broken = archive.drop(100)
    assert(PmTiles.File.open(broken).isLeft, PmTiles.File.open(broken))

  test("the index opens from the header and root, then reads only the requested tile"):
    val reads = AtomicReference(Vector.empty[(PmTiles.ByteOffset, PmTiles.ByteCount)])
    val reader = new PmTiles.Reader:
      def read(offset: PmTiles.ByteOffset, count: PmTiles.ByteCount): Either[PmTiles.Problem, Vector[Byte]] =
        val _ = reads.updateAndGet(_ :+ (offset -> count))
        PmTiles.slice(archive, offset, count)
    val index = obtained(PmTiles.Index.open(reader))
    assertEquals(reads.get().size, 2)
    val before = reads.get().size
    assertEquals(
      index.tile(PmTiles.Zoom.lifted(0), PmTiles.TileColumn.lifted(0L), PmTiles.TileRow.lifted(0L), reader),
      Right(Some(Vector[Byte](1, 2, 3, 4)))
    )
    assertEquals(reads.get().size, before + 1)
    assertEquals(reads.get().lastOption.map(pair => PmTiles.ByteCount.rawOf(pair._2)), Some(4L))
