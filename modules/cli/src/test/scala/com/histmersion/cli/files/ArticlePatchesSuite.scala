package com.histmersion
package cli.files

import api.kernel.operation.Command
import api.research.articles.ArticleOperations
import cli.ProjectionFiles
import cli.kernel.{Fields, Invocation}
import kernel.boundary.cli.NewtypeCli.spelled
import util.storage.{Content, Files, Key, Location}

import hearth.kindlings.jsoniterjson.Json
import munit.FunSuite

final class ArticlePatchesSuite extends FunSuite:
  private def temporary(use: Files^ => Unit): Unit =
    val result = Files.temporary(Location.Scratch)(use(summon[Files]))
    assert(result.isRight, result.toString)

  private def write(files: Files^, key: Key, text: String): String =
    assert(files.write(key, Content.utf8(text)).isRight)
    files.path(key).spelled

  private def projected(command: Command, arguments: Vector[String]): Either[String, Invocation] =
    Invocation
      .of(Command.Listing(Vector(command)), command.words.map(_.spelled) ++ arguments)
      .left
      .map(_.map(_.sentence).mkString("; "))
      .flatMap(Fields.projected(_, ProjectionFiles()))

  private def patch(arguments: String*): Either[String, Invocation] =
    projected(ArticleOperations.command(ArticleOperations.PatchArticle), Vector("slug") ++ arguments)

  private def body(invocation: Either[String, Invocation]): Json =
    val prepared = invocation.getOrElse(fail(invocation.toString))
    Fields.decoded(prepared.body.getOrElse(fail("no body"))).getOrElse(fail("invalid JSON"))

  private def at(value: Json, path: String*): Option[Json] = Fields.at(value, path.toVector)

  test("no patch flags produce an empty patch"):
    assertEquals(body(patch()).asObject.map(_.fields.size), Some(0))

  test("JSON provides the baseline and flags replace their named parts"):
    val value = body(
      patch(
        "--patch",
        """{"title":"JSON title","summary":"JSON summary","kind":"concept"}""",
        "--title",
        "Flag title",
        "--kind",
        "report"
      )
    )
    assertEquals(at(value, "title").flatMap(_.asString), Some("Flag title"))
    assertEquals(at(value, "summary").flatMap(_.asString), Some("JSON summary"))
    assertEquals(at(value, "kind").flatMap(_.asString), Some("report"))

  test("body and append files override JSON verbatim, keeping frontmatter for patches"):
    temporary { files =>
      val contents = "---\ntype: concept\n---\n\n# Body\n"
      val path = write(files, Key("body.md"), contents)
      val append = write(files, Key("append.md"), "\n## Added\n")
      val value =
        body(patch("--patch", """{"body":"old","append":"old append"}""", "--body-file", path, "--append-file", append))
      assertEquals(at(value, "body").flatMap(_.asString), Some(contents))
      assertEquals(at(value, "append").flatMap(_.asString), Some("\n## Added\n"))
      assert(patch("--body-file", files.path(Key("missing.md")).spelled).isLeft)
    }

  test("tag flags replace the whole JSON tag patch and preserve explicit empty replacements"):
    val value = body(
      patch(
        "--patch",
        """{"tags":{"add":["old"],"remove":["gone"],"replace":["baseline"]}}""",
        "--tags-add",
        " a, b ,,",
        "--tags-replace",
        ""
      )
    )
    assertEquals(at(value, "tags", "add").flatMap(_.asArray).map(_.flatMap(_.asString)), Some(Vector("a", "b")))
    assertEquals(at(value, "tags", "remove"), None)
    assertEquals(at(value, "tags", "replace").flatMap(_.asArray).map(_.size), Some(0))

  test("period and regions flags project signed years and CSV values"):
    val value =
      body(patch("--period", "-1300,-1100", "--regions", " Levant, Egypt ", "--if-updated-at", "2020-01-01T00:00:00Z"))
    assertEquals(at(value, "period", "start").flatMap(_.asNumber).flatMap(_.toLong), Some(-1300L))
    assertEquals(at(value, "period", "end").flatMap(_.asNumber).flatMap(_.toLong), Some(-1100L))
    assertEquals(at(value, "regions").flatMap(_.asArray).map(_.flatMap(_.asString)), Some(Vector("Levant", "Egypt")))
    assertEquals(at(value, "ifUpdatedAt").flatMap(_.asString), Some("2020-01-01T00:00:00Z"))
    Vector("1", "a,b", ",1,2", "1,2,", "1,,2").foreach(value => assert(patch("--period", value).isLeft))

  test("coverage flags replace the JSON filter and combine period with every filter dimension"):
    val value = body(
      patch(
        "--patch",
        """{"filter":{"query":"old","authors":["old"]}}""",
        "--filter-query",
        " Theseus ",
        "--filter-topics",
        "myth, attica",
        "--filter-tags",
        "tag",
        "--filter-status",
        "read,new",
        "--filter-places",
        "Athens",
        "--filter-period",
        "-1500,-400",
        "--extra-query",
        " one ",
        "--extra-query",
        "two"
      )
    )
    assertEquals(at(value, "filter", "query").flatMap(_.asString), Some("Theseus"))
    assertEquals(at(value, "filter", "authors"), None)
    assertEquals(at(value, "filter", "from").flatMap(_.asNumber).flatMap(_.toLong), Some(-1500L))
    assertEquals(at(value, "filter", "to").flatMap(_.asNumber).flatMap(_.toLong), Some(-400L))
    Vector("topics", "tags", "status", "places", "extraQueries").foreach(name =>
      assert(at(value, "filter", name).flatMap(_.asArray).exists(_.nonEmpty))
    )
    assertEquals(
      at(value, "filter", "extraQueries").flatMap(_.asArray).map(_.flatMap(_.asString)),
      Some(Vector("one", "two"))
    )

  test("clear-filter clears the JSON filter and refuses conflicting flags"):
    val value = body(patch("--patch", """{"filter":{"query":"old"}}""", "--clear-filter"))
    assertEquals(at(value, "filter").flatMap(_.asObject).map(_.fields.size), Some(0))
    assert(patch("--clear-filter", "--filter-query", "q").isLeft)
    assert(patch("--clear-filter", "--extra-query", "q").isLeft)
    val kept = body(patch("--patch", """{"filter":{"query":"kept"}}"""))
    assertEquals(at(kept, "filter", "query").flatMap(_.asString), Some("kept"))

  test("repeated reasons append to JSON and retain removals and equals signs in prose"):
    val value = body(
      patch(
        "--patch",
        """{"reasons":[{"citekey":"base","reason":"base reason"}]}""",
        "--reason",
        "first=why = so",
        "--reason",
        "second="
      )
    )
    val reasons = at(value, "reasons").flatMap(_.asArray)
    assertEquals(reasons.map(_.size), Some(3))
    assertEquals(reasons.flatMap(_.lift(1)).flatMap(at(_, "reason")).flatMap(_.asString), Some("why = so"))
    assertEquals(reasons.flatMap(_.lift(2)).flatMap(at(_, "reason")).flatMap(_.asString), Some(""))
    assert(patch("--reason", "no equals").isLeft)

  test("critique reasons append after JSON and accept wiki keys and every master's arrow spelling"):
    val value = body(
      patch(
        "--patch",
        """{"critiqueReasons":[{"src":"a","dst":"b","reason":"base"}]}""",
        "--critique-reason",
        "first>second=why",
        "--critique-reason",
        "[[third]] -> fourth=",
        "--critique-reason",
        "[[ fifth ]] → sixth=why"
      )
    )
    val reasons = at(value, "critiqueReasons").flatMap(_.asArray)
    assertEquals(reasons.map(_.size), Some(4))
    assertEquals(reasons.flatMap(_.lift(2)).flatMap(at(_, "src")).flatMap(_.asString), Some("third"))
    assertEquals(reasons.flatMap(_.lift(2)).flatMap(at(_, "dst")).flatMap(_.asString), Some("fourth"))
    assertEquals(reasons.flatMap(_.lift(2)).flatMap(at(_, "reason")).flatMap(_.asString), Some(""))
    assertEquals(reasons.flatMap(_.lift(3)).flatMap(at(_, "src")).flatMap(_.asString), Some("fifth"))
    assertEquals(reasons.flatMap(_.lift(3)).flatMap(at(_, "dst")).flatMap(_.asString), Some("sixth"))
    assert(patch("--critique-reason", "first=no pair").isLeft)

  test("strict stays a query parameter and local projection options never leak to HTTP"):
    val invocation = patch("--strict", "--title", "title").getOrElse(fail("no patch"))
    assertEquals(invocation.query, Vector("strict" -> "true"))
    assert(patch("--patch", "{bad").isLeft)
    assert(patch("--unknown", "value").isLeft)

  test("patch's --json is the output switch, as on every command, and --patch takes the baseline"):
    val invocation = patch("--json", "--patch", """{"title":"JSON title"}""").getOrElse(fail("no patch"))
    assertEquals(invocation.output, Invocation.Output.Json)
    assertEquals(invocation.query, Vector.empty)
    assertEquals(at(body(Right(invocation)), "title").flatMap(_.asString), Some("JSON title"))
    assertEquals(patch("--title", "t").map(_.output), Right(Invocation.Output.Plain))
    assert(patch("--json", "{}").isLeft)

  test("check body-file strips BOM and CRLF frontmatter while preserving a plain draft"):
    temporary { files =>
      val path = write(files, Key("body.md"), "\ufeff---\r\nslug: ignored\r\n---\r\n\r\n# Draft\r\n")
      val command = ArticleOperations.command(ArticleOperations.CheckDraft)
      val value = body(projected(command, Vector("slug", "--body-file", path, "--kind", "index")))
      assertEquals(at(value, "body").flatMap(_.asString), Some("\r\n# Draft\r\n"))
      assertEquals(at(value, "kind").flatMap(_.asString), Some("index"))
      val plain = write(files, Key("plain.md"), "\n# Plain\n")
      assertEquals(
        at(body(projected(command, Vector("slug", "--body-file", plain))), "body").flatMap(_.asString),
        Some("\n# Plain\n")
      )
    }

  test("check edits-file reads a JSON list and refuses malformed files and conflicting drafts"):
    temporary { files =>
      val edits = write(files, Key("edits.json"), """[{"op":"replace","anchor":"old","text":"new"}]""")
      val command = ArticleOperations.command(ArticleOperations.CheckDraft)
      assertEquals(
        at(body(projected(command, Vector("slug", "--edits-file", edits))), "edits").flatMap(_.asArray).map(_.size),
        Some(1)
      )
      assert(projected(command, Vector("slug")).isLeft)
      assert(projected(command, Vector("slug", "--edits-file", edits, "--body-file", edits)).isLeft)
      val invalid = write(files, Key("bad.json"), "{}")
      assert(projected(command, Vector("slug", "--edits-file", invalid)).isLeft)
    }

  test("check's JSON output flag survives file projection without becoming part of the HTTP body or query"):
    temporary { files =>
      val path = write(files, Key("body.md"), "# Draft\n")
      val invocation = projected(
        ArticleOperations.command(ArticleOperations.CheckDraft),
        Vector("slug", "--json", "--body-file", path)
      ).getOrElse(fail("no invocation"))
      assertEquals(invocation.output, Invocation.Output.Json)
      assertEquals(invocation.query, Vector.empty)
      assertEquals(
        at(Fields.decoded(invocation.body.getOrElse(fail("no body"))).getOrElse(fail("bad body")), "body")
          .flatMap(_.asString),
        Some("# Draft\n")
      )
    }
