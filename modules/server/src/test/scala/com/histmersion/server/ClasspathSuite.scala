package com.histmersion
package server

import scala.io.Source

class ClasspathSuite extends munit.FunSuite:
  import ClasspathSuite.*

  test("circe and cats arrive only through Chimp and sttp-ai"):
    val bad = rows.groupBy(r => (r.project, r.conf)).toList.sortBy(_._1).flatMap { case ((project, conf), rs) =>
      val byName = rs.map(r => r.module -> r).toMap
      rs.filter(r => Carried(r.organization)).flatMap { r =>
        unexplained(r.module, byName).map(chain => s"$project/$conf: ${chain.mkString(" <- ")}")
      }
    }
    assert(rows.nonEmpty, "dependency-callers.tsv is empty")
    assert(
      bad.isEmpty,
      bad.mkString("circe or cats on a class path through something else than a carrier:\n", "\n", "")
    )

  test("the CLI's class path has no circe and no Typelevel library at all"):
    val cli = rows.filter(r => r.project == "cli" && Carried(r.organization)).map(_.module)
    assert(rows.exists(_.project == "cli"), "no cli rows in dependency-callers.tsv")
    assert(cli.isEmpty, cli.mkString("on the CLI's class path: ", ", ", ""))

  test("a module of ours bringing circe would be caught"):
    val rs = List(
      Row("x", "runtime", "io.circe", "circe-core_3", "0.14.17", List("com.histmersion:histmersion-api_3")),
      Row("x", "runtime", "com.histmersion", "histmersion-api_3", "0.1.0", Nil)
    )
    assertEquals(
      unexplained("io.circe:circe-core_3", rs.map(r => r.module -> r).toMap).map(_.mkString(" <- ")),
      List("io.circe:circe-core_3 <- com.histmersion:histmersion-api_3")
    )

object ClasspathSuite:
  final case class Row(
      project: String,
      conf: String,
      organization: String,
      name: String,
      revision: String,
      callers: List[String]
  ):
    def module: String = s"$organization:$name"

  val Carried: Set[String] = Set("io.circe", "org.typelevel")

  val Carriers: Set[String] = Set(
    "com.softwaremill.chimp:chimp-core_3",
    "com.softwaremill.chimp:chimp-server_3",
    "com.softwaremill.sttp.ai:core_3",
    "com.softwaremill.sttp.ai:agent-testkit_3"
  )

  lazy val rows: List[Row] =
    Source.fromResource("dependency-callers.tsv").getLines().toList.filter(_.nonEmpty).map { l =>
      val c = l.split("\t", -1)
      Row(c(0), c(1), c(2), c(3), c(4), c(5).split(",").toList.filter(_.nonEmpty))
    }

  def unexplained(module: String, byName: Map[String, Row], seen: Set[String] = Set.empty): List[List[String]] =
    if Carriers(module) || seen(module) then Nil
    else
      byName.get(module) match
        case Some(r) if r.organization != "com.histmersion" && r.callers.nonEmpty =>
          r.callers.flatMap(c => unexplained(c, byName, seen + module).map(module :: _))
        case _ => List(List(module))
