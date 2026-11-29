package com.histmersion
package cli

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.annotation.tailrec

class CliHelpSnapshotSuite extends munit.FunSuite:

  private given console: util.console.Console = util.console.Console.standard

  private val file = Path.of("modules/cli/src/test/resources/contract/cli-help.txt")

  private def help(path: List[String]): String =
    CommandLine.parse(path :+ "--help") match
      case CommandLine.Outcome.Help(text) => text.printed
      case other                          => s"(no help for ${path.mkString(" ")}: ${other.toString})"

  private def subcommands(text: String): List[String] =
    text.linesIterator
      .dropWhile(l => !l.startsWith("Subcommands:"))
      .drop(1)
      .collect { case l if l.matches("    [a-z][a-z0-9-]*") => l.trim }
      .toList

  private def tree: List[(List[String], String)] =
    @tailrec def loop(todo: List[List[String]], done: List[(List[String], String)]): List[(List[String], String)] =
      todo match
        case Nil          => done.reverse
        case path :: rest =>
          val text = help(path)
          loop(subcommands(text).map(path :+ _) ++ rest, (path, text) :: done)
    loop(List(Nil), Nil)

  test("cli-help.txt: the help of every command"):
    val text = tree
      .map((path, h) => s"==== histmersion ${path.mkString(" ")}".trim + "\n" + h.stripTrailing + "\n")
      .mkString("\n")
    if sys.env.get("HISTMERSION_UPDATE_CONTRACT").contains("1") then
      Files.createDirectories(file.getParent)
      val _ = Files.writeString(file, text, UTF_8)
    else
      assert(Files.exists(file), s"$file is missing; write it with HISTMERSION_UPDATE_CONTRACT=1")
      assert(Files.readString(file, UTF_8) == text, "the CLI help differs from the snapshot")
