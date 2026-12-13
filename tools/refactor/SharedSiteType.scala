//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.17.4

import scala.meta.*

import java.nio.file.{Files, Path}

object SharedSiteType:
  private val kinds = Set(
    "Palace",
    "Sanctuary",
    "Theatre",
    "Burial",
    "Fortification",
    "Tower",
    "Mine",
    "Port",
    "Shipwreck",
    "Cave",
    "Monument",
    "Villa",
    "Aqueduct",
    "Bridge",
    "Infrastructure",
    "Settlement",
    "Findspot"
  )

  def rewrite(source: String): String =
    given Dialect = dialects.Scala3
    val tree = source.parse[Source].get
    val imports = tree.collect {
      case declaration @ Import(List(Importer(reference, names)))
          if reference.syntax == "domain.catalogue.places" && names.exists(_.syntax == "SiteType") =>
        val kept = names.filterNot(_.syntax == "SiteType").map(_.syntax)
        val parent = kept match
          case Nil        => ""
          case List(name) => s"import domain.catalogue.places.$name\n"
          case more       => s"import domain.catalogue.places.{${more.mkString(", ")}}\n"
        (declaration.pos.start, declaration.pos.end, parent + "import domain.catalogue.places.refinement.SiteType")
    }
    val members = tree.collect {
      case selected @ Term.Select(Term.Name("SiteType"), Term.Name("values")) =>
        (selected.pos.start, selected.pos.end, "SiteType.Kind.classifications")
      case selected @ Term.Select(Term.Name("SiteType"), Term.Name(name)) if kinds(name) =>
        (selected.pos.start, selected.pos.end, s"SiteType.Kind.$name")
      case named @ Type.Name("SiteType") if !named.parent.exists(_.isInstanceOf[Type.Select]) =>
        (named.pos.start, named.pos.end, "SiteType.Kind")
      case Term.Apply(
            selected @ Term.Select(Term.Select(Term.Name("SiteType"), Term.Name("Token")), Term.Name("lifted")),
            List(Term.Select(_, Term.Name("wire")))
          ) =>
        (selected.pos.start, selected.pos.end, "SiteType.Token.lift.carried")
    }
    val changed = (imports ++ members).sortBy(-_._1).foldLeft(source) { case (text, (start, end, replacement)) =>
      text.patch(start, replacement, end - start)
    }
    val ownPackage = tree.stats.collectFirst { case pkg: Pkg => pkg.ref.syntax }
    if ownPackage.contains("com.histmersion") && source.contains("package domain.catalogue.places\n") &&
      !changed.contains("import domain.catalogue.places.refinement.SiteType")
    then
      changed.replace(
        "package domain.catalogue.places\n",
        "package domain.catalogue.places\n\nimport domain.catalogue.places.refinement.SiteType\n"
      )
    else changed

  def main(args: Array[String]): Unit =
    if args.toList == List("--test") then
      val root = Path.of("tools/refactor/shared-site-type-fixture")
      val input = Files.readString(root.resolve("before.scala.txt"))
      val expected = Files.readString(root.resolve("after.scala.txt"))
      require(rewrite(input) == expected, "shared site-type fixture differs")
      require(rewrite(expected) == expected, "shared site-type rewrite is not idempotent")
      val local = "package com.histmersion\npackage domain.catalogue.places\n\nval kinds = SiteType.values\n"
      require(rewrite(local).contains("import domain.catalogue.places.refinement.SiteType"))
      println("shared site-type fixtures passed")
    else
      args.foreach { name =>
        val path = Path.of(name)
        val source = Files.readString(path)
        val changed = rewrite(source)
        if source != changed then
          Files.writeString(path, changed)
          println(name)
      }
