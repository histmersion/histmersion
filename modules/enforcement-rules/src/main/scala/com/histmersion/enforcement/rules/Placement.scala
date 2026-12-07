package com.histmersion.enforcement.rules

final case class Placement(area: String, part: String, roots: List[String], configuration: String = "main"):
  def trustsPluginApi: Boolean = area == "plugin-api" && part == "plugin-api" && configuration == "main"
  def inArea(name: String): Boolean = area == name
  def isPart(names: String*): Boolean = names.contains(part)
  def isModelLike: Boolean = isPart("model", "wire", "surface")
  def isClientFacing: Boolean =
    isPart("wire", "plugin-api") || area == "cli" || area == "web" || area == "wire-kernel" || area == "web-kernel" ||
      area == "cli-kernel"
  def mayDefineMain: Boolean = isPart("client", "tool", "plugin-resolver")
  def admitsPackage(pkg: String): Boolean =
    roots.exists(root => pkg == root || pkg.startsWith(root + "."))

object Placement:
  private val prefix = "histmersion:"

  def parse(options: List[String]): Either[String, Placement] =
    val values = options.flatMap { option =>
      val text = option.stripPrefix(prefix)
      text.split("=", 2).toList match
        case key :: value :: Nil => List(key -> value)
        case _                   => Nil
    }.toMap
    for
      area <- values.get("area").toRight("-P:histmersion:area is missing")
      part <- values.get("part").toRight("-P:histmersion:part is missing")
      roots <- values.get("roots").toRight("-P:histmersion:roots is missing")
      configuration <- values.get("configuration").toRight("-P:histmersion:configuration is missing")
    yield Placement(area, part, roots.split(";").toList.filter(_.nonEmpty), configuration)
