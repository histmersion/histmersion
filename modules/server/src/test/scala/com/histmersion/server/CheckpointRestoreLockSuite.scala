package com.histmersion
package server

import kernel.boundary.text.Show.shown
import util.database.{Instance, TestDatabase}
import util.runtime.Scope

import munit.FunSuite

import java.sql.{Connection, DriverManager}
import java.time.Duration as Period
import java.util.concurrent.atomic.AtomicBoolean

import scala.annotation.tailrec
import scala.concurrent.duration.Duration

final class CheckpointRestoreLockSuite extends FunSuite:
  override val munitTimeout: Duration = Duration(2, "min")

  private val suite = "checkpoint_restore_lock"

  private def count(connection: Connection, query: String): Long =
    val statement = connection.createStatement()
    try
      val result = statement.executeQuery(query)
      try
        assert(result.next(), query)
        result.getLong(1)
      finally result.close()
    finally statement.close()

  private def waitingOnLock(connection: Connection): Boolean =
    count(
      connection,
      "SELECT count(*) FROM pg_locks WHERE NOT granted AND database = (SELECT oid FROM pg_database WHERE datname = current_database())"
    ) > 0

  @tailrec private def blockedOrDone(restored: AtomicBoolean, reader: Connection, attempts: Int): Unit =
    if !restored.get() && !waitingOnLock(reader) && attempts > 1 then
      Scope.sleep(Period.ofMillis(20))
      blockedOrDone(restored, reader, attempts - 1)

  private def tiles: Vector[String] = Vector("finding_places", "findings", "map_changes", "places")

  private def creator: String = """{"kind": "unattributed", "surface": "rest"}"""

  private def restoreCheckpoint(): Unit =
    TestDatabase.scripted(
      suite = suite,
      script = Vector(
        "SET session_replication_role = replica;",
        TestDatabase.emptying(tiles),
        s"INSERT INTO public.places (id, label, kind, creator) VALUES ('zz_tell', 'Zztell', 'site', '$creator');",
        s"INSERT INTO public.findings (id, citekey, claim, creator) VALUES ('zz_tell2001#1', 'zz_tell2001', 'settled', '$creator');",
        "INSERT INTO public.finding_places (finding_id, place_id) VALUES ('zz_tell2001#1', 'zz_tell');",
        "INSERT INTO public.map_changes (id, grp, weight) VALUES (1, 'places', 1), (2, 'corpus', 1);"
      ).mkString("\n")
    )

  test("a checkpoint restore beside the map tile upkeep's reads deadlocks neither"):
    TestDatabase.scratch(suite) { settings =>
      TestDatabase.opened(settings, Instance.Holder("checkpoint-restore-lock")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        restoreCheckpoint()
        val reader = DriverManager.getConnection(settings.url.shown, settings.login.shown, "")
        try
          reader.setAutoCommit(false)
          val versions = count(reader, "SELECT count(*) FROM (SELECT grp FROM map_changes GROUP BY grp) versions")
          val restored = AtomicBoolean(false)
          val sites = Scope.supervised {
            val restore = Scope.fork {
              restoreCheckpoint()
              restored.set(true)
            }
            blockedOrDone(restored, reader, attempts = 1500)
            val read = count(
              reader,
              "SELECT count(*) FROM places p WHERE EXISTS (SELECT 1 FROM finding_places fp JOIN findings f ON f.id = fp.finding_id WHERE fp.place_id = p.id)"
            )
            reader.commit()
            restore.join()
            read
          }
          assert(restored.get())
          assert(versions > 0 && sites > 0, s"versions $versions, sites $sites")
        finally reader.close()
      }
    }
