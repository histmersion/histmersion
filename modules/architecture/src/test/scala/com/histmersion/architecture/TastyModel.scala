package com.histmersion
package architecture

import arch4s.core.ScalaTypes
import arch4s.importer.TastyImporter

import java.nio.file.{Files, Path}

import scala.io.Source

object TastyModel:
  private def products: List[(String, String, Path)] =
    val source = Source.fromResource("histmersion/tasty-products.tsv")
    try
      source.getLines().toList.map { line =>
        line.split("\t").toList match
          case List(part, configuration, path) => (part, configuration, Path.of(path))
          case _ => throw IllegalStateException("[M-ARCH-INPUT] malformed compiled product row")
      }
    finally source.close()

  private def imported(configuration: String): ScalaTypes =
    val selected = products.filter(_._2 == configuration)
    require(selected.nonEmpty, "[M-ARCH-INPUT] no compiled products")
    selected.foreach { (part, _, path) =>
      require(Files.exists(path), s"[M-ARCH-INPUT] missing compiled product for $part")
    }
    val model = TastyImporter.importPaths(selected.map(_._3).distinct)
    require(model.types.nonEmpty, s"[M-ARCH-INPUT] no $configuration TASTy imported")
    model

  def production: ScalaTypes = imported("compile")
  def tests: ScalaTypes = imported("test")

  def fixtures: ScalaTypes =
    TastyImporter.importPaths(Seq(Path.of(getClass.getProtectionDomain.nn.getCodeSource.nn.getLocation.nn.toURI.nn)))

  def layers(model: ScalaTypes): Map[String, String] =
    val root = products
      .find(_._2 == "root")
      .map(_._3)
      .getOrElse(throw IllegalStateException("[M-ARCH-INPUT] no build root"))
    val source = Source.fromResource("histmersion/source-layout.tsv")
    val roots = try
      source.getLines().toList.flatMap { line =>
        line.split("\t").toList match
          case _ :: kind :: paths if Set("model", "wire", "infra").contains(kind) =>
            paths.map(path => Path.of(path).toAbsolutePath.normalize -> kind)
          case _ => Nil
      }
    finally source.close()
    model.types.flatMap { tpe =>
      tpe.pos.orElse(tpe.dependencies.flatMap(_.pos).headOption).flatMap { position =>
        val path = root.resolve(position.file).normalize
        roots.find((root, _) => path.startsWith(root)).map((_, kind) => tpe.name -> kind)
      }
    }.toMap
