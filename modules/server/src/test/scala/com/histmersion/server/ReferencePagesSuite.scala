package com.histmersion
package server

import api.kernel.operation.{Command, Surface, Surfaces}
import cli.kernel.Shell
import domain.automation.agents.AgentDefinition
import kernel.boundary.text.Show.shown
import util.storage.{Content, Files, Key, Location, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class ReferencePagesSuite extends FunSuite:
  private lazy val pages = ReferencePages.current

  test("every declared surface is registered by the production composition"):
    val composition = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition
    val references = composition.references
    assertEquals(references.map(_.id.shown).distinct.size, references.size)
    val expectedCommands =
      references.filter(_.surfaces.offered.contains(Surface.Cli)).map(_.command.words.map(_.shown).mkString(" ")).sorted
    assertEquals(composition.listing.commands.map(_.words.map(_.shown).mkString(" ")).sorted, expectedCommands)
    assertEquals(composition.listing.clashes.map(_.map(_.shown).mkString(" ")), Vector.empty)
    assertEquals(
      composition.tools.map(_.name.shown).sorted,
      references.filter(_.surfaces.offered.contains(Surface.Mcp)).map(_.id.shown).sorted
    )
    assertEquals(composition.requirements.all.map(_.id.shown).sorted, references.map(_.id.shown).sorted)
    assertEquals(composition.documented.size, references.count(_.surfaces.offered.contains(Surface.Rest)))
    assertEquals(composition.endpoints.map(_.endpoint.showShort).sorted, composition.documented.map(_.showShort).sorted)
    references.foreach(reference =>
      reference.surfaces match
        case Surfaces.All              => ()
        case Surfaces.Only(_, because) => assert(because.shown.trim.nonEmpty)
    )

  test("the pages cover every operation, tool, setting and bundled definition"):
    pages.references.foreach { reference =>
      assert(pages.rest.contains(ReferencePages.code(reference.id.shown)))
      if !reference.surfaces.offered.contains(Surface.Cli) then
        assert(pages.cli.contains(ReferencePages.code(reference.id.shown)))
      assert(pages.mcp.contains(ReferencePages.code(reference.id.shown)))
    }
    pages.commands.foreach(command =>
      assert(pages.cli.contains(ReferencePages.code("histmersion " + Shell.usage(command).takeWhile(_ != '\n'))))
    )
    pages.tools.foreach(tool => assert(pages.mcp.contains(ReferencePages.cell(tool.description))))
    pages.settings.settings.foreach(setting =>
      assert(pages.configuration.contains(ReferencePages.code(setting.key.shown)))
    )
    AgentDefinition.bundled.foreach(definition =>
      assert(pages.mcp.contains(ReferencePages.code(definition.name.shown)))
      definition.tools.foreach(tool => assert(pages.mcp.contains(ReferencePages.code(tool.shown))))
    )
    assert(pages.commands.exists(_.words.map(_.shown) == Vector("lint")))

  test("registry order cannot change generated Markdown or OpenAPI"):
    val shuffled = pages
      .modify(_.references)
      .using(_.reverse)
      .modify(_.commands)
      .using(_.reverse)
      .modify(_.tools)
      .using(_.reverse)
      .modify(_.settings.settings)
      .using(_.reverse)
      .modify(_.definitions)
      .using(_.reverse)
    assertEquals(shuffled.blocks, pages.blocks)
    assertEquals(shuffled.openApi, pages.openApi)
    assertEquals(ReferencePages.current.blocks, pages.blocks)

  test("OpenAPI links describe every indexed method and path"):
    val json = readFromString[Json](pages.openApi)
    pages.references.filter(_.surfaces.offered.contains(Surface.Rest)).foreach { reference =>
      val method = reference.command.method match
        case Command.Method.Get    => "get"
        case Command.Method.Post   => "post"
        case Command.Method.Put    => "put"
        case Command.Method.Patch  => "patch"
        case Command.Method.Delete => "delete"
      assert(
        ReferencePages.at(json, "paths", ReferencePages.path(reference.command), method).nonEmpty
      )
    }

  test("JSON canonicalization orders nested objects and preserves values and arrays"):
    val json = readFromString[Json]("""{"z":[{"b":true,"a":null},2],"a":"text"}""")
    val sorted = ReferencePages.sorted(json)
    assertEquals(writeToString(sorted), """{"a":"text","z":[{"a":null,"b":true},2]}""")
    assertEquals(writeToString(ReferencePages.sorted(sorted)), writeToString(sorted))
    assertEquals(ReferencePages.at(json, "a").flatMap(_.asString), Some("text"))
    assertEquals(ReferencePages.at(json, "missing"), None)
    assertEquals(ReferencePages.at(json, "a", "missing"), None)

  test("pretty JSON has no trailing layout whitespace and preserves string whitespace"):
    val json = readFromString[Json]("""{"empty":{},"text":" x \n "}""")
    val written = ReferencePages.pretty(json)
    assert(written.linesIterator.forall(line => line == line.stripTrailing()))
    assertEquals(readFromString[Json](written), json)

  test("generated cells cannot introduce Markdown links, table columns or HTML"):
    assertEquals(
      ReferencePages.cell("a|`[x](y)` <tag> & *z* _v_\\\r\nb"),
      "a&#124;&#96;&#91;x&#93;(y)&#96; &lt;tag&gt; &amp; &#42;z&#42; &#95;v&#95;&#92;<br>b"
    )
    assertEquals(ReferencePages.code("<x>"), "<code>&lt;x&gt;</code>")
    assertEquals(
      ReferencePages.table(Vector("one", "two"), Vector(Vector("a", "b"))),
      "| one | two |\n| --- | --- |\n| a | b |\n"
    )

  test("generation preserves prose and is idempotent while check rejects stale content"):
    val block = ReferencePages.Block(Key("test.md"), name = "TEST", body = "new | text\n")
    val old = "hand-written before\n\n" + block.begin + "\nold\n" + block.end + "\n\nhand-written after\n"
    val fresh = block.replace(old).fold(fail(_), identity)
    assertEquals(fresh, "hand-written before\n\n" + block.rendered + "\n\nhand-written after\n")
    assertEquals(block.replace(fresh), Right(fresh))
    assert(block.check(old).swap.toOption.exists(_.contains("STALE")))
    assertEquals(block.check(fresh), Right(()))
    assert(block.modify(_.body).setTo("new operation").check(fresh).isLeft)
    assert(block.replace("no markers").isLeft)
    assert(block.replace(block.end + "\n" + block.begin).isLeft)
    assert(block.replace(old + block.begin + "\n" + block.end).isLeft)

  test("stale checking refuses changed settings and tools without writing files"):
    Files
      .temporary(Location.Scratch) {
        val files = summon[Files]
        val prefix = Key("docs/user-guide/reference")
        pages.blocks.foreach(block =>
          files
            .write(prefix / block.page, Content.utf8(block.rendered + "\n"))
            .fold(problems => fail(problems.toString), identity)
        )
        files
          .write(prefix / Key("openapi.json"), Content.utf8(pages.openApi))
          .fold(problems => fail(problems.toString), identity)
        ReferencePages.run(files.path(Key.Root), check = true)
        assertEquals(ReferencePages.repository(files.path(prefix)), files.path(Key.Root))
        pages.blocks
          .filter(block => block.page == Key("configuration.md") || block.page == Key("mcp-tools.md"))
          .foreach { block =>
            val key = prefix / block.page
            val stale = block.modify(_.body).setTo("stale").rendered + "\n"
            files.write(key, Content.utf8(stale)).fold(problems => fail(problems.toString), identity)
            val error = intercept[IllegalArgumentException](ReferencePages.run(files.path(Key.Root), check = true))
            assert(error.getMessage.contains("STALE"))
            assertEquals(files.read(key).map(_.text), Right(stale))
            ReferencePages.run(files.path(Key.Root), check = false)
            ReferencePages.run(files.path(Key.Root), check = true)
          }
        val schema = prefix / Key("openapi.json")
        files.write(schema, Content.utf8("{}\n")).fold(problems => fail(problems.toString), identity)
        val error = intercept[IllegalArgumentException](ReferencePages.run(files.path(Key.Root), check = true))
        assert(error.getMessage.contains("openapi.json"))
        assertEquals(files.read(schema).map(_.text), Right("{}\n"))
      }
      .fold(problems => fail(problems.toString), identity)

  test("checked-in reference pages match a fresh generation"):
    ReferencePages.run(ReferencePages.repository(Root(".")), check = true)
