package com.histmersion.util.settings.instance

import com.histmersion.api.kernel.operation.{Command, Operation}
import com.histmersion.api.settings.Field
import com.histmersion.api.settings.instance.{About, Health, Info, Session, UiConfig}
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.operations.grant.Authorizer
import com.histmersion.util.database.Schema
import com.histmersion.util.jobs.{Job, JobService}
import com.histmersion.util.settings.{Page, SettingsSource}
import hearth.kindlings.optics.syntax.*
import io.scalaland.chimney.dsl.*

final class InstanceControllers(
    info: Info,
    build: About.Build,
    schema: Schema.Version,
    authorizer: Authorizer,
    jobs: JobService,
    settings: SettingsSource,
    ui: UiConfig,
    listing: Command.Listing,
    requirements: Operation.Requirements
):
  def version: Info = info

  def commands(using grant: Granted.InstanceRead): Command.Listing =
    listing.permitted(authorizer.permissions(grant.principal))

  def health: Health =
    Health(
      status = Health.Status.Ok,
      db = Health.Database.Ok,
      schemaVersion = Some(schema.transformInto[Health.Version]),
      converter = None,
      warnings = Vector.empty
    )

  def session(using grant: Granted.InstanceRead): Session =
    Session(
      principal = InstanceControllers.principal(grant.principal),
      permissions = authorizer.permitted(grant.principal).map(_.name.transformInto[Session.Name]),
      operations = requirements.callable(authorizer.permissions(grant.principal))
    )

  def about: About =
    val counted = jobs.counts
    About(
      name = info.name,
      build = build,
      health = health,
      jobs = InstanceControllers.jobs(counted.getOrElse(Job.Counts.none)),
      problems = counted.left.toOption.map(_ => About.Problem("the jobs could not be counted")).toVector,
      configFile = InstanceControllers.configFile(settings.file)
    )

  def config(using grant: Granted.InstanceRead): UiConfig =
    ui.modify(_.keyRequired)
      .setTo(InstanceControllers.keyRequired(grant.principal))
      .modify(_.setupDue)
      .setTo(InstanceControllers.setupDue(settings.setup))

object InstanceControllers:
  def keyRequired(principal: Principal): UiConfig.KeyRequired = principal match
    case Principal.Local                           => UiConfig.KeyRequired(literal = false)
    case Principal.Person(_) | Principal.Anonymous => UiConfig.KeyRequired(literal = true)

  def setupDue(setup: Page.Setup): UiConfig.SetupDue = setup match
    case Page.Setup.Due  => UiConfig.SetupDue(literal = true)
    case Page.Setup.Done => UiConfig.SetupDue(literal = false)

  def principal(principal: Principal): Session.Principal = principal match
    case Principal.Person(_) => Session.Principal.Person
    case Principal.Local     => Session.Principal.Local
    case Principal.Anonymous => Session.Principal.Anonymous

  def jobs(counts: Job.Counts): About.Jobs =
    About.Jobs(
      queued = counts.queued.transformInto[About.Jobs.Count],
      running = counts.running.transformInto[About.Jobs.Count],
      done = counts.done.transformInto[About.Jobs.Count],
      failed = counts.failed.transformInto[About.Jobs.Count],
      paused = counts.paused.transformInto[About.Jobs.Count],
      cancelled = counts.cancelled.transformInto[About.Jobs.Count]
    )

  def configFile(file: Page.File): About.ConfigFile =
    About.ConfigFile(
      path = file.path.transformInto[Option[About.ConfigFile.Path]],
      loaded = file.presence match
        case Page.File.Presence.Exists  => About.ConfigFile.Loaded(literal = true)
        case Page.File.Presence.Missing => About.ConfigFile.Loaded(literal = false)
      ,
      unknownKeys = file.unknown
        .map {
          case Page.File.Unknown.Undeclared(key)  => key
          case Page.File.Unknown.OutsideRoot(key) => key
        }
        .transformInto[Vector[Field.Key]]
    )
