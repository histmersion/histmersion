package com.histmersion
package domain.automation.agents

import com.augustnagro.magnum.*
import com.histmersion.util.database.NewtypeColumns.given
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.util.database.Unused
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}

/** The agent lease (V087): one agent server per database, the one that holds the named lease. Every statement runs on
  * the connection it is given (`AgentLease` opens it).
  */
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

  /** Claim (or renew) lease `name` for `owner` for `ttlSeconds`: it is taken when free, expired, or already ours.
    * `true` = we hold it now.
    */
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def claim(name: LeaseName, owner: LeaseOwner, ttlSeconds: TtlSeconds)(using DbCon): Boolean =
    sql"""INSERT INTO agent_leases (name, owner, until) VALUES ($name, $owner, now() + make_interval(secs => $ttlSeconds))
          ON CONFLICT (name) DO UPDATE SET owner = EXCLUDED.owner, until = EXCLUDED.until
          WHERE agent_leases.until < now() OR agent_leases.owner = EXCLUDED.owner
          RETURNING owner""".query[String].run().nonEmpty

  /** Take lease `name` for `owner` whoever holds it: after a restore, whose rows may name a holder of the database the
    * dump was taken from. Only the server that holds the database's instance lock calls it, so no other one runs.
    */
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def takeOver(name: LeaseName, owner: LeaseOwner, ttlSeconds: TtlSeconds)(using DbCon): Unit =
    val _ =
      sql"""INSERT INTO agent_leases (name, owner, until) VALUES ($name, $owner, now() + make_interval(secs => $ttlSeconds))
            ON CONFLICT (name) DO UPDATE SET owner = EXCLUDED.owner, until = EXCLUDED.until""".update.run()

  /** Give it up (a clean stop), so the next server need not wait for it to expire. */
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def release(name: LeaseName, owner: LeaseOwner)(using DbCon): Unit =
    Unused(sql"DELETE FROM agent_leases WHERE name = $name AND owner = $owner".update.run(), Unused.Why.Idempotent)

  /** Who holds it, until when, and whether that is in the past. */
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def holder(name: LeaseName)(using DbCon): Option[(LeaseOwner, LeaseExpiry, Boolean)] =
    sql"SELECT owner, to_char(until AT TIME ZONE 'UTC', $ts), until < now() FROM agent_leases WHERE name = $name"
      .query[(String, String, Boolean)]
      .run()
      .headOption
      .map((owner, until, expired) => (LeaseOwner(owner), LeaseExpiry(until), expired))
