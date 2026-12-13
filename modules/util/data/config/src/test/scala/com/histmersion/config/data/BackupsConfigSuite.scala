package com.histmersion
package config.data

import util.data.backup.Backup
import util.storage.Root

import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.time.Duration

final class BackupsConfigSuite extends FunSuite:
  test("all six master settings decode and preserve effective clamps"):
    val config = ConfigFactory.parseString("""histmersion.backups {
      dir = "temporary-backups"
      pg-bin-dir = "tools"
      timeout-seconds = -1
      request-wait-seconds = -1
      keep = -1
      restore-drain-seconds = -1
    }""")
    val read = BackupsConfig.read(config).fold(error => fail(error.toString), identity)
    assertEquals(read.dir, Root("temporary-backups"))
    assertEquals(read.pgBinDir, Root("tools"))
    assertEquals(read.timeoutSeconds.period, Duration.ofSeconds(1L))
    assertEquals(read.requestWaitSeconds.period, Duration.ZERO)
    assertEquals(read.restoreDrainSeconds.period, Duration.ZERO)
    assertEquals(Backup.Keep.prune(Vector.empty, read.keep), Vector.empty)
    val settings = read.settings
    assertEquals(settings.directory, read.dir)
    assertEquals(settings.tools, read.pgBinDir)
    assertEquals(settings.timeout, Duration.ofSeconds(1L))
    assertEquals(settings.waitForRequest, Duration.ZERO)
    assertEquals(settings.drain, Duration.ZERO)
    assertEquals(settings.keep, read.keep)

  test("the bundled layout relocates only the default backup directory and an unspecified tool directory"):
    val config = ConfigFactory.parseString("""histmersion.backups {
      dir = "backups"
      pg-bin-dir = ""
      timeout-seconds = 30
      request-wait-seconds = 0
      keep = 2
      restore-drain-seconds = 1
    }""")
    val defaults = BackupsConfig.Defaults(directory = Root("data/backups"), tools = Root("install/pg/bin"))
    val read = BackupsConfig.read(config).fold(error => fail(error.toString), identity)
    assertEquals(read.configured(Some(defaults)).directory, defaults.directory)
    assertEquals(read.configured(Some(defaults)).tools, defaults.tools)
    val changed = BackupsConfig
      .read(
        ConfigFactory
          .parseString("""histmersion.backups {
      dir = "chosen-backups"
      pg-bin-dir = "chosen-tools"
    }""").withFallback(config)
      )
      .fold(error => fail(error.toString), identity)
    assertEquals(changed.configured(Some(defaults)).directory, Root("chosen-backups"))
    assertEquals(changed.configured(Some(defaults)).tools, Root("chosen-tools"))
