package com.histmersion
package cli

import util.storage.{Files, Key, Location}

import munit.FunSuite

final class PluginProjectsSuite extends FunSuite:
  private val loader = getClass.getClassLoader
  private def templates: Files = Files
    .bundled(Location.Scratch, loader, Key("plugin-templates"))
    .fold(problems => fail(problems.toString), identity)

  test("every registered kind generates deterministic portable sources and grants"):
    val source = templates
    val kinds = source.read(Key("kinds.tsv")).toOption.getOrElse(fail("no kinds")).text.linesIterator.toVector
    assert(kinds.nonEmpty)
    kinds.foreach { row =>
      val columns = row.split('\t').toVector
      val kind = columns.headOption.getOrElse(fail("no kind"))
      val generated = PluginProjects
        .generated(source, id = "sample-plugin", kind = kind, pkg = "sample.plugin")
        .fold(sentence => fail(sentence), identity)
      assertEquals(
        PluginProjects.generated(source, id = "sample-plugin", kind = kind, pkg = "sample.plugin"),
        Right(generated)
      )
      val files = generated.toMap
      assertEquals(files.size, generated.size)
      assertEquals(
        files("resources/META-INF/services/com.histmersion.plugin.api.Plugin"),
        "sample.plugin.SamplePlugin\n"
      )
      assert(
        files("resources/META-INF/histmersion/grants/sample-plugin.conf").contains(
          columns.lastOption.getOrElse(fail("no grant"))
        )
      )
      assert(files("project.scala").contains("//> using repository m2Local"))
      assert(files("project.scala").contains("compileOnly.dep com.histmersion::histmersion-plugin-api:"))
      assert(files("SamplePlugin.scala").contains("import scala.language.experimental.safe"))
      assert(!files("Example.test.scala").contains("experimental.safe"))
      assert(
        !files.values.exists(text => text.contains("@id@") || text.contains("file:/") || text.contains("-experimental"))
      )
    }

  test("malformed names and unknown kinds are refused before writing files"):
    val source = templates
    Vector("../escape", "a/b", "a b", "-plugin", "Upper").foreach { id =>
      assert(PluginProjects.generated(source, id = id, kind = "source-fetcher", pkg = "sample").isLeft)
    }
    Vector("../sample", "a..b", "a;bad", "a/b").foreach { pkg =>
      assert(PluginProjects.generated(source, id = "sample", kind = "source-fetcher", pkg = pkg).isLeft)
    }
    assert(PluginProjects.generated(source, id = "sample", kind = "future-kind", pkg = "sample").isLeft)

  test("only local plugin commands are intercepted"):
    Vector("new", "repo", "kinds", "api-jar").foreach(command =>
      assert(PluginProjects.selected(Vector("plugin", command)))
    )
    assert(!PluginProjects.selected(Vector("plugin", "list")))
    assert(!PluginProjects.selected(Vector("plugin")))

  test("install location honors configured and tilde paths before platform defaults"):
    assertEquals(
      PluginProjects.installed(configured = "custom", home = "home", mac = true, executable = None),
      "custom"
    )
    assertEquals(
      PluginProjects.installed(configured = "~/custom", home = "home", mac = false, executable = None),
      "home/custom"
    )
    assertEquals(
      PluginProjects.installed(configured = "", home = "home", mac = true, executable = None),
      "home/Applications/Histmersion"
    )
    assertEquals(
      PluginProjects.installed(configured = "", home = "home", mac = false, executable = None),
      "home/.local/opt/histmersion"
    )

  test("plugin classes follow their ids when projects share a package"):
    val source = templates
    val services = Vector("sample-one", "sample-two").map { id =>
      PluginProjects
        .generated(source, id = id, kind = "secret-vault", pkg = "shared")
        .fold(
          sentence => fail(sentence),
          _.toMap.apply("resources/META-INF/services/com.histmersion.plugin.api.Plugin")
        )
    }
    assertEquals(services, Vector("shared.SampleOnePlugin\n", "shared.SampleTwoPlugin\n"))

  test("api-jar names the plugin API jar, or its sources, in the install's Maven repository at the templates' version"):
    val version = templates
      .read(Key("build.txt"))
      .fold(problems => fail(problems.toString), _.text.linesIterator.toVector(1))
    val jar = s"/opt/hm/maven/com/histmersion/histmersion-plugin-api_3/$version/histmersion-plugin-api_3-$version"
    assertEquals(
      PluginProjects.run(Vector("plugin", "api-jar"), install = "/opt/hm", home = ".", loader),
      Right(s"$jar.jar\n")
    )
    assertEquals(
      PluginProjects.run(Vector("plugin", "api-jar", "--sources"), install = "/opt/hm", home = ".", loader),
      Right(s"$jar-sources.jar\n")
    )
    assert(PluginProjects.run(Vector("plugin", "api-jar", "--bad"), install = "/opt/hm", home = ".", loader).isLeft)

  test("unknown and repeated flags are refused"):
    val prefix = Vector("plugin", "new", "sample")
    Vector(Vector("--kind"), Vector("--bad", "x"), Vector("--kind", "secret-vault", "--kind", "media-collection"))
      .foreach(arguments => assert(PluginProjects.run(prefix ++ arguments, install = ".", home = ".", loader).isLeft))

  test("generation preserves existing files and refuses an occupied project"):
    val directory = "target/plugin-projects-suite"
    val files = ProjectionFiles()
    assert(files.write(directory = directory, relative = "keep", text = "unchanged").isRight)
    assert(
      PluginProjects
        .run(Vector("plugin", "new", "sample", "--dir", directory), install = ".", home = ".", loader)
        .isLeft
    )
    assertEquals(files.read(s"$directory/keep").map(_.text), Right("unchanged"))
