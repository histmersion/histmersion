package com.histmersion
package domain.automation.agents

import com.augustnagro.magnum.*
import com.histmersion.util.database.NewtypeColumns.given
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.util.database.Unused
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Visibility, "pending G11 (what only its (sub)domain names is package-private)")
@atBoundary(BoundaryKind.Sql, "reads and writes the lease tables and their row codecs")
object LeaseRepo:
  type LeaseExpiry = LeaseExpiry.T
  object LeaseExpiry extends Newtype[String, Pure]
  type LeaseName = LeaseName.T
  object LeaseName extends Newtype[String, Pure]
  type LeaseOwner = LeaseOwner.T
  object LeaseOwner extends Newtype[String, Pure]:
    def ofProcess(host: String, pid: Long): LeaseOwner = LeaseOwner(s"$host:$pid")
  type TtlSeconds = TtlSeconds.T
  object TtlSeconds extends Newtype[Int, Pure]:
    def forTick(tickSeconds: Int): TtlSeconds = TtlSeconds(3 * math.max(5, tickSeconds))

  private val ts = sql"""'YYYY-MM-DD"T"HH24:MI:SS"Z"'"""

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def claim(name: LeaseName, owner: LeaseOwner, ttlSeconds: TtlSeconds)(using DbCon): Boolean =
    sql"""INSERT INTO agent_leases (name, owner, until) VALUES ($name, $owner, now() + make_interval(secs => $ttlSeconds))
          ON CONFLICT (name) DO UPDATE SET owner = EXCLUDED.owner, until = EXCLUDED.until
          WHERE agent_leases.until < now() OR agent_leases.owner = EXCLUDED.owner
          RETURNING owner""".query[String].run().nonEmpty

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def takeOver(name: LeaseName, owner: LeaseOwner, ttlSeconds: TtlSeconds)(using DbCon): Unit =
    val _ =
      sql"""INSERT INTO agent_leases (name, owner, until) VALUES ($name, $owner, now() + make_interval(secs => $ttlSeconds))
            ON CONFLICT (name) DO UPDATE SET owner = EXCLUDED.owner, until = EXCLUDED.until""".update.run()

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def release(name: LeaseName, owner: LeaseOwner)(using DbCon): Unit =
    Unused(sql"DELETE FROM agent_leases WHERE name = $name AND owner = $owner".update.run(), Unused.Why.Idempotent)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def holder(name: LeaseName)(using DbCon): Option[(LeaseOwner, LeaseExpiry, Boolean)] =
    sql"SELECT owner, to_char(until AT TIME ZONE 'UTC', $ts), until < now() FROM agent_leases WHERE name = $name"
      .query[(String, String, Boolean)]
      .run()
      .headOption
      .map((owner, until, expired) => (LeaseOwner(owner), LeaseExpiry(until), expired))
