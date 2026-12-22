//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

package com.histmersion
package tools.refactor

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.meta.*

object NameIngestPublisher:
  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val owners = tree.collect {
      case owner: Pkg if Set("domain.library.ingest", "server").contains(owner.ref.syntax) => owner
    }
    def within(node: Tree): List[Tree] = node match
      case _: Pkg => Nil
      case other  => other :: other.children.flatMap(within)
    val positions = owners
      .flatMap(owner =>
        owner.stats.flatMap(within).collect {
          case definition: Decl.Def
              if definition.name.value == "publication" && definition.decltpe.syntax.endsWith("Publication") =>
            definition.name.pos
          case definition: Defn.Def
              if definition.name.value == "publication" && definition.decltpe
                .exists(_.syntax.endsWith("Publication")) =>
            definition.name.pos
          case Term.Select(Term.Name(receiver), name: Term.Name)
              if Set("first", "queue").contains(receiver) && name.value == "publication" =>
            name.pos
          case Term.Select(name @ Term.Name("publication"), Term.Name("publish")) => name.pos
        }
      )
      .distinct
    positions
      .sortBy(_.start)
      .reverse
      .foldLeft(source)((text, position) => text.patch(position.start, "publisher", position.end - position.start))

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/ingest-publisher-fixture")
      val before = Files.readString(root.resolve("input.scala.txt"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala.txt"), UTF_8)
      require(rewritten(before) == expected)
      require(rewritten(expected) == expected)
      println("ingest publisher: owned getters, conversion parameter, unrelated namespace and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"named ingest publisher in $file")
      }
