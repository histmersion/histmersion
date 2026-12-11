//> using scala 3.7.4
//> using dep ch.epfl.scala:scalafix-core_2.13:0.14.9
//> using dep org.scalameta:scalameta_2.13:4.17.4

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.meta.*
import scalafix.v1.*

class ImportConventions extends SyntacticRule("ImportConventions"):
  override def fix(implicit doc: SyntacticDocument): Patch =
    ImportConventions.edits(doc.tree, doc.input.text).map { edit =>
      val tokens = doc.tokens.filter(token => token.pos.start >= edit.start && token.pos.end <= edit.end).toList
      tokens match
        case first :: rest => (Patch.replaceToken(first, edit.text) + Patch.removeTokens(rest)).atomic
        case Nil           => Patch.empty
    }.asPatch

object ImportConventions:
  final private case class Edit(start: Int, end: Int, text: String)
  final private case class Declaration(importer: Importer, text: String, reference: List[String])

  private val projectRoots = Set("api", "cli", "config", "domain", "kernel", "operations", "plugin", "server", "util", "web")

  private def segments(reference: Term.Ref): List[String] = reference match
    case Term.Name(name) => List(name)
    case Term.Select(qualifier: Term.Ref, name) => segments(qualifier) :+ name.value
    case _ => Nil

  private def rooted(tree: Tree): Boolean =
    Iterator.iterate(Option(tree))(_.flatMap(_.parent)).takeWhile(_.nonEmpty).flatten.exists {
      case Pkg(reference, _) => segments(reference) == List("com", "histmersion")
      case _                 => false
    }

  private def relative(reference: List[String]): List[String] =
    if reference.take(2) == List("com", "histmersion") then reference.drop(2) else reference

  private def block(stats: List[Stat]): List[List[Import]] =
    @annotation.tailrec def loop(rest: List[Stat], current: List[Import], found: List[List[Import]]): List[List[Import]] =
      rest match
        case (statement: Import) :: tail => loop(tail, statement :: current, found)
        case _ :: tail if current.nonEmpty => loop(tail, Nil, current.reverse :: found)
        case _ :: tail => loop(tail, Nil, found)
        case Nil => (if current.isEmpty then found else current.reverse :: found).reverse
    loop(stats, Nil, Nil)

  private def edits(tree: Tree, source: String): List[Edit] =
    tree.collect {
      case pkg: Pkg if rooted(pkg) => block(pkg.stats)
      case body: Template if rooted(body) => block(body.stats)
      case body: Term.Block if rooted(body) => block(body.stats)
    }.flatten.flatMap { imports =>
      val declarations = imports.flatMap(_.importers).map { importer =>
        val before = segments(importer.ref)
        val after = relative(before)
        if after.isEmpty then throw IllegalArgumentException("an import from the enclosing root requires manual removal")
        val original = source.substring(importer.pos.start, importer.pos.end)
        val offset = importer.ref.pos.start - importer.pos.start
        val changed = if before == after then original
          else original.patch(offset, after.mkString("."), importer.ref.pos.end - importer.ref.pos.start)
        Declaration(importer, "import " + changed, after)
      }
      val aliases = declarations.foldLeft(Map.empty[String, List[String]]) { (known, declaration) =>
        val reference = declaration.reference match
          case head :: tail => known.get(head).fold(declaration.reference)(_ ++ tail)
          case Nil => Nil
        declaration.importer.importees.foldLeft(known) {
          case (all, Importee.Name(name)) => all.updated(name.value, reference :+ name.value)
          case (all, Importee.Rename(name, rename)) => all.updated(rename.value, reference :+ name.value)
          case (all, _) => all
        }
      }
      def resolved(declaration: Declaration): List[String] = declaration.reference match
        case head :: tail => aliases.get(head).fold(declaration.reference)(_ ++ tail)
        case Nil => Nil
      def group(reference: List[String]): Int = reference.headOption match
        case Some(name) if projectRoots(name) => 0
        case Some("java" | "javax") => 2
        case Some("scala") => 3
        case _ => 1
      val ordered = declarations.sortBy(declaration => (group(resolved(declaration)), resolved(declaration).mkString("."), declaration.text))
      val start = imports.head.pos.start
      val end = imports.last.pos.end
      val line = source.lastIndexOf('\n', start - 1) + 1
      val indent = source.substring(line, start).takeWhile(character => character == ' ' || character == '\t')
      val grouped = ordered.groupBy(declaration => group(resolved(declaration))).toList.sortBy(_._1)
      val rewritten = grouped.map((_, values) => values.map(_.text).mkString("\n" + indent)).mkString("\n\n" + indent)
      Option.when(source.substring(start, end) != rewritten)(Edit(start, end, rewritten))
    }

  def main(arguments: Array[String]): Unit =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val check = arguments.contains("--check")
    val paths = arguments.filterNot(_ == "--check").map(Path.of(_))
    var changed = 0
    paths.foreach { path =>
      val before = Files.readString(path, UTF_8)
      val tree = before.parse[Source].get
      val changes = edits(tree, before)
      if changes.nonEmpty then
        changed += 1
        if check then println(s"${path.toString}: import convention mismatch")
        else
          val after = changes.sortBy(_.start).reverse.foldLeft(before) { (text, edit) =>
            text.patch(edit.start, edit.text, edit.end - edit.start)
          }
          val _ = Files.writeString(path, after, UTF_8)
    }
    println(s"${paths.length} files inspected; $changed require import changes")
    if check && changed != 0 then sys.exit(1)
