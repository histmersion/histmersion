package com.histmersion.cli

import com.histmersion.api.kernel.problem.Problem
import com.histmersion.api.plugins.PluginsReport
import munit.FunSuite

final class PluginApprovalSuite extends FunSuite:
  private def entry(id: PluginsReport.Id, errors: Vector[Problem]): PluginsReport.Entry =
    PluginsReport.Entry(
      id,
      PluginsReport.Version("1.0.0"),
      PluginsReport.SpiVersion(23),
      PluginsReport.Enabled(literal = true),
      PluginsReport.State.Failed,
      Vector.empty,
      errors
    )

  private def report(entries: PluginsReport.Entry*): PluginsReport =
    PluginsReport(PluginsReport.SpiVersion(23), entries.toVector, Vector.empty)

  private val unapproved = Problem(
    Problem.Group("plugins"),
    Problem.Case("Unapproved"),
    Problem.Text(
      "the grants of zq-own (sha256:abababababababababababababababababababababababababababababababab) " +
        "are not approved: run `histmersion plugin approve zq-own`"
    )
  )

  test("`plugin approve <id>` is the command, and nothing else"):
    assert(PluginApproval.selected(Vector("plugin", "approve", "zq-own")))
    assert(!PluginApproval.selected(Vector("plugin", "approve")))
    assert(!PluginApproval.selected(Vector("plugin", "approve", "--all")))
    assert(!PluginApproval.selected(Vector("plugins")))

  test("the digest to approve is the one the server names for that plugin's unapproved grants"):
    val listed =
      report(entry(PluginsReport.Id("zq-own"), Vector(unapproved)), entry(PluginsReport.Id("other"), Vector.empty))
    assertEquals(PluginApproval.awaiting(listed, "zq-own"), Right("ab" * 32))
    assert(PluginApproval.awaiting(listed, "other").isLeft)
    assert(PluginApproval.awaiting(listed, "missing").isLeft)
