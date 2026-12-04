package com.histmersion.config.settings

import com.histmersion.domain.kernel.problem.{Problem, Problems}
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.settings.{Catalogue, Setting, Write}
import hearth.kindlings.sconfigderivation.ConfigWriter
import org.ekrich.config.parser.{ConfigDocument, ConfigDocumentFactory}
import org.ekrich.config.{Config, ConfigException, ConfigFactory, ConfigRenderOptions, ConfigValue}
import scala.annotation.tailrec

final case class SettingsText private (
    text: String,
    changed: Vector[Setting.Key],
    unchanged: Vector[Setting.Key],
    intended: Map[Setting.Key, Option[String]]
):
  def readBack(layers: Layers): Either[Problems, Unit] =
    val unread = changed.filterNot(key =>
      SettingsText.current(layers.user, Layers.path(key)) match
        case Right(found) => found.map(SettingsText.rendered) == intended.getOrElse(key, None)
        case Left(_)      => false
    )
    NonEmptyVector.from(unread.map(Write.Problem.NotReadBack(_))).toLeft(())

object SettingsText:
  def header: String =
    """# Histmersion's settings. The settings page and `histmersion config set` change this file and keep
      |# everything else in it as it is: comments, order, and anything written by hand.
      |""".stripMargin

  final private case class Progress(
      document: ConfigDocument,
      changed: Vector[Setting.Key],
      unchanged: Vector[Setting.Key],
      intended: Map[Setting.Key, Option[String]],
      refused: Vector[Problem]
  ):
    def refusing(problem: Problem): Progress =
      Progress(
        document = document,
        changed = changed,
        unchanged = unchanged,
        intended = intended,
        refused = refused :+ problem
      )

    def keeping(key: Setting.Key): Progress =
      Progress(
        document = document,
        changed = changed,
        unchanged = unchanged :+ key,
        intended = intended,
        refused = refused
      )

    def changing(key: Setting.Key, next: ConfigDocument, wanted: Option[String]): Progress =
      if dropsVerbatim(before = document.render, after = next.render) then refusing(Write.Problem.Substituted(key))
      else
        Progress(
          document = next,
          changed = changed :+ key,
          unchanged = unchanged,
          intended = intended.updated(key, wanted),
          refused = refused
        )

  def edited(text: String, edits: Vector[Write.Edit], catalogue: Catalogue): Either[Problems, SettingsText] =
    try
      val user = ConfigFactory.parseString(text)
      val start = Progress(
        document = ConfigDocumentFactory.parseString(text),
        changed = Vector.empty,
        unchanged = Vector.empty,
        intended = Map.empty,
        refused = Vector.empty
      )
      val done = walk(user, catalogue, edits.toList, start)
      NonEmptyVector.from(done.refused) match
        case Some(problems) => Left(problems)
        case None           =>
          Right(
            SettingsText(
              text = endsLikeAFile(before = text, after = done.document.render),
              changed = done.changed,
              unchanged = done.unchanged,
              intended = done.intended
            )
          )
    catch case refused: ConfigException => Left(NonEmptyVector.one(Layers.unreadable(refused)))

  @tailrec private def walk(user: Config, catalogue: Catalogue, rest: List[Write.Edit], progress: Progress): Progress =
    rest match
      case Nil          => progress
      case edit :: tail =>
        val key = edit.key
        val path = Layers.path(key)
        val document = progress.document
        val next = (current(user, path), edit) match
          case (Left(_), _)                             => progress.refusing(Write.Problem.Substituted(key))
          case (Right(found), Write.Edit.Set(_, typed)) =>
            val kind = catalogue.setting(key).map(_.kind).getOrElse(Setting.Kind.Any)
            Layers.value(kind, raw(typed)).map(rendered) match
              case None => progress.refusing(Write.Problem.WrongKind(key, kind))
              case Some(wanted) if found.map(rendered).contains(wanted) => progress.keeping(key)
              case Some(wanted)                                         =>
                val styled = inFileStyle(before = document.render, after = document.withValueText(path, wanted).render)
                progress.changing(key, ConfigDocumentFactory.parseString(styled), Some(wanted))
          case (Right(None), Write.Edit.Unset(_))    => progress.keeping(key)
          case (Right(Some(_)), Write.Edit.Unset(_)) =>
            progress.changing(key, withoutEmptyBlocks(document.withoutPath(path), parent(path)), None)
        walk(user, catalogue, tail, next)

  private def current(user: Config, path: String): Either[ConfigException, Option[ConfigValue]] =
    try Right(Option.when(user.hasPath(path))(user.getValue(path)))
    catch case unresolved: ConfigException => Left(unresolved)

  private def rendered(value: ConfigValue): String = value.render(ConfigRenderOptions.concise)

  private def raw(typed: Write.Typed): String = ConfigWriter[Write.Typed].to(typed).unwrapped.toString

  private def parent(path: String): Option[String] =
    Option(path.lastIndexOf('.')).filter(_ > 0).map(path.take)

  @tailrec private def withoutEmptyBlocks(document: ConfigDocument, block: Option[String]): ConfigDocument =
    block match
      case None       => document
      case Some(path) =>
        val empty =
          try ConfigFactory.parseString(document.render).getObject(path).isEmpty
          catch case _: ConfigException => false
        val without = document.withoutPath(path)
        if !empty || comments(without.render) < comments(document.render) then document
        else withoutEmptyBlocks(without, parent(path))

  private def comments(text: String): Int = text.linesIterator.count(line => line.contains("#") || line.contains("//"))

  private def AddedBlock = """^(\s*)("[^"]*"|[A-Za-z0-9_-]+) : \{\s*$""".r
  private def AddedValue = """^(\s*)("[^"]*"|[A-Za-z0-9_-]+) : (.*)$""".r

  private def inFileStyle(before: String, after: String): String =
    val old = before.linesIterator.toVector.groupMapReduce(identity)(_ => 1)(_ + _)
    @tailrec def styled(rest: List[String], seen: Map[String, Int], done: Vector[String]): Vector[String] =
      rest match
        case Nil          => done
        case line :: tail =>
          val count = seen.getOrElse(line, 0)
          if count < old.getOrElse(line, 0) then styled(tail, seen.updated(line, count + 1), done :+ line)
          else
            val restyled =
              if AddedBlock.matches(line) then AddedBlock.replaceFirstIn(line, "$1$2 {")
              else if AddedValue.matches(line) then AddedValue.replaceFirstIn(line, "$1$2 = $3")
              else line
            styled(tail, seen, done :+ restyled)
    val candidate = styled(after.split("\n", -1).toList, Map.empty, Vector.empty).mkString("\n")
    val same =
      try rendered(ConfigFactory.parseString(candidate).root) == rendered(ConfigFactory.parseString(after).root)
      catch case _: ConfigException => false
    if same then candidate else after

  private def endsLikeAFile(before: String, after: String): String =
    if after.nonEmpty && !after.endsWith("\n") && (before.isEmpty || before.endsWith("\n")) then after + "\n" else after

  private def dropsVerbatim(before: String, after: String): Boolean =
    substitutions(after) < substitutions(before) || appends(after) < appends(before) ||
      includes(after) < includes(before)

  private def substitutions(text: String): Int = """\$\{""".r.findAllMatchIn(text).size

  private def appends(text: String): Int = """\+=""".r.findAllMatchIn(text).size

  private def includes(text: String): Int = text.linesIterator.count(_.trim.startsWith("include"))
