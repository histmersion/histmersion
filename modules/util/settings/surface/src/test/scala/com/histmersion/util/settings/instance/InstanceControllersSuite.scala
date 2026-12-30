package com.histmersion
package util.settings.instance

import api.settings.Field
import api.settings.instance.{About, Health, UiConfig}
import domain.kernel.entity.Id
import domain.kernel.principal.{Principal, User}
import util.jobs.Job
import util.settings.{Page, Setting}

import munit.FunSuite

import java.time.Instant

final class InstanceControllersSuite extends FunSuite:
  test("About's configuration file names the path, whether it was read, and every key that is no setting"):
    val file = Page.File(
      path = Some(Page.File.Path("/home/a/.config/histmersion/histmersion.conf")),
      presence = Page.File.Presence.Exists,
      version = Page.File.Version("ab"),
      unknown = Vector(
        Page.File.Unknown.OutsideRoot(Setting.Key("port")),
        Page.File.Unknown.OutsideRoot(Setting.Key("server.port"))
      )
    )
    assertEquals(
      InstanceControllers.configFile(file),
      About.ConfigFile(
        path = Some(About.ConfigFile.Path("/home/a/.config/histmersion/histmersion.conf")),
        loaded = About.ConfigFile.Loaded(literal = true),
        unknownKeys = Vector(Field.Key("port"), Field.Key("server.port"))
      )
    )

  test("health names the supervised converter's state and is degraded while it cannot be reached"):
    val schema = Health.Version("120")
    val warning = Health.Warning("background task x: 1 failed tick(s); retry in PT1S")
    def health(converter: Option[InstanceInspections.Converter], warnings: Vector[Health.Warning]) =
      InstanceControllers.health(schema, converter, warnings)
    val reachable = health(Some(InstanceInspections.Converter.Reachable), Vector.empty)
    assertEquals(reachable.status, Health.Status.Ok)
    assertEquals(reachable.converter, Some(Health.Converter("ok")))
    assertEquals(reachable.schemaVersion, Some(schema))
    val unreachable = health(Some(InstanceInspections.Converter.Unreachable), Vector.empty)
    assertEquals(unreachable.status, Health.Status.Degraded)
    assertEquals(unreachable.converter, Some(Health.Converter("unreachable")))
    val unsupervised = health(None, Vector.empty)
    assertEquals(unsupervised.status, Health.Status.Ok)
    assertEquals(unsupervised.converter, None)
    assertEquals(health(Some(InstanceInspections.Converter.Reachable), Vector(warning)).status, Health.Status.Degraded)

  test("a configuration file that is not there is shown as not read"):
    assertEquals(
      InstanceControllers.configFile(Page.File.absent),
      About.ConfigFile(path = None, loaded = About.ConfigFile.Loaded(literal = false), unknownKeys = Vector.empty)
    )

  test("the web page needs a key unless the request came in as the trusted local user"):
    val person = Principal.Person(Id.v7[User](Instant.EPOCH, Id.Random(high = 1L, low = 2L)))
    assertEquals(InstanceControllers.keyRequired(Principal.Local), UiConfig.KeyRequired(literal = false))
    assertEquals(InstanceControllers.keyRequired(person), UiConfig.KeyRequired(literal = true))
    assertEquals(InstanceControllers.keyRequired(Principal.Anonymous), UiConfig.KeyRequired(literal = true))

  test("setup is due on the web page exactly when the settings say so"):
    assertEquals(InstanceControllers.setupDue(Page.Setup.Due), UiConfig.SetupDue(literal = true))
    assertEquals(InstanceControllers.setupDue(Page.Setup.Done), UiConfig.SetupDue(literal = false))

  test("About's job counts carry every stage's count to its field"):
    val counts = Job.Counts(
      queued = Job.Count(1),
      running = Job.Count(2),
      paused = Job.Count(3),
      done = Job.Count(4),
      failed = Job.Count(5),
      cancelled = Job.Count(6)
    )
    assertEquals(
      InstanceControllers.jobs(counts),
      About.Jobs(
        queued = About.Jobs.Count(1),
        running = About.Jobs.Count(2),
        done = About.Jobs.Count(4),
        failed = About.Jobs.Count(5),
        paused = About.Jobs.Count(3),
        cancelled = About.Jobs.Count(6)
      )
    )
