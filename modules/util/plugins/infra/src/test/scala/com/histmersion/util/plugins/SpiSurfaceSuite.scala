package com.histmersion.util.plugins

import com.histmersion.kernel.Newtype
import com.histmersion.plugin.api.Plugin
import com.histmersion.util.storage.{Files, Key, Location, Root}
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import scala.util.Properties

final class SpiSurfaceSuite extends FunSuite:
  test("G99: the public JVM signatures match the declared SPI generation"):
    val files = Files
      .existing(Location.Scratch, Root.lift.rewrapped(SpiSurfaceSuite.Directory.snapshot(Plugin.Spi.current)))
      .fold(p => fail(p.toString), identity)
    val expected = files.read(Key("plugin-api-api.txt")).fold(p => fail(p.toString), _.text.linesIterator.toVector)
    val actual = SpiSurfaceSuite.compiled
    assert(actual.nonEmpty)
    assertEquals(actual, expected)

  test("the surface reader rejects an invalid classfile"):
    intercept[IllegalArgumentException](SpiSurface.of(Vector[Byte](0, 0, 0, 0)))

object SpiSurfaceSuite:
  type Directory = Directory.T
  object Directory extends Newtype[String, Pure]:
    def snapshot(spi: Plugin.Spi): Directory = carry(s"../../../../modules/plugin-api/spi/${spi.plain}")
    def compiled: Directory = carry(
      s"../../../../target/out/jvm/scala-${Properties.versionNumberString}/plugin-api/classes/com/histmersion/plugin/api"
    )

  def compiled: Vector[String] =
    val files = Files
      .existing(Location.Scratch, Root.lift.rewrapped(Directory.compiled))
      .fold(p => throw IllegalStateException(p.toString), identity)
    classKeys(files, Key.Root).sorted[Key].flatMap { key =>
      val content = files.read(key).fold(p => throw IllegalStateException(p.toString), identity)
      SpiSurface.of(content.toBytes.toVector)
    }

  private def classKeys(files: Files^, prefix: Key): Vector[Key] =
    files.list(prefix).fold(p => throw IllegalStateException(p.toString), identity).flatMap { key =>
      if keyName(key).endsWith(".class") then Vector(key) else classKeys(files, key)
    }

  private def keyName(key: Key): String = Name.lift.carried(key).text

  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    extension (name: Name) def text: String = unwrap(name)
