package com.histmersion
package server

import com.histmersion.config.AppConfig
import com.histmersion.domain.library.ingest.{ToolFiles, Upload}
import com.histmersion.util.problem.Text.sentence
import org.ekrich.config.ConfigFactory

import java.nio.file.{Files, Path}

class ServerToolFilesSuite extends munit.FunSuite:

  private def files(corpusDir: String): ServerToolFiles =
    val cfg = AppConfig.load(ConfigFactory.parseMap(java.util.Map.of("HISTMERSION_CORPUS_DIR", corpusDir)))
    ServerToolFiles(() => cfg)

  private val corpus = FunFixture[Path](
    setup = _ => {
      val dir = Files.createTempDirectory("histmersion-tool-files")
      val _ = Files.write(dir.resolve("paper.pdf"), Array[Byte](37, 80, 68, 70))
      dir
    },
    teardown = dir => {
      val _ = Files.deleteIfExists(dir.resolve("paper.pdf"))
      val _ = Files.deleteIfExists(dir)
    }
  )

  corpus.test("without corpus.dir a path is refused, naming the setting, and nothing is read"): dir =>
    val outside = dir.resolve("paper.pdf").toString
    List("", "   ").foreach { unset =>
      val refused = files(unset).file(ToolFiles.Path(s"$outside"))
      assertEquals(refused.left.map(_.sentence), Left("histmersion.corpus.dir is empty"), s"corpus.dir '$unset'")
    }

  corpus.test("with corpus.dir a file inside it is read, by an absolute or a relative path"): dir =>
    val tool = files(dir.toString)
    List(dir.resolve("paper.pdf").toString, "paper.pdf").foreach { path =>
      assertEquals(tool.file(ToolFiles.Path(s"$path")).map(_.map(_.name)), Right(Some(Upload.Name("paper.pdf"))), path)
    }
    assertEquals(tool.file(ToolFiles.Path("missing.pdf")).map(_.isDefined), Right(false))

  corpus.test("with corpus.dir a path escaping it is refused, naming the directory"): dir =>
    val tool = files(dir.toString)
    List("/etc/passwd", "../paper.pdf", s"$dir/../../etc/passwd").foreach { path =>
      val refused = tool.file(ToolFiles.Path(s"$path"))
      assert(refused.left.exists(_.sentence.contains("the directory it is confined to")), s"'$path': $refused")
    }
