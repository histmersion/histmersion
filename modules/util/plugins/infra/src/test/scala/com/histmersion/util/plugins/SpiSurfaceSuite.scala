package com.histmersion
package util.plugins

import kernel.Newtype
import plugin.api.Plugin
import util.storage.{Files, Key, Location, Root}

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

  test("generation 22 keeps every signature of generation 21 and adds the plan read to AiRuntime"):
    val earlier = SpiSurfaceSuite.recorded(Plugin.Spi(21))
    val current = SpiSurfaceSuite.recorded(Plugin.Spi(22))
    assertEquals(earlier.filterNot(current.toSet), Vector.empty)
    val added = current.filterNot(earlier.toSet)
    assert(
      added.exists(_.startsWith("method 1 plan (Lcom/histmersion/plugin/api/AiRuntime$Plan$Request;")),
      added.take(5)
    )
    assert(added.exists(_.startsWith("class 49 com/histmersion/plugin/api/AiRuntime$Plan$Window ")), added.take(5))

  test("generation 23 keeps every signature of generation 22 and adds the held conversation and the login check"):
    val earlier = SpiSurfaceSuite.recorded(Plugin.Spi(22))
    val current = SpiSurfaceSuite.recorded(Plugin.Spi(23))
    assertEquals(earlier.filterNot(current.toSet), Vector.empty)
    val added = current.filterNot(earlier.toSet)
    assert(added.exists(_.startsWith("method 1025 converse (Lcom/histmersion/plugin/api/AiRun$Launch;")), added.take(8))
    assert(
      added.exists(_.startsWith("method 1 login (Lcom/histmersion/plugin/api/AiRuntime$Login$Request;")),
      added.take(8)
    )

  test("generation 25 keeps every signature of generation 24 and adds the charged AI failure"):
    val earlier = SpiSurfaceSuite.recorded(Plugin.Spi(24))
    val current = SpiSurfaceSuite.recorded(Plugin.Spi(25))
    assertEquals(earlier.filterNot(current.toSet), Vector.empty)
    val added = current.filterNot(earlier.toSet)
    assert(added.exists(_.startsWith("class 16433 com/histmersion/plugin/api/AiFailure$Charged ")), added.take(5))
    assert(
      added.forall(line =>
        line.contains("AiFailure$Charged") || line.startsWith("method ") || line.startsWith("field ")
      ),
      added
    )

  test("generation 26 keeps every signature of generation 25 and adds the launch and the vault's batch"):
    val earlier = SpiSurfaceSuite.recorded(Plugin.Spi(25))
    val current = SpiSurfaceSuite.recorded(Plugin.Spi(26))
    assertEquals(earlier.filterNot(current.toSet), Vector.empty)
    val added = current.filterNot(earlier.toSet)
    assert(
      added.exists(_.startsWith("method 1025 launch (Lcom/histmersion/plugin/api/Processes$Launch;")),
      added.take(8)
    )
    assert(added.exists(_.startsWith("method 1 resolveAll (Lscala/collection/immutable/Vector;")), added.take(8))

  test("the surface reader rejects an invalid classfile"):
    intercept[IllegalArgumentException](SpiSurface.of(Vector[Byte](0, 0, 0, 0)))

object SpiSurfaceSuite:
  type Directory = Directory.T
  object Directory extends Newtype[String, Pure]:
    def snapshot(spi: Plugin.Spi): Directory = carry(s"../../../../modules/plugin-api/spi/${spi.plain}")
    def compiled: Directory =
      val output = s"target/out/jvm/scala-${Properties.versionNumberString}/"
      val location = classOf[Plugin].getProtectionDomain.getCodeSource.getLocation.getPath
      require(location.contains(output), s"$location is not in $output")
      val module = location.substring(location.indexOf(output) + output.length).takeWhile(_ != '/')
      carry(s"../../../../$output$module/classes/com/histmersion/plugin/api")

  def recorded(spi: Plugin.Spi): Vector[String] =
    Files
      .existing(Location.Scratch, Root.lift.rewrapped(Directory.snapshot(spi)))
      .flatMap(files => files.read(Key("plugin-api-api.txt")))
      .fold(p => throw IllegalStateException(p.toString), _.text.linesIterator.toVector)

  def compiled: Vector[String] =
    val files = Files
      .existing(Location.Scratch, Root.lift.rewrapped(Directory.compiled))
      .fold(p => throw IllegalStateException(p.toString), identity)
    classKeys(files, Key.Root).sorted[Key].flatMap(key => SpiSurface.of(loaded(key)))

  private def classKeys(files: Files^, prefix: Key): Vector[Key] =
    files.list(prefix).fold(p => throw IllegalStateException(p.toString), identity).flatMap { key =>
      if keyName(key).endsWith(".class") then Vector(key)
      else if keyName(key.name).contains('.') then Vector.empty
      else classKeys(files, key)
    }

  private def loaded(key: Key): Vector[Byte] =
    val resource = s"com/histmersion/plugin/api/${keyName(key)}"
    val stream = Option(classOf[Plugin].getClassLoader.getResourceAsStream(resource))
      .getOrElse(throw IllegalStateException(s"$resource is not on the test class path"))
    try stream.readAllBytes().toVector
    finally stream.close()

  private def keyName(key: Key): String = Name.lift.carried(key).text

  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    extension (name: Name) def text: String = unwrap(name)
