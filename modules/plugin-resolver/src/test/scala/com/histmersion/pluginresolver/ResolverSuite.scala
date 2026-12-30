package com.histmersion
package pluginresolver

import domain.kernel.problem.{Fault, Problems}
import util.console.Console
import util.storage.{Content, Files, Key, Location, Root}

import munit.FunSuite

import java.io.ByteArrayOutputStream
import java.util.zip.{ZipEntry, ZipOutputStream}

import scala.collection.mutable.ListBuffer
import scala.util.Using

final class ResolverSuite extends FunSuite:
  private def fixture(test: Files => Unit): Unit =
    value(Files.temporary(Location.RelinkKit)(test(summon[Files])))

  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  private def pom(group: String, artifact: String, version: String, dependency: String = ""): Content =
    Content.utf8(
      s"<project><modelVersion>4.0.0</modelVersion><groupId>$group</groupId><artifactId>$artifact</artifactId><version>$version</version>$dependency</project>"
    )

  private def jar(metadata: Option[Content] = None): Content =
    val bytes = ByteArrayOutputStream()
    Using.resource(ZipOutputStream(bytes)) { output =>
      output.putNextEntry(ZipEntry("fixture"))
      output.write(Array[Byte](1, 2, 3))
      output.closeEntry()
      metadata.foreach { content =>
        output.putNextEntry(ZipEntry("META-INF/maven/g/plugin/pom.xml"))
        output.write(Array.from(content.toBytes))
        output.closeEntry()
      }
    }
    Content.of(IArray.unsafeFromArray(bytes.toByteArray))

  private val quiet: Console = new Console:
    def line(text: String): Unit = ()
    def problem(text: String): Unit = ()

  test("parse flags and preserve plugin order; refuse missing and unknown options"):
    val request = value(Resolver.parse(List("resolve", "--kit", "kit", "--lib", "lib", "--check", "b.jar", "a.jar")))
    assertEquals(request.kit, Root("kit"))
    assertEquals(request.lib, Root("lib"))
    assert(request.check)
    assertEquals(request.jars, List(Root("b.jar"), Root("a.jar")))
    List(List("resolve"), List("resolve", "--kit"), List("bad"), List("resolve", "--unknown")).foreach(arguments =>
      assert(Resolver.parse(arguments).isLeft)
    )

  test("module parsing is invariant to ordering and keeps every malformed row"):
    val lines = List("g:b:2", "g:a:1")
    assertEquals(value(Resolver.shipped(lines)), value(Resolver.shipped(lines.reverse)))
    assert(Resolver.shipped(lines :+ "g:a:2").isLeft)
    assertEquals(Resolver.shipped(List("g:a", "broken")).left.toOption.map(_.toVector.size), Some(2))

  test("conflicts are sorted and idempotent and allow equal or older versions"):
    val modules = Map("g:a" -> "2.0", "g:b" -> "1.9")
    val dependencies = List(
      Resolver.Coordinates(group = "g", artifact = "a", version = "2.0"),
      Resolver.Coordinates(group = "g", artifact = "b", version = "1.10")
    )
    assertEquals(
      Resolver.conflicts(dependencies, modules),
      Resolver.conflicts(dependencies.reverse ++ dependencies, modules)
    )
    assertEquals(Resolver.conflicts(dependencies, modules).size, 1)
    assertEquals(
      Resolver.conflicts(List(Resolver.Coordinates(group = "g", artifact = "a", version = "1.0")), modules),
      Nil
    )

  test("read direct and inherited Maven coordinates and refuse unresolved properties"):
    val expected = Resolver.Coordinates(group = "g", artifact = "plugin", version = "1")
    assertEquals(value(Resolver.coordinates(pom(group = "g", artifact = "plugin", version = "1"))), expected)
    assertEquals(
      value(
        Resolver.coordinates(
          Content.utf8(
            "<project><parent><groupId>g</groupId><version>1</version></parent><artifactId>plugin</artifactId></project>"
          )
        )
      ),
      expected
    )
    assert(Resolver.coordinates(pom(group = "g", artifact = "plugin", version = "${unknown}")).isLeft)
    assert(
      Resolver
        .coordinates(
          Content.utf8(
            "<project><parent><groupId>g</groupId><artifactId>parent</artifactId><version>1</version></parent></project>"
          )
        )
        .isLeft
    )

  test("XML cannot resolve external entities and malformed XML returns a kernel fault"):
    val xml = Content.utf8("<!DOCTYPE project [<!ENTITY leak SYSTEM 'file:///unreachable'>]><project>&leak;</project>")
    List(xml, Content.utf8("<project>")).foreach { content =>
      assert(Resolver.coordinates(content).isLeft)
    }

  test("unexpected exceptions become kernel faults"):
    val result = Resolver.attempted[Unit](throw IllegalStateException("private failure detail"))
    assert(result.left.toOption.exists(_.toVector.exists {
      case Fault(_, _, _) => true
      case _              => false
    }))

  test("CLI failures use outcome exit codes and never print outside exception text"):
    val messages = ListBuffer.empty[String]
    val console = new Console:
      def line(text: String): Unit = ()
      def problem(text: String): Unit = messages += text
    assertEquals(Resolver.run(Nil, console), 1)
    assert(messages.exists(_.contains("usage:")))
    messages.clear()
    val privatePath = "private-file-name\u0000"
    assertEquals(Resolver.run(List("resolve", "--kit", privatePath, "--lib", "lib"), console), 7)
    assertEquals(messages.toList, List("pluginResolver: storage or repository operation failed"))

  test("resolve a local Maven repository, preserve check mode and exclude shipped jars"):
    fixture { files =>
      value(files.write(Key("kit/modules"), Content.utf8("g:provided:1\n")))
      List("provided", "needed").foreach { artifact =>
        val directory = artifact match
          case "provided" => Key("repository/g/provided/1")
          case _          => Key("repository/g/needed/1")
        val jarName = if artifact == "provided" then Key("provided-1.jar") else Key("needed-1.jar")
        val pomName = if artifact == "provided" then Key("provided-1.pom") else Key("needed-1.pom")
        value(files.write(directory / jarName, jar()))
        value(files.write(directory / pomName, pom(group = "g", artifact = artifact, version = "1")))
      }
      value(files.write(Key("plugin-1.jar"), jar()))
      val dependencies = "<dependencies>" + List("provided", "needed")
        .map(artifact =>
          s"<dependency><groupId>g</groupId><artifactId>$artifact</artifactId><version>1</version></dependency>"
        )
        .mkString + "</dependencies>"
      value(
        files.write(
          Key("plugin-1.pom"),
          pom(group = "g", artifact = "plugin", version = "1", dependency = dependencies)
        )
      )
      def request(check: Boolean, repositories: List[String]): Resolver.Request =
        Resolver.Request(
          kit = files.path(Key("kit")),
          lib = files.path(Key("lib")),
          repositories,
          check,
          jars = List(files.path(Key("plugin-1.jar")))
        )
      val repository = files.path(Key("repository")).uri.toString
      value(Resolver.resolve(request(check = true, repositories = List(repository)), quiet))
      assert(!files.exists(Key("lib")))
      value(Resolver.resolve(request(check = false, repositories = List(repository)), quiet))
      assertEquals(value(files.read(Key("lib/classpath"))).text, "needed-1.jar\n")
      val before = value(files.read(Key("lib/inputs"))).text
      value(Resolver.resolve(request(check = false, repositories = Nil), quiet))
      assertEquals(value(files.read(Key("lib/inputs"))).text, before)
      value(files.write(Key("kit/modules"), Content.utf8("g:provided:0\n")))
      assert(Resolver.resolve(request(check = false, repositories = Nil), quiet).isLeft)
      assertEquals(value(files.read(Key("lib/inputs"))).text, before)
    }

  test("embedded POMs resolve and missing plugins fail without creating the library"):
    fixture { files =>
      value(files.write(Key("kit/modules"), Content.utf8("")))
      value(files.write(Key("plugin.jar"), jar(Some(pom(group = "g", artifact = "embedded", version = "1")))))
      val library = files.path(Key("lib"))
      val request = Resolver.Request(
        kit = files.path(Key("kit")),
        lib = library,
        repositories = Nil,
        check = false,
        jars = List(files.path(Key("plugin.jar")))
      )
      value(Resolver.resolve(request, quiet))
      assertEquals(value(files.read(Key("lib/classpath"))).text, "")
      value(files.delete(Key("lib")))
      value(files.delete(Key("plugin.jar")))
      assert(Resolver.resolve(request, quiet).isLeft)
      assert(!files.exists(Key("lib")))
    }
