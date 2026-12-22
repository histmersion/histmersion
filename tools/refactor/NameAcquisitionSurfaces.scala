//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

package com.histmersion
package tools.refactor

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.meta.*

object NameAcquisitionSurfaces:
  private val names =
    Map("Planner" -> "AcquisitionPlanner", "Services" -> "AcquisitionServices", "Upstream" -> "AcquisitionUpstream")
  private val namespace = "domain.library.workflows.acquire"

  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val changes = tree
      .collect {
        case owner: Pkg if owner.ref.syntax == namespace =>
          def within(node: Tree): List[Tree] = node match
            case _: Pkg => Nil
            case other  => other :: other.children.flatMap(within)
          owner.stats.flatMap(within).collect {
            case name: Name if names.contains(name.value) && !name.parent.exists {
                  case Term.Select(_, selected) => selected eq name
                  case Type.Select(_, selected) => selected eq name
                  case _                        => false
                } =>
              name.pos -> names(name.value)
          }
        case owner: Pkg if owner.ref.syntax == "server" =>
          val imported = owner.stats.collect { case declaration: Import => declaration }.flatMap(_.importers)
          val unaliased = imported
            .filter(_.ref.syntax == namespace)
            .flatMap(_.importees)
            .collect {
              case Importee.Name(name) if names.contains(name.value) => name.value
            }
            .toSet
          val imports = imported.flatMap { importer =>
            if importer.ref.syntax == namespace then
              importer.importees.collect {
                case Importee.Name(name) if names.contains(name.value)      => name.pos -> names(name.value)
                case Importee.Rename(name, _) if names.contains(name.value) => name.pos -> names(name.value)
              }
            else
              importer.ref match
                case Term.Select(qualifier, name) if qualifier.syntax == namespace && names.contains(name.value) =>
                  List(name.pos -> names(name.value))
                case _ => Nil
          }
          imports ++ owner.stats
            .filterNot(_.isInstanceOf[Import])
            .flatMap(_.collect {
              case name: Term.Name if unaliased.contains(name.value) && !name.parent.exists {
                    case Term.Select(_, selected) => selected eq name
                    case _                        => false
                  } =>
                name.pos -> names(name.value)
            })
      }
      .flatten
      .distinct
    changes.sortBy(_._1.start).reverse.foldLeft(source) { case (text, (position, name)) =>
      text.patch(position.start, name, position.end - position.start)
    }

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/acquisition-surfaces-fixture")
      val before = Files.readString(root.resolve("input.scala.txt"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala.txt"), UTF_8)
      require(rewritten(before) == expected)
      require(rewritten(expected) == expected)
      println("acquisition names: owned definitions, imports, aliases, qualified ports and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"named acquisition surfaces in $file")
      }
