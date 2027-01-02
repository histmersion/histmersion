package com.histmersion
package util.settings.instance

import api.kernel.operation.{Command, Operation}
import api.settings.Field
import api.settings.instance.{About, Health, Info, Session, UiConfig}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.Authorizer
import util.database.Schema
import util.jobs.{Job, JobService}
import util.runtime.Periodic
import util.settings.{Page, SettingsSource}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import scala.caps.SharedCapability

final class InstanceControllers(
    info: Info,
    build: About.Build,
    schema: Schema.Version,
    authorizer: Authorizer,
    jobs: JobService,
    settings: SettingsSource,
    ui: UiConfig,
    listing: Command.Listing,
    requirements: Operation.Requirements,
    inspections: InstanceInspections = InstanceInspections.none,
    periodic: Periodic.Monitor,
    readings: PageReadings = PageReadings.asConfigured
) extends SharedCapability:
  def version: Info = info

  def commands(using grant: Granted.InstanceRead): Command.Listing =
    listing.permitted(authorizer.permissions(grant.principal))

  def health: Health =
    val warnings = periodic.statuses
      .filter(_.lastFailure.nonEmpty)
      .map(status => Health.Warning.lift.carried(InstanceControllers.WarningText.of(status)))
    InstanceControllers.health(schema.transformInto[Health.Version], inspections.converter, warnings)

  def session(using grant: Granted.InstanceRead): Session =
    Session(
      principal = InstanceControllers.principal(grant.principal),
      permissions = authorizer.permitted(grant.principal).map(_.name.transformInto[Session.Name]),
      operations = requirements.callable(authorizer.permissions(grant.principal))
    )

  def about: About =
    val counted = jobs.counts
    val inspected = inspections.read
    val acquisition = inspected.getOrElse(About.Inspections.none)
    About(
      name = info.name,
      build = build,
      health = health,
      jobs = InstanceControllers.jobs(counted.getOrElse(Job.Counts.none)),
      problems = counted.left.toOption.map(_ => About.Problem("the jobs could not be counted")).toVector ++
        inspected.left.toOption.map(_ => About.Problem("the acquisition status could not be read")).toVector ++
        inspections.notices,
      configFile = InstanceControllers.configFile(settings.file),
      acquireRecheck = acquisition.recheck,
      upstreams = acquisition.upstreams
    )

  def config(using grant: Granted.InstanceRead): UiConfig =
    readings.read(
      ui.modify(_.keyRequired)
        .setTo(InstanceControllers.keyRequired(grant.principal))
        .modify(_.setupDue)
        .setTo(InstanceControllers.setupDue(settings.setup))
    )

object InstanceControllers:
  private type WarningText = WarningText.T
  private object WarningText extends Newtype[String, Pure]:
    def of(status: Periodic.Status): WarningText =
      carry(
        s"background task ${status.name.shown}: ${status.failures.shown} failed tick(s); retry in ${status.retryIn.toString}"
      )

  def health(
      schema: Health.Version,
      converter: Option[InstanceInspections.Converter],
      warnings: Vector[Health.Warning]
  ): Health =
    val reachable = !converter.contains(InstanceInspections.Converter.Unreachable)
    Health(
      status = if warnings.isEmpty && reachable then Health.Status.Ok else Health.Status.Degraded,
      db = Health.Database.Ok,
      schemaVersion = Some(schema),
      converter = converter.map {
        case InstanceInspections.Converter.Reachable   => Health.Converter("ok")
        case InstanceInspections.Converter.Unreachable => Health.Converter("unreachable")
      },
      warnings = warnings
    )

  def keyRequired(principal: Principal): UiConfig.KeyRequired = principal match
    case Principal.Local | Principal.Delegated                           => UiConfig.KeyRequired(literal = false)
    case Principal.Person(_) | Principal.Anonymous | Principal.System(_) => UiConfig.KeyRequired(literal = true)

  def setupDue(setup: Page.Setup): UiConfig.SetupDue = setup match
    case Page.Setup.Due  => UiConfig.SetupDue(literal = true)
    case Page.Setup.Done => UiConfig.SetupDue(literal = false)

  def principal(principal: Principal): Session.Principal = principal match
    case Principal.Person(_)                       => Session.Principal.Person
    case Principal.Local | Principal.Delegated     => Session.Principal.Local
    case Principal.Anonymous | Principal.System(_) => Session.Principal.Anonymous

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
        .map { case Page.File.Unknown.OutsideRoot(key) => key }
        .transformInto[Vector[Field.Key]]
    )
