package com.histmersion
package plugin.api

import munit.FunSuite

import java.io.ByteArrayOutputStream
import java.util.zip.{ZipEntry, ZipOutputStream}

final class ZipSuite extends FunSuite:
  private def archive(entries: Vector[(String, String)]): IArray[Byte] =
    val bytes = ByteArrayOutputStream()
    val zip = ZipOutputStream(bytes)
    try
      entries.foreach { (name, body) =>
        zip.putNextEntry(ZipEntry(name))
        zip.write(Text.utf8Bytes(body).iterator.toArray)
        zip.closeEntry()
      }
    finally zip.close()
    IArray.from(bytes.toByteArray)

  test("the first usable file is decoded, skipping directories and Mac metadata"):
    val bytes = archive(
      Vector("__MACOSX/._data" -> "metadata", "data/" -> "", "data/places.json" -> "κόσμος", "later" -> "ignored")
    )
    assertEquals(Zip.first(bytes).map(Text.utf8), Right("κόσμος"))
    assertEquals(Zip.first(bytes).map(Text.utf8), Right("κόσμος"))

  test("empty archives, metadata-only archives and damaged input are failures"):
    Vector(archive(Vector.empty), archive(Vector("__MACOSX/" -> "")), Text.utf8Bytes("not a zip")).foreach { bytes =>
      assertEquals(Zip.first(bytes).left.map(identity), Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)))
    }

  test("an entry that expands past a hundred times the archive is refused, not read into memory"):
    val bomb = archive(Vector("bomb.txt" -> ("0" * 4000000)))
    assert(bomb.length * 100 < 4000000, bomb.length.toString)
    assertEquals(Zip.first(bomb).left.map(identity), Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)))

  test("case conversion uses the root locale"):
    assertEquals(Text.lower("ISTANBUL"), "istanbul")
