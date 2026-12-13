package com.histmersion
package api.data.backup

import api.kernel.operation.{Permission, Surface}
import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite

final class BackupSuite extends FunSuite:
  private def info: Backup.Info = readFromString[Backup.Info](
    """{"file":"histmersion-20261213T101112Z.dump","bytes":2000,"createdAt":"2026-12-13T10:11:12Z"}"""
  )

  private def running: Backup.Status = Backup.Status(
    file = info.file,
    state = Backup.State.Running,
    durationMs = Backup.Elapsed(2999L),
    bytes = None,
    sha256 = None,
    problems = None,
    pruned = Vector.empty
  )

  test("backup records retain timestamps, explicit absent fields, empty pruning and string states"):
    val encoded = writeToString[Backup.Info](info)
    assert(encoded.contains("\"createdAt\":\"2026-12-13T10:11:12Z\""))
    assertEquals(readFromString[Backup.Info](encoded), info)
    val status = writeToString[Backup.Status](running)
    assert(status.contains("\"state\":\"running\""))
    assert(status.contains("\"bytes\":null"))
    assert(status.contains("\"problems\":null"))
    assert(status.contains("\"pruned\":[]"))

  test("listing and all progress states preserve master's Markdown"):
    assertEquals(Backup.listing(Vector.empty).shown, "_No backups on the server yet._")
    assertEquals(
      Backup.listing(Vector(info)).shown,
      "### 1 backup(s)\n\n- **histmersion-20261213T101112Z.dump** — 2.0 kB · 2026-12-13T10:11:12Z"
    )
    assertEquals(
      Backup.progress(running).shown,
      "### Backup running\n\n- **file:** histmersion-20261213T101112Z.dump\n- **for:** 2 s — " +
        "`histmersion backup` waits for it; `GET /api/backup/status` reports when it is written"
    )
    val done = readFromString[Backup.Status](
      """{"file":"histmersion-20261213T101112Z.dump","state":"done","durationMs":2999,"bytes":2000,"sha256":"digest","problems":null,"pruned":["older.dump"]}"""
    )
    assertEquals(
      Backup.progress(done).shown,
      "### Backup written\n\n- **file:** histmersion-20261213T101112Z.dump\n- **size:** 2.0 kB\n" +
        "- **sha256:** `digest`\n- **took:** 2999 ms\n- **pruned** (older than the newest kept): older.dump"
    )
    assertEquals(
      Backup
        .progress(
          readFromString[Backup.Status](
            """{"file":"histmersion-20261213T101112Z.dump","state":"done","durationMs":2999,"bytes":null,"sha256":null,"problems":null,"pruned":[]}"""
          )
        )
        .shown,
      "### Backup written\n\n- **file:** histmersion-20261213T101112Z.dump"
    )
    val failed = readFromString[Backup.Status](
      """{"file":"histmersion-20261213T101112Z.dump","state":"failed","durationMs":2999,"bytes":null,"sha256":null,"problems":[{"group":"backup","case":"failed","text":"tool failed"}],"pruned":[]}"""
    )
    assertEquals(
      Backup.progress(failed).shown,
      "### Backup failed\n\n- **file:** histmersion-20261213T101112Z.dump\n- **error:** tool failed"
    )
    val unknown = readFromString[Backup.Status](
      """{"file":"histmersion-20261213T101112Z.dump","state":"failed","durationMs":2999,"bytes":null,"sha256":null,"problems":null,"pruned":[]}"""
    )
    assert(Backup.progress(unknown).shown.endsWith("**error:** unknown"))

  test("a completed archive retains and renders pruning failures"):
    val done = readFromString[Backup.Status](
      """{"file":"fixture.dump","state":"done","durationMs":0,"bytes":5,"sha256":"digest","problems":[{"group":"backup","case":"Interrupted","text":"pruning interrupted"}],"pruned":[]}"""
    )
    assert(Backup.progress(done).shown.endsWith("- **warning:** pruning interrupted"))

  test("one catalogue declares the four permissions and immutable download metadata"):
    assertEquals(BackupOperations.operations.size, 4)
    assertEquals(
      BackupOperations.requirements.map(_.permission),
      Vector(
        Permission.Name("settings.write"),
        Permission.Name("settings.read"),
        Permission.Name("settings.read"),
        Permission.Name("settings.read")
      )
    )
    val operation = BackupOperations.operation(BackupOperations.Download)
    assert(operation.surfaces.offered.contains(Surface.Rest))
    assert(!operation.surfaces.offered.contains(Surface.Mcp))
    val described = operation.exchange.output.download.getOrElse(fail("download descriptor"))(info)
    assertEquals(described.contentType, "application/octet-stream")
    assertEquals(described.disposition, "attachment; filename=\"histmersion-20261213T101112Z.dump\"")
