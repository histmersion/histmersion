package com.histmersion.server

import com.histmersion.api.personal.PersonalOperations
import com.histmersion.api.settings.SettingsOperations
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.personal.{BookmarkService, MarksControllers, MarksHandlers, NoteService}
import com.histmersion.api.settings.instance.{Info, InstanceOperations}
import com.histmersion.operations.grant.Authorizer
import com.histmersion.operations.registry.Registry
import com.histmersion.util.database.Schema
import com.histmersion.config.personal.PersonalConfig
import com.histmersion.config.settings.Layers
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.runtime.{Graph, Hot, Live, Plan}
import com.histmersion.util.settings.Setting
import com.histmersion.util.settings.instance.{InstanceControllers, InstanceHandlers}
import com.histmersion.util.settings.{
  Access,
  Page,
  SettingsControllers,
  SettingsHandlers,
  SettingsService,
  SettingsSource
}
import hearth.kindlings.di.DI
import sttp.shared.Identity
import sttp.tapir.AnyEndpoint
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.netty.sync.NettySyncServerOptions

final class Composition(
    val settings: SettingsSource,
    val access: Access,
    val info: Info,
    val schema: Schema.Version,
    val bookmarks: BookmarkService,
    val notes: NoteService,
    val listLimit: Live[Paging.Size],
    val reloading: Reloading
):
  lazy val policy: ServerPolicy = DI.wire[ServerPolicy]
  lazy val authorizer: Authorizer = DI.wire[Authorizer]
  lazy val authentication: ServerAuthentication = DI.wire[ServerAuthentication]
  lazy val answers: ServerAnswers = DI.wire[ServerAnswers]
  lazy val registry: Registry = DI.wire[Registry]
  lazy val settingsService: SettingsService = SettingsService(settings, Page.Restart.Manual)
  lazy val settingsControllers: SettingsControllers = DI.wire[SettingsControllers]
  lazy val settingsHandlers: SettingsHandlers = DI.wire[SettingsHandlers]
  lazy val instanceControllers: InstanceControllers = DI.wire[InstanceControllers]
  lazy val instanceHandlers: InstanceHandlers = DI.wire[InstanceHandlers]
  lazy val marksControllers: MarksControllers = DI.wire[MarksControllers]
  lazy val marksHandlers: MarksHandlers = DI.wire[MarksHandlers]

  def options: NettySyncServerOptions =
    NettySyncServerOptions.customiseInterceptors.decodeFailureHandler(registry.decodeFailures).options

  def documented: Vector[AnyEndpoint] =
    registry.documented[InstanceOperations](InstanceOperations) ++
      registry.documented[SettingsOperations](SettingsOperations) ++
      registry.documented[PersonalOperations](PersonalOperations)

  def endpoints: Vector[ServerEndpoint[Any, Identity]] =
    registry.rest[InstanceOperations](InstanceOperations, instanceHandlers) ++
      registry.rest[SettingsOperations](SettingsOperations, settingsHandlers) ++
      registry.rest[PersonalOperations](PersonalOperations, marksHandlers)

object Composition:
  def listLimit(graph: Graph[Layers]): Either[Problems, Live[Paging.Size]] =
    graph
      .node[Paging.Size](Plan.Name("personal.list-limit"), Vector.empty, Vector(Plan.Key("histmersion.personal")))(
        building =>
          PersonalConfig
            .settings(building.config.resolved)
            .map(_.listLimit)
            .left
            .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.personal.list-limit"))))
      )(using Hot.Release.nothing)
      .map(hot => Live.of(graph, hot))
