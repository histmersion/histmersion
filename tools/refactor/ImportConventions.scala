//> using scala 3.7.4
//> using dep ch.epfl.scala:scalafix-core_2.13:0.14.9
//> using dep org.scalameta:scalameta_2.13:4.17.4

import scala.meta.*
import scalafix.v1.*

import java.lang.StringBuilder as TextBuilder
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.annotation.tailrec
import scala.sys.exit

class ImportConventions extends SyntacticRule("ImportConventions"):
  override def fix(implicit doc: SyntacticDocument): Patch =
    val conflicts = ImportConventions.conflicts(doc.tree)
    val lints = conflicts.map { importer =>
      Patch.lint(Diagnostic("ShadowedImport", "Move this import to a scope without a shadowing package", importer.pos))
    }.asPatch
    lints + ImportConventions
      .edits(doc.tree, doc.input.text)
      .map { edit =>
        val tokens = doc.tokens.filter(token => token.pos.start >= edit.start && token.pos.end <= edit.end).toList
        tokens match
          case first :: rest => (Patch.replaceToken(first, edit.text) + Patch.removeTokens(rest)).atomic
          case Nil           => Patch.empty
      }
      .asPatch

object ImportConventions:
  final private case class Edit(start: Int, end: Int, text: String)
  final private case class Declaration(importer: Importer, text: String, reference: List[String])

  private val projectRoots =
    Set(
      "api",
      "architecture",
      "canary",
      "cli",
      "config",
      "domain",
      "enforcement",
      "fixtures",
      "kernel",
      "operations",
      "plugin",
      "plugins",
      "server",
      "upstreams",
      "util",
      "web"
    )

  private def segments(reference: Term.Ref): List[String] = reference match
    case Term.Name(name)                        => List(name)
    case Term.Select(qualifier: Term.Ref, name) => segments(qualifier) :+ name.value
    case _                                      => Nil

  private def namespace(tree: Tree): List[String] =
    val parent = tree.parent.toList.flatMap(namespace)
    tree match
      case pkg: Pkg => parent ++ segments(pkg.ref)
      case _        => parent

  private def rooted(tree: Tree): Boolean = namespace(tree).take(2) == List("com", "histmersion")

  private def relative(reference: List[String]): List[String] =
    if reference.take(3) == List("_root_", "com", "histmersion") then reference.drop(3)
    else if reference.take(2) == List("com", "histmersion") then reference.drop(2)
    else reference

  private def scope(tree: Tree): List[String] = namespace(tree).drop(2)

  private def block(stats: List[Stat]): List[List[Import]] =
    @tailrec def loop(rest: List[Stat], current: List[Import], found: List[List[Import]]): List[List[Import]] =
      rest match
        case (statement: Import) :: tail   => loop(tail, statement :: current, found)
        case _ :: tail if current.nonEmpty => loop(tail, Nil, current.reverse :: found)
        case _ :: tail                     => loop(tail, Nil, found)
        case Nil                           => (if current.isEmpty then found else current.reverse :: found).reverse
    loop(stats, Nil, Nil)

  private def edits(tree: Tree, source: String): List[Edit] =
    val packages = tree.collect {
      case pkg: Pkg if pkg.parent.exists {
            case _: Source => true
            case _         => false
          } && segments(pkg.ref).take(2) == List("com", "histmersion") && segments(pkg.ref).size > 2 =>
        Edit(
          pkg.ref.pos.start,
          pkg.ref.pos.end,
          "com.histmersion\npackage " + relative(segments(pkg.ref)).mkString(".")
        )
    }
    packages ++ blocks(tree)
      .filter(imports => collisions(imports).isEmpty)
      .flatMap { imports =>
        val enclosing = scope(imports.head)
        val declarations = imports.flatMap(_.importers).map { importer =>
          val before = segments(importer.ref)
          val after = relative(before)
          if after.isEmpty then
            throw IllegalArgumentException("an import from the enclosing root requires manual removal")
          val original = source.substring(importer.pos.start, importer.pos.end)
          val offset = importer.ref.pos.start - importer.pos.start
          val changed = if before == after then original
          else original.patch(offset, after.mkString("."), importer.ref.pos.end - importer.ref.pos.start)
          Declaration(importer, "import " + changed, after)
        }
        ordered(imports, declarations, enclosing, source)
      }

  private def blocks(tree: Tree): List[List[Import]] =
    tree.collect {
      case pkg: Pkg if rooted(pkg)          => block(pkg.stats)
      case body: Template if rooted(body)   => block(body.stats)
      case body: Term.Block if rooted(body) => block(body.stats)
    }.flatten

  private def collisions(imports: List[Import]): List[Importer] =
    val enclosing = scope(imports.head)
    val importers = imports.flatMap(_.importers)
    val shadowed = importers
      .map(importer => relative(segments(importer.ref)))
      .collect {
        case reference if enclosing.nonEmpty && reference.startsWith(enclosing) && reference.size > enclosing.size =>
          reference(enclosing.size)
      }
      .toSet
    importers.filter(importer => relative(segments(importer.ref)).headOption.exists(shadowed))

  private def conflicts(tree: Tree): List[Importer] = blocks(tree).flatMap(collisions)

  private def ordered(
      imports: List[Import],
      declarations: List[Declaration],
      enclosing: List[String],
      source: String
  ): Option[Edit] =
    @tailrec def names(
        remaining: List[Importee],
        reference: List[String],
        known: Map[String, List[String]]
    ): Map[String, List[String]] = remaining match
      case Importee.Name(name) :: tail => names(tail, reference, known.updated(name.value, reference :+ name.value))
      case Importee.Rename(name, rename) :: tail =>
        names(tail, reference, known.updated(rename.value, reference :+ name.value))
      case _ :: tail => names(tail, reference, known)
      case Nil       => known
    @tailrec def providers(
        remaining: List[Declaration],
        known: Map[String, List[String]]
    ): Map[String, List[String]] = remaining match
      case declaration :: tail =>
        val reference = declaration.reference match
          case head :: rest => known.get(head).fold(declaration.reference)(_ ++ rest)
          case Nil          => Nil
        providers(tail, names(declaration.importer.importees, reference, known))
      case Nil => known
    val aliases = providers(declarations, Map.empty)
    def resolved(declaration: Declaration): List[String] = declaration.reference match
      case head :: tail => aliases.get(head).fold(declaration.reference)(_ ++ tail)
      case Nil          => Nil
    def group(reference: List[String]): Int = reference.headOption match
      case Some(name) if projectRoots(name) || enclosing.headOption.contains(name) => 0
      case Some("java" | "javax")                                                  => 2
      case Some("scala")                                                           => 3
      case _                                                                       => 1
    val ordered = declarations
      .sortBy(declaration => (group(resolved(declaration)), resolved(declaration).mkString("."), declaration.text))
    val start = imports.head.pos.start
    val end = imports.last.pos.end
    val line = source.lastIndexOf('\n', start - 1) + 1
    val indent = source.substring(line, start).takeWhile(character => character == ' ' || character == '\t')
    val grouped = ordered.groupBy(declaration => group(resolved(declaration))).toList.sortBy(_._1)
    val rewritten = grouped.map((_, values) => values.map(_.text).mkString("\n" + indent)).mkString("\n\n" + indent)
    Option.when(source.substring(start, end) != rewritten)(Edit(start, end, rewritten))

  def main(arguments: Array[String]): Unit =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val check = arguments.contains("--check")
    val paths = arguments.filterNot(_ == "--check").map(Path.of(_))
    var changed = 0
    var unresolved = 0
    paths.foreach { path =>
      val before = Files.readString(path, UTF_8)
      val tree = before.parse[Source].get
      val ambiguous = conflicts(tree)
      if ambiguous.nonEmpty then
        unresolved += 1
        println(s"${path.toString}: shadowed import requires a scope change")
      val changes = edits(tree, before)
      if changes.nonEmpty && ambiguous.isEmpty then
        changed += 1
        if check then println(s"${path.toString}: package/import convention mismatch")
        else
          val after = new TextBuilder(before)
          changes.sortBy(_.start).reverse.foreach { edit =>
            val _ = after.replace(edit.start, edit.end, edit.text)
          }
          val _ = Files.writeString(path, after.toString, UTF_8)
    }
    println(s"${paths.length} files inspected; $changed require package/import changes")
    if unresolved != 0 || check && changed != 0 then exit(1)
