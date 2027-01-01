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

  val agentDefaults: Set[String] = Set("scratchLimits", "toolResultCaps", "agentGeneration")

  val catalogueDefaults: Set[String] = Set(
    "bundledEvents",
    "proximity",
    "events",
    "placeScope",
    "eventReading",
    "catalogueStanding",
    "periodsBounds",
    "gazetteerFiles",
    "gazetteerLimits",
    "gazetteerSettings"
  )

  val libraryDefaults: Set[String] =
    Set("passages", "searching", "linkSettings", "eventLinks", "eventJobs", "tileSettings", "eventsLimits")

  private def holderOf(member: String): Option[String] =
    if defaults(member) then Some("TestDefaults")
    else if agentDefaults(member) then Some("TestAgentDefaults")
    else if catalogueDefaults(member) then Some("TestCatalogueDefaults")
    else if libraryDefaults(member) then Some("TestLibraryDefaults")
    else None

  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val holdersAt = tree
      .collect {
        case Term.Select(holder @ Term.Name("TestComposition"), Term.Name(member)) if holderOf(member).isDefined =>
          holder.pos -> holderOf(member).get
        case Term.Select(holder @ Term.Name("LibraryOracleServer"), Term.Name("bundled")) =>
          holder.pos -> "TestDefaults"
      }
      .sortBy(-_._1.start)
    holdersAt.foldLeft(source) { case (text, (position, name)) =>
      text.take(position.start) + name + text.drop(position.end)
    }

  @main def renameToTestDefaults(paths: String*): Unit =
    paths.map(Path.of(_)).foreach { path =>
      val source = Files.readString(path, UTF_8)
      val updated = rewritten(source)
      if updated != source then Files.writeString(path, updated, UTF_8)
    }
