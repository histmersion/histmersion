package com.histmersion
package config.data

import util.data.cluster.{Cluster, Tuning}
import util.process.Run

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class ClusterConfigSuite extends FunSuite:
  private def runtime(postgres: String) = ConfigFactory.parseString(s"""histmersion.runtime {
      enabled = false
      home = ""
      data-dir = ""
      pg-port = 5433
      converter-port = 8100
      postgres {
        shared-buffers = "auto"
        effective-cache-size = "auto"
        work-mem = "16MB"
        maintenance-work-mem = ""
        max-connections = 100
        start-seconds = 300
        stop-seconds = 60
        $postgres
      }
    }""")

  test("the bundled cluster's settings: its port, start and stop bounds, tuning and tool limits"):
    val settings = ClusterConfig.settings(runtime("")).fold(refusal => fail(refusal.sentence), identity)
    assertEquals(settings.port, Cluster.Port(5433))
    assertEquals(settings.start, Cluster.Seconds(300))
    assertEquals(settings.stop, Cluster.Seconds(60))
    assertEquals(settings.tuning.sharedBuffers, Tuning.Size.Auto)
    assertEquals(settings.tuning.maintenanceWorkMem, Tuning.Size.Unset)
    assertEquals(settings.tuning.maxConnections, Tuning.Connections(100))
    assertEquals(settings.tools.time, Run.Time(360000L))

  test("a size that is no size names its setting"):
    assertEquals(
      ClusterConfig.settings(runtime("""work-mem = "16 megs"""")).left.map(_.sentence),
      Left(
        "histmersion.runtime.postgres.work-mem is not a size: \"auto\", \"\" or a number with TB, GB, MB or kB"
      )
    )

  test("a port or bound that is not positive is refused"):
    assert(ClusterConfig.settings(runtime("start-seconds = 0")).isLeft)
    assert(
      ClusterConfig
        .settings(ConfigFactory.parseString("histmersion.runtime.pg-port = 0").withFallback(runtime("")))
        .isLeft
    )
