//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

package com.histmersion
package tools.refactor

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.meta.*

object UseCanonicalSource:
  private val fixtures = Set("GoalWorkflowReplay", "EnrichWorkflowReplay", "AcquisitionWorkflowReplay")
  private val owners = Map(
    "domain.automation.goals" -> Set("GoalPlanner"),
    "domain.library.workflows.enrich" -> Set("Planner"),
    "domain.library.workflows.acquire" -> Set("AcquisitionPlanner"),
    "server" -> (Set("GoalPlanningWiring", "EnrichmentWiring", "AcquisitionWiring") ++ fixtures)
  )

  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    def within(node: Tree): List[Tree] = node match
      case _: Pkg => Nil
      case other  => other :: other.children.flatMap(within)
    def inInputs(node: Tree): Boolean = node.parent.exists {
      case owner: Defn.Class if owner.name.value == "Inputs" => true
      case parent                                            => inInputs(parent)
    }
    val edits = tree
      .collect {
        case pkg: Pkg if owners.contains(pkg.ref.syntax) =>
          pkg.stats.flatMap { stat =>
            val name = stat match
              case owner: Defn.Class  => Some(owner.name.value)
              case owner: Defn.Object => Some(owner.name.value)
              case _                  => None
            name.filter(owners(pkg.ref.syntax)).toList.flatMap { owner =>
              within(stat).collect {
                case parameter: Term.Param
                    if !inInputs(parameter) && parameter.name.value == "canonical" && parameter.decltpe.exists {
                      case Type.Name("Canonical") => true
                      case _                      => false
                    } =>
                  (parameter.decltpe.get.pos.start, parameter.decltpe.get.pos.end, "Canonical.Source")
                case input: Defn.Class if input.name.value == "Inputs" =>
                  val parameters = input.ctor.paramss.flatten
                  val last = parameters.lastOption.filter(parameter =>
                    parameter.name.value == "canonical" && parameter.decltpe
                      .exists(tpe => Set("Canonical", "Canonical.Source").contains(tpe.syntax))
                  )
                  (parameters.dropRight(1).lastOption, last) match
                    case (Some(before), Some(parameter)) => (before.pos.end, parameter.pos.end, "")
                    case _                               => (input.pos.start, input.pos.start, "")
                case Term.Select(Term.Name("CanonicalFiles"), name @ Term.Name("bundled")) if fixtures(owner) =>
                  (name.pos.start, name.pos.end, "bundledSource")
              }
            }
          }
      }
      .flatten
      .distinct
    edits.sortBy(_._1).reverse.foldLeft(source) { case (text, (start, end, replacement)) =>
      text.patch(start, replacement, end - start)
    }

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/canonical-source-fixture")
      val before = Files.readString(root.resolve("input.scala.txt"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala.txt"), UTF_8)
      require(rewritten(before) == expected)
      require(rewritten(expected) == expected)
      println("canonical source: scoped parameters, fixture snapshots, foreign types and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"used canonical source in $file")
      }
