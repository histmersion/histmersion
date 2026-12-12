//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.17.4

import scala.meta.*

import java.nio.file.{Files, Path}

object CatalogueAtomic:
  def rewrite(source: String): String =
    given Dialect = dialects.Scala3
    val tree = source.parse[Source].get
    val changes = tree.collect {
      case selected @ Term.Select(Term.Name("state"), Term.Name("updateAndGet")) =>
        (selected.pos.start, selected.pos.end, "CatalogueState.updated(state)")
      case application @ Term.Apply(Term.Select(Term.Name("state"), Term.Name("compareAndSet")), args)
          if args.size == 2 =>
        val before = args(0).syntax
        val after = args(1).syntax
        (
          application.pos.start,
          application.pos.end,
          s"CatalogueState.compareAndSet(state)(before = $before, after = $after)"
        )
    }
    changes.sortBy(-_._1).foldLeft(source) { case (text, (start, end, replacement)) =>
      text.patch(start, replacement, end - start)
    }

  def main(args: Array[String]): Unit =
    if args.toList == List("--test") then
      val root = Path.of("tools/refactor/catalogue-atomic-fixture")
      val input = Files.readString(root.resolve("before.scala.txt"))
      val expected = Files.readString(root.resolve("after.scala.txt"))
      require(rewrite(input) == expected, "catalogue atomic fixture differs")
      require(rewrite(expected) == expected, "catalogue atomic rewrite is not idempotent")
      println("catalogue atomic fixtures passed")
    else
      args.foreach { name =>
        val path = Path.of(name)
        val source = Files.readString(path)
        require(source.contains("AtomicReference[CatalogueState]"), "only catalogue state owners may be rewritten")
        val changed = rewrite(source)
        if source != changed then
          Files.writeString(path, changed)
          println(name)
      }
