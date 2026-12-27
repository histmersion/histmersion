package com.histmersion
package server

import api.kernel.operation.Command
import cli.kernel.Invocation
import kernel.boundary.text.Show.shown
import util.storage.{Files, Key, Location, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite

import scala.annotation.tailrec
import scala.util.matching.Regex

final class SkillSurfaceSuite extends FunSuite:
  import SkillSurfaceSuite.*

  private lazy val pages: ReferencePages = ReferencePages.current

  private lazy val arguments: Map[String, Set[String]] =
    pages.tools.map { tool =>
      val schema = readFromString[Json](tool.inputSchema)
      tool.name.shown -> ReferencePages.at(schema, "properties").flatMap(_.asObject).toVector.flatMap(_.keys).toSet
    }.toMap

  private lazy val listing: Command.Listing = Command.Listing(pages.commands)

  private lazy val texts: Vector[Text] =
    val files = Files
      .existing(Location.CorpusFolder, ReferencePages.repository(Root(".")))
      .fold(problems => fail(problems.toString), identity)
    def read(key: Key): Vector[Text] =
      files
        .read(key)
        .fold(problems => fail(problems.toString), content => Vector(Text(file = key.shown, body = content.text)))
    def markdown(folder: Key): Vector[Key] =
      files.list(folder).fold(problems => fail(problems.toString), identity).filter(_.shown.endsWith(".md"))
    val skills = files
      .list(Key("skills"))
      .fold(problems => fail(problems.toString), identity)
      .map(_ / Key("SKILL.md"))
      .filter(files.exists)
    (skills ++ markdown(Key("agents")) ++ markdown(Key("agents/_shared")) :+ Key("docs/writing-guide.md"))
      .flatMap(read)

  test("the canonical texts are read: every skill, definition, fragment and the writing guide"):
    assert(texts.count(_.file.startsWith("skills/")) >= 19, texts.map(_.file).mkString(", "))
    assert(texts.exists(_.file == "agents/_shared/review-common.md"), texts.map(_.file).mkString(", "))

  test("every {{tool:x}} placeholder names a tool the server offers over MCP"):
    val unknown = texts.flatMap(text =>
      text.numbered.flatMap((line, at) =>
        placeholder.findAllMatchIn(line).flatMap(found => Option(found.group(1))).filter(_ != "*").collect {
          case name if !arguments.contains(name) => s"${text.file}:${at.toString}: {{tool:$name}}"
        }
      )
    )
    assertEquals(unknown, Vector.empty, unknown.mkString("\n"))

  test("every MCP call example names a tool; a skill's passes only arguments of the public tool's input schema"):
    val refused = texts.flatMap(text =>
      text.code.flatMap((code, at) =>
        calls(code).flatMap((tool, keys) =>
          arguments.get(tool) match
            case None => Vector(s"${text.file}:${at.toString}: `$tool` is no MCP tool, in `$code`")
            case Some(_) if !text.file.startsWith("skills/") => Vector.empty
            case Some(known)                                 =>
              keys
                .filterNot(known.contains)
                .map(key =>
                  s"${text.file}:${at.toString}: `$tool` takes no `$key` (it takes ${known.toVector.sorted.mkString(", ")})"
                )
        )
      )
    )
    assertEquals(refused, Vector.empty, refused.mkString("\n"))

  test("every histmersion command line parses against the server's commands or names a client command"):
    val refused = texts.flatMap(text =>
      text.code.flatMap((code, at) =>
        commandLines(code).filterNot(client).flatMap { words =>
          Invocation.of(listing, words) match
            case Right(_)       => Vector.empty
            case Left(problems) =>
              problems
                .filter(problem => refusing(problem, outline = template(words) || group(words)))
                .map(problem =>
                  s"${text.file}:${at.toString}: histmersion ${words.mkString(" ")} — ${problem.sentence}"
                )
        }
      )
    )
    assertEquals(refused, Vector.empty, refused.mkString("\n"))

  private def group(words: Vector[String]): Boolean =
    words.nonEmpty && listing.commands.exists(command => command.words.map(_.shown).startsWith(words))

  test("no tool description and no canonical text names one of master's tools next replaced"):
    val named = pages.tools.flatMap(tool =>
      replaced.filter(old => tool.description.contains(s"`$old`")).map(old => s"tool ${tool.name.shown}: `$old`")
    ) ++ texts.flatMap(text =>
      text.code.flatMap((code, at) =>
        replaced.filter(old => code.split("[^a-z_]").contains(old)).map(old => s"${text.file}:${at.toString}: `$old`")
      )
    )
    assertEquals(named, Vector.empty, named.mkString("\n"))

  test("the call-example reader finds a tool's top-level keys and ignores nested ones"):
    assertEquals(
      calls("patch_source {citekey, body:{metadata:{status:\"x\"}, topics:[a, b]}, strict: true}"),
      Vector("patch_source" -> Vector("citekey", "body", "strict"))
    )
    assertEquals(calls("{{tool:query}} {body:{sql:\"select 1, 2\"}}"), Vector("query" -> Vector("body")))
    assertEquals(calls("search {…}"), Vector("search" -> Vector.empty))

  test("the command-line reader drops optional brackets, global options and what follows a pipe"):
    assertEquals(
      commandLines("histmersion get <ck> [--section notes] --json | grep x"),
      Vector(Vector("get", "<ck>", "--section", "notes"))
    )
    assertEquals(
      commandLines("histmersion query \"select 'a' from t\" && histmersion health"),
      Vector(Vector("query", "select 'a' from t"), Vector("health"))
    )
    assertEquals(commandLines("histmersion-server --data-check"), Vector.empty)
    assertEquals(
      commandLines("histmersion jobs show <job id> · merge list"),
      Vector(Vector("jobs", "show", "<job id>"))
    )
    assertEquals(
      commandLines("/loop the next item in \"histmersion queue list tasks\" for <topic>"),
      Vector(Vector("queue", "list", "tasks"))
    )
    assertEquals(commandLines("histmersion discover search\\|meta"), Vector(Vector("discover", "search")))

object SkillSurfaceSuite:
  final case class Text(file: String, body: String):
    def numbered: Vector[(String, Int)] = body.linesIterator.toVector.zipWithIndex.map((line, at) => (line, at + 1))

    def code: Vector[(String, Int)] =
      @tailrec def walk(
          rest: List[(String, Int)],
          fenced: Boolean,
          paragraph: Vector[(String, Int)],
          found: Vector[(String, Int)]
      ): Vector[(String, Int)] =
        rest match
          case Nil                                              => found ++ spans(paragraph)
          case (line, _) :: tail if line.trim.startsWith("```") =>
            walk(tail, !fenced, paragraph = Vector.empty, found = found ++ spans(paragraph))
          case (line, at) :: (next, _) :: tail if fenced && line.trim.endsWith("\\") =>
            walk(
              (line.trim.stripSuffix("\\") + " " + next.trim, at) :: tail,
              fenced,
              paragraph = paragraph,
              found = found
            )
          case (line, at) :: tail if fenced =>
            walk(tail, fenced, paragraph = paragraph, found = found :+ (line, at))
          case (line, _) :: tail if line.trim.isEmpty =>
            walk(tail, fenced, paragraph = Vector.empty, found = found ++ spans(paragraph))
          case (line, at) :: tail =>
            walk(tail, fenced, paragraph = paragraph :+ (line, at), found = found)
      walk(numbered.toList, fenced = false, paragraph = Vector.empty, found = Vector.empty)

    private def spans(paragraph: Vector[(String, Int)]): Vector[(String, Int)] =
      val joined = paragraph.map(_._1).mkString("\n")
      val first = paragraph.headOption.fold(0)(_._2)
      span
        .findAllMatchIn(joined)
        .flatMap(found =>
          Option(found.group(1))
            .map(text => text.replace('\n', ' ') -> (first + joined.take(found.start).count(_ == '\n')))
        )
        .toVector

  private def replaced: Vector[String] = Vector("job_status", "job_control", "rename_label")

  private def placeholder: Regex = """\{\{tool:([a-z_*]+)\}\}""".r
  private def span: Regex = "`([^`]+)`".r
  private def call: Regex = """(?<![\w":.\-])([a-z][a-z_]*) \{(?!\{)""".r
  private def key: Regex = """^\s*([A-Za-z_][A-Za-z0-9_]*)\s*(?::|\?|$)""".r

  def calls(code: String): Vector[(String, Vector[String])] =
    val plain = placeholder.replaceAllIn(code, "$1")
    call
      .findAllMatchIn(plain)
      .flatMap(found => Option(found.group(1)).map(_ -> topLevel(plain.drop(found.end))))
      .toVector

  private def topLevel(after: String): Vector[String] =
    @tailrec def split(
        rest: List[Char],
        depth: Int,
        quoted: Boolean,
        current: String,
        parts: Vector[String]
    ): Vector[String] =
      rest match
        case Nil                                  => parts :+ current
        case '"' :: tail                          => split(tail, depth, !quoted, current + '"', parts)
        case c :: tail if quoted                  => split(tail, depth, quoted, current + c, parts)
        case ('{' | '[' | '(') :: tail            => split(tail, depth + 1, quoted, current + '{', parts)
        case ('}' | ']' | ')') :: _ if depth == 0 => parts :+ current
        case ('}' | ']' | ')') :: tail            => split(tail, depth - 1, quoted, current + '}', parts)
        case ',' :: tail if depth == 0            => split(tail, depth, quoted, "", parts :+ current)
        case c :: tail                            => split(tail, depth, quoted, current + c, parts)
    split(after.toList, 0, quoted = false, "", Vector.empty)
      .flatMap(part => key.findFirstMatchIn(part).flatMap(found => Option(found.group(1))))

  private def stops: Set[String] = Set("|", "||", "&&", ";", ">", "2>", ">>", "#", "2>&1", "·", "→")
  private def globalSwitches: Set[String] = Set("--json", "--help", "--yes")
  private def globalOptions: Set[String] =
    Set("--server", "--by-plugin", "--by-workflow", "--by-agent", "--by-provider", "--by-model")
  private def invocation: Regex = """(?<![\w/.\-<])(["']?)histmersion """.r

  def commandLines(code: String): Vector[Vector[String]] =
    val plain = code.replace("\\|", "|")
    val starts = invocation.findAllMatchIn(plain).toVector
    starts
      .zip(starts.drop(1).map(_.start).map(Some(_)) :+ None)
      .flatMap((found, next) =>
        Option(found.group(1)).map { quote =>
          val rest = plain.slice(found.end, next.getOrElse(plain.length)).takeWhile(_ != '`')
          if quote.isEmpty then rest else rest.takeWhile(c => !quote.contains(c))
        }
      )
      .map(rest => normalised(tokens(rest.toList, Vector.empty, None, "").takeWhile(!stops.contains(_))))
      .filter(_.nonEmpty)

  @tailrec private def tokens(
      rest: List[Char],
      done: Vector[String],
      quote: Option[Char],
      current: String
  ): Vector[String] =
    rest match
      case Nil                                            => if current.isEmpty then done else done :+ current
      case c :: tail if quote.contains(c)                 => tokens(tail, done, None, current)
      case c :: tail if quote.nonEmpty                    => tokens(tail, done, quote, current + c)
      case ('"' | '\'') :: tail if current.isEmpty        => tokens(tail, done, rest.headOption, current)
      case c :: tail if c.isWhitespace && current.isEmpty => tokens(tail, done, quote, current)
      case c :: tail if c.isWhitespace && current.startsWith("<") && !current.contains('>') =>
        tokens(tail, done, quote, current + c)
      case c :: tail if c.isWhitespace => tokens(tail, done :+ current, quote, "")
      case c :: tail                   => tokens(tail, done, quote, current + c)

  private def normalised(words: Vector[String]): Vector[String] =
    @tailrec def walk(rest: List[String], kept: Vector[String]): Vector[String] = rest match
      case Nil                                               => kept
      case word :: tail if globalSwitches.contains(word)     => walk(tail, kept)
      case word :: _ :: tail if globalOptions.contains(word) => walk(tail, kept)
      case ("[" | "]" | "…" | "...") :: tail                 => walk(tail, kept)
      case word :: tail                                      =>
        val bare = word.stripPrefix("[").stripSuffix("]").stripSuffix("]")
        val first = if bare.contains('|') && !bare.contains(' ') then bare.takeWhile(_ != '|') else bare
        if first.isEmpty || first == "…" then walk(tail, kept) else walk(tail, kept :+ first)
    walk(words.toList, Vector.empty)

  private def serverCollectionVerbs: Set[String] =
    Set("list", "info", "search", "import", "link", "push", "update", "update-all", "set", "sync", "gaps", "audit")

  private def client(words: Vector[String]): Boolean =
    words.take(2) match
      case Vector("lint", "repair") | Vector("merge", "plan") | Vector("queue", "import") => true
      case Vector("plugin", _)                                                            => true
      case Vector("library", name) => !serverCollectionVerbs.contains(name) && !name.startsWith("<")
      case _                       => words.contains("--quiet") && words.lift(1).contains("gaps")

  private def template(words: Vector[String]): Boolean =
    words.take(2).exists(_.startsWith("<"))

  private def refusing(problem: Invocation.Problem, outline: Boolean): Boolean = problem match
    case Invocation.Problem.NoCommand(_)       => !outline
    case Invocation.Problem.UnknownOption(_)   => true
    case Invocation.Problem.ExtraArgument(_)   => true
    case Invocation.Problem.NoBody             => true
    case Invocation.Problem.InvalidSwitch(_)   => true
    case Invocation.Problem.MissingValue(_)    => false
    case Invocation.Problem.MissingArgument(_) => false
    case Invocation.Problem.MissingOption(_)   => false
