package com.histmersion
package util.data.cluster

import munit.FunSuite

final class TuningSuite extends FunSuite:
  private def size(text: String): Option[Tuning.Size] =
    Tuning.Size.from(Tuning.Written.lift.carried(Cluster.Text.of(text)))
  private def bytes(count: Long, scale: Tuning.Scale): Tuning.Bytes =
    Tuning.Bytes.of(count, scale).getOrElse(fail(s"no $count ${scale.toString}"))
  private def memory(gigabytes: Long): Tuning.Memory =
    Tuning.Memory
      .counted(Cluster.Text.of((gigabytes * Tuning.Scale.Gigabytes.bytes).toString))
      .getOrElse(fail("no memory"))
  private def value(text: String): Tuning.Setting.Value = Tuning.Setting.Value.of(text)

  test("a size is empty (Postgres' default), auto, or a whole number of TB, GB, MB or kB"):
    assertEquals(size(""), Some(Tuning.Size.Unset))
    assertEquals(size("  "), Some(Tuning.Size.Unset))
    assertEquals(size("auto"), Some(Tuning.Size.Auto))
    assertEquals(size("AUTO"), Some(Tuning.Size.Auto))
    assertEquals(size("16MB"), Some(Tuning.Size.Exactly(bytes(16, Tuning.Scale.Megabytes))))
    assertEquals(size("2 GB"), Some(Tuning.Size.Exactly(bytes(2, Tuning.Scale.Gigabytes))))
    assertEquals(size("512kB"), Some(Tuning.Size.Exactly(bytes(512, Tuning.Scale.Kilobytes))))
    Vector("16mb", "16", "MB", "1.5GB", "-1MB", "0MB", "99999999999999TB").foreach(text =>
      assertEquals(size(text), None, text)
    )

  test("a size is written in the largest unit that divides it"):
    assertEquals(bytes(2048, Tuning.Scale.Megabytes).written, value("2GB"))
    assertEquals(bytes(1536, Tuning.Scale.Megabytes).written, value("1536MB"))
    assertEquals(bytes(1, Tuning.Scale.Terabytes).written, value("1TB"))
    assertEquals(bytes(3, Tuning.Scale.Kilobytes).written, value("3kB"))

  test("auto sizes follow the machine's memory within their bounds"):
    val ram = Some(memory(16))
    assertEquals(Tuning.Size.Auto.on(Tuning.Parameter.SharedBuffers, ram), Some(bytes(1, Tuning.Scale.Gigabytes)))
    assertEquals(Tuning.Size.Auto.on(Tuning.Parameter.EffectiveCacheSize, ram), Some(bytes(8, Tuning.Scale.Gigabytes)))
    assertEquals(Tuning.Size.Auto.on(Tuning.Parameter.WorkMem, ram), Some(bytes(16, Tuning.Scale.Megabytes)))
    assertEquals(
      Tuning.Size.Auto.on(Tuning.Parameter.MaintenanceWorkMem, ram),
      Some(bytes(512, Tuning.Scale.Megabytes))
    )
    val small = Some(memory(1))
    assertEquals(Tuning.Size.Auto.on(Tuning.Parameter.SharedBuffers, small), Some(bytes(128, Tuning.Scale.Megabytes)))
    assertEquals(
      Tuning.Size.Auto.on(Tuning.Parameter.EffectiveCacheSize, small),
      Some(bytes(512, Tuning.Scale.Megabytes))
    )
    val large = Some(memory(256))
    assertEquals(Tuning.Size.Auto.on(Tuning.Parameter.SharedBuffers, large), Some(bytes(2, Tuning.Scale.Gigabytes)))
    assertEquals(
      Tuning.Size.Auto.on(Tuning.Parameter.MaintenanceWorkMem, large),
      Some(bytes(1, Tuning.Scale.Gigabytes))
    )

  test("auto without a known memory and an empty size leave Postgres' default; an exact size is kept"):
    Tuning.Parameter.values.foreach { parameter =>
      assertEquals(Tuning.Size.Auto.on(parameter, None), None)
      assertEquals(Tuning.Size.Unset.on(parameter, Some(memory(16))), None)
      val exact = bytes(64, Tuning.Scale.Megabytes)
      assertEquals(Tuning.Size.Exactly(exact).on(parameter, None), Some(exact))
    }

  test("the settings name Postgres' parameters, always end with max_connections and skip the unset ones"):
    val tuning = Tuning(
      sharedBuffers = Tuning.Size.Auto,
      effectiveCacheSize = Tuning.Size.Unset,
      workMem = Tuning.Size.Exactly(bytes(16, Tuning.Scale.Megabytes)),
      maintenanceWorkMem = Tuning.Size.Exactly(bytes(64, Tuning.Scale.Megabytes)),
      maxConnections = Tuning.Connections(100)
    )
    assertEquals(
      tuning.settings(Some(memory(16))).map(setting => (setting.name, setting.value)),
      Vector(
        (Tuning.Setting.Name.of("shared_buffers"), value("1GB")),
        (Tuning.Setting.Name.of("work_mem"), value("16MB")),
        (Tuning.Setting.Name.of("maintenance_work_mem"), value("64MB")),
        (Tuning.Setting.Name.of("max_connections"), value("100"))
      )
    )
    assertEquals(Tuning.Parameter.SharedBuffers.key, Tuning.Key.of("shared-buffers"))
    assertEquals(Tuning.Parameter.MaintenanceWorkMem.key, Tuning.Key.of("maintenance-work-mem"))

  test("the machine's memory is read from sysctl's byte count and from /proc/meminfo"):
    assertEquals(Tuning.Memory.counted(Cluster.Text.of("17179869184\n")), Some(memory(16)))
    assertEquals(Tuning.Memory.counted(Cluster.Text.of("lots")), None)
    val meminfo = "MemFree:         1024 kB\nMemTotal:       16777216 kB\n"
    assertEquals(Tuning.Memory.listed(Cluster.Text.of(meminfo)), Some(memory(16)))
    assertEquals(Tuning.Memory.listed(Cluster.Text.of("MemTotal: 16 GB\n")), None)
    assertEquals(Tuning.Memory.listed(Cluster.Text.of("")), None)
