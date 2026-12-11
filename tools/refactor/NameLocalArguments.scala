//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.17.4

import scala.meta.*

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

object NameLocalArguments:
  final private case class Edit(at: Int, text: String)

  private def repeated(parameter: Term.Param): Boolean = parameter.decltpe.exists {
    case _: Type.Repeated => true
    case _                => false
  }

  private def assigned(argument: Term): Boolean = argument match
    case _: Term.Assign => true
    case _              => false

  def rewrite(source: String, selected: Set[String]): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val definitions = tree
      .collect { case definition: Defn.Def if selected(definition.name.value) => definition }
      .groupBy(_.name.value)
      .collect { case (name, List(definition)) if definition.paramClauseGroups.size == 1 => name -> definition }
    val edits = tree.collect { case application @ Term.Apply(_: Term.Name, _) =>
      definitions.get(application.fun.syntax).toList.flatMap { definition =>
        val parameters = definition.paramClauseGroups.head.paramClauses.head.values
        val arguments = application.argClause.values
        val supplied = arguments.zipWithIndex.map {
          case (Term.Assign(Term.Name(name), _), _) => name
          case (_, index) => parameters.lift(index).orElse(parameters.lastOption.filter(repeated)).get.name.value
        }.toSet
        val named = arguments.zipWithIndex.collect {
          case (argument, index)
              if !assigned(argument) && parameters.lift(index).exists(parameter => !repeated(parameter)) =>
            Edit(argument.pos.start, parameters(index).name.value + " = ")
        }
        val missing = parameters.filterNot(parameter => supplied(parameter.name.value)).flatMap { parameter =>
          parameter.default.map(value => parameter.name.value + " = " + value.syntax)
        }
        named ++ Option.when(missing.nonEmpty)(
          Edit(application.argClause.pos.end - 1, (if arguments.nonEmpty then ", " else "") + missing.mkString(", "))
        )
      }
    }.flatten
    val result = new java.lang.StringBuilder(source)
    edits.sortBy(_.at).reverse.foreach(edit => result.insert(edit.at, edit.text))
    result.toString

  def main(arguments: Array[String]): Unit =
    if arguments.headOption.contains("--check-fixture") then
      val input = Files.readString(Path.of(arguments(1)), UTF_8)
      val expected = Files.readString(Path.of(arguments(2)), UTF_8)
      val actual = rewrite(input, Set("pair", "nested", "spread"))
      assert(actual == expected)
      assert(rewrite(actual, Set("pair", "nested", "spread")) == expected)
      println("ok: local arguments, nested calls, defaults, qualified calls and idempotence")
    else
      val selected = arguments.head.split(",").toSet
      arguments.tail.foreach { filename =>
        val path = Path.of(filename)
        val before = Files.readString(path, UTF_8)
        val after = rewrite(before, selected)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(filename)
      }
