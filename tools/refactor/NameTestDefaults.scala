//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.17.4

import scala.meta.*

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

object NameTestDefaults:
  val defaults: Set[String] = Set(
    "bundled",
    "offline",
    "mcpLimits",
    "basemapSite",
    "basemap",
    "terrainSampler",
    "owner",
    "reader",
    "researcher",
    "build",
    "sessions",
    "authentication",
    "roles",
    "clock",
    "volumes",
    "runTokenSeed",
    "origin",
    "recording",
    "log",
    "logPages"
  )

  private val holders: Map[String, Set[String]] =
    Map("TestComposition" -> defaults, "LibraryOracleServer" -> Set("bundled"))

  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val holdersAt = tree
      .collect {
        case Term.Select(holder @ Term.Name(name), Term.Name(member)) if holders.get(name).exists(_(member)) =>
          holder.pos
      }
      .sortBy(-_.start)
    holdersAt.foldLeft(source)((text, position) => text.take(position.start) + "TestDefaults" + text.drop(position.end))

  @main def nameTestDefaults(paths: String*): Unit =
    paths.map(Path.of(_)).foreach { path =>
      val source = Files.readString(path, UTF_8)
      val updated = rewritten(source)
      if updated != source then Files.writeString(path, updated, UTF_8)
    }
