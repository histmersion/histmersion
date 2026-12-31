package com.histmersion
package server

import config.automation.GenerationConfig
import config.settings.Layers
import domain.automation.agents.{AgentRole, AgentTool}
import domain.automation.agents.generation.{CanonicalFiles, RuntimeTrees, TreeWriter}
import kernel.boundary.config.NewtypeConfig.given
import util.runtime.Startup
import util.storage.{Files, Key, Location, Root}

import hearth.kindlings.sconfigderivation.ConfigReader
import org.ekrich.config.ConfigValueFactory
import scribe.Logger

@main def generatePlugin(arguments: String*): Unit = Startup.onMain {
  val offered = summon[
    AgentTool.Names[
      (
          AgentTool.GetSource,
          AgentTool.Passages,
          AgentTool.Search,
          AgentTool.Facets,
          AgentTool.Neighbors,
          AgentTool.Query,
          AgentTool.GetArticle,
          AgentTool.Followups,
          AgentTool.CheckEdits,
          AgentTool.ArticleCoverage
      )
    ]
  ].names
  val written = for
    checkout <- arguments match
      case Seq(only) => Right(only)
      case _         => Left(s"expected one argument, the checkout's path, got ${arguments.size.toString}")
    reference <- Serving.Bundled.text(classOf[Composition].getClassLoader, Key("reference.conf"))
    layers <- Layers.of(reference, Layers.UserFile.none, Map.empty).left.map(_.toString)
    settings <- GenerationConfig.settings(layers.resolved).left.map(_.toString)
    root <- ConfigReader[Root].from(ConfigValueFactory.fromAnyRef(checkout)).left.map(_.getMessage)
    repository <- Files.existing(Location.Scratch, root).left.map(_.toString)
    canonical <- CanonicalFiles.read(repository, offered, AgentRole.values.toVector).left.map(_.toString)
    tree <- RuntimeTrees.repository(canonical, settings, canonical.known(offered).toSet).left.map(_.toString)
    done <- TreeWriter
      .checkedIn(repository, tree, Vector(Key("plugin/agents"), Key("plugin/skills")))
      .left
      .map(_.toString)
  yield done
  written match
    case Left(reason) =>
      Logger.root.error(s"plugin/ was not generated: $reason")
      System.exit(1)
    case Right(done) =>
      Logger.root.info(
        s"plugin/ generated: ${done.files.toString} files, ${done.written.toString} written, " +
          s"${done.removed.toString} removed"
      )
}
