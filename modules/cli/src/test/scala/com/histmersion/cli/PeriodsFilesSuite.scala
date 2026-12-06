package com.histmersion.cli

import com.histmersion.kernel.Newtype
import com.histmersion.util.storage.{Content, Files, Key, Location, Root}
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class PeriodsFilesSuite extends FunSuite:
  private type Raw = Raw.T
  private object Raw extends Newtype[String, Pure]:
    def of(raw: String): Raw = carry(raw)

  private val dir = "target/periods-files-suite"
  private val root = Root.lift.parsed(Raw.of(dir)).toOption.getOrElse(fail("no root"))
  private val content = """{"authorities":{"p0test":{}}}"""
  private val dump = s"$dir/dump.json"

  private def writeDump(): Unit =
    val written = Files.mount(Location.Scratch, root).flatMap(_.write(Key("dump.json"), Content.utf8(content)))
    assert(written.isRight, written.toString)

  test("periods import reads the file on the CLI side and sends it as the body"):
    writeDump()
    assertEquals(
      PeriodsFiles.arguments(Vector("periods", "import", dump, "--collection", "p0ds9qj")),
      Right(Vector("periods", "import", "--body", content, "--collection", "p0ds9qj"))
    )

  test("periods import keeps repeated options"):
    assertEquals(
      PeriodsFiles.arguments(
        Vector("periods", "import", dump, "--collection", "a", "--collection", "b", "--dataset", "seed")
      ),
      Right(
        Vector("periods", "import", "--body", content, "--collection", "a", "--collection", "b", "--dataset", "seed")
      )
    )

  test("periods import without a file is refused"):
    assertEquals(
      PeriodsFiles.arguments(Vector("periods", "import")),
      Left("the command needs its file: histmersion periods import <file.json>")
    )

  test("periods import of a missing file names it"):
    assert(
      PeriodsFiles
        .arguments(Vector("periods", "import", s"$dir/nope.json"))
        .left
        .toOption
        .exists(_.contains("no such file"))
    )

  test("periods seed --file sends the file as an import under the seed dataset"):
    assertEquals(
      PeriodsFiles.arguments(Vector("periods", "seed", "--file", dump)),
      Right(Vector("periods", "import", "--dataset", "seed", "--body", content))
    )

  test("periods seed --file=<path> is read the same way"):
    assertEquals(
      PeriodsFiles.arguments(Vector("periods", "seed", s"--file=$dump")),
      Right(Vector("periods", "import", "--dataset", "seed", "--body", content))
    )

  test("periods seed --file together with --replace is refused"):
    assertEquals(
      PeriodsFiles.arguments(Vector("periods", "seed", "--file", dump, "--replace")),
      Left("--replace applies to the bundled seed, not to --file")
    )

  test("periods seed without --file is left as the bundled seed"):
    assertEquals(
      PeriodsFiles.arguments(Vector("periods", "seed", "--replace")),
      Right(Vector("periods", "seed", "--replace"))
    )

  test("other commands are untouched"):
    assertEquals(
      PeriodsFiles.arguments(Vector("periods", "search", "--q", "minoan")),
      Right(Vector("periods", "search", "--q", "minoan"))
    )
    assertEquals(
      PeriodsFiles.arguments(Vector("bookmarks", "list")),
      Right(Vector("bookmarks", "list"))
    )
