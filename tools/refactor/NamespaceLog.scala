//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.17.4

import scala.meta.*

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

object NamespaceLog:
  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val packages = tree.collect { case pkg: Pkg => pkg }
    val local = packages.exists(pkg => pkg.ref.syntax == "util.log" || pkg.ref.syntax.startsWith("util.log."))
    val event = packages.filter(_.ref.syntax == "util.log").flatMap(_.stats).collectFirst {
      case definition: Defn.Class if definition.name.value == "Event" => definition
    }
    event match
      case Some(definition) =>
        val start = definition.pos.start
        source.take(start) + "object Log:\n" + source
          .drop(start)
          .linesIterator
          .map(line => if line.isEmpty then line else "  " + line)
          .mkString("\n") + "\n"
      case None =>
        val imports = tree.collect { case declaration: Import => declaration }
        val importers = imports.flatMap(_.importers)
        val eventImported = importers.exists(importer =>
          importer.ref.syntax == "util.log" && importer.importees.exists(_.syntax == "Event")
        )
        val rowImported = importers.exists(importer =>
          importer.ref.syntax == "util.log.stored" && importer.importees.exists(_.syntax == "EventRow")
        )
        val repositories = importers
          .filter(_.ref.syntax == "util.log")
          .flatMap(_.importees)
          .collect {
            case Importee.Name(Name("PostgresEventRepository"))          => "PostgresEventRepository"
            case Importee.Rename(Name("PostgresEventRepository"), alias) => alias.value
          }
          .toSet
        val hasEventImport = importers.exists(importer =>
          importer.ref.syntax == "util.log.Log" && importer.importees.exists(_.syntax == "Event")
        )
        val ownsEvent = packages.filter(_.ref.syntax == "util.log").flatMap(_.stats).exists {
          case definition: Defn.Object => definition.name.value == "Log"
          case _                       => false
        }
        val needsEvent = !hasEventImport && !ownsEvent && (eventImported || local && tree.collect {
          case name: Name if name.value == "Event" => name
        }.nonEmpty)
        val declarations = imports.map { declaration =>
          val changed = declaration.importers.flatMap { importer =>
            val reference = importer.ref.syntax
            val names = importer.importees.flatMap { name =>
              (reference, name) match
                case ("util.log", Importee.Name(Name("Event")))                        => None
                case ("util.log", Importee.Name(Name("PostgresEventRepository")))      => Some("PostgresLogRepository")
                case ("util.log", Importee.Rename(Name("PostgresEventRepository"), _)) => Some("PostgresLogRepository")
                case ("util.log.stored", Importee.Name(Name("EventRow")))              => Some("StoredEvent")
                case _                                                                 => Some(name.syntax)
            }.distinct
            val target =
              if reference == "util.log.Event" || reference.startsWith("util.log.Event.") then
                "util.log.Log.Event" + reference.stripPrefix("util.log.Event")
              else reference
            names match
              case Nil        => None
              case List(name) => Some(s"$target.$name")
              case more       => Some(s"$target.{${more.mkString(", ")}}")
          }
          val replacement = if changed.isEmpty then "" else "import " + changed.mkString(", ")
          (declaration.pos.start, declaration.pos.end, replacement)
        }
        def inImport(position: Position): Boolean =
          imports.exists(declaration => position.start >= declaration.pos.start && position.end <= declaration.pos.end)
        val names = tree.collect {
          case name: Name
              if !inImport(name.pos) &&
                (repositories(name.value) || local && name.value == "PostgresEventRepository") =>
            (name.pos.start, name.pos.end, "PostgresLogRepository")
          case name: Name if !inImport(name.pos) && name.value == "EventRow" && (local || rowImported) =>
            (name.pos.start, name.pos.end, "StoredEvent.Row")
        }
        val added =
          if needsEvent then
            val end = packages.last.ref.pos.end
            List((end, end, "\n\nimport util.log.Log.Event"))
          else Nil
        (declarations ++ names ++ added).sortBy(-_._1).foldLeft(source) { case (text, (start, end, replacement)) =>
          text.patch(start, replacement, end - start)
        }

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/namespace-log-fixture")
      Vector("event", "server", "stored").foreach { fixture =>
        val before = Files.readString(root.resolve(s"$fixture.before.scala.txt"), UTF_8)
        val expected = Files.readString(root.resolve(s"$fixture.after.scala.txt"), UTF_8)
        require(rewritten(before) == expected, s"$fixture differs")
        require(rewritten(expected) == expected, s"$fixture is not idempotent")
      }
      println("log namespace fixtures and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(file)
      }
