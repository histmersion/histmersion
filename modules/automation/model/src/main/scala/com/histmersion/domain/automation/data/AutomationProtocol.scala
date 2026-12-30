package com.histmersion
package domain.automation.data

import util.data.exchange.Entry
import util.data.exchange.Kind
import util.data.exchange.MergeRule
import util.data.registry.{AliasFamily, Contribution, OwnedTable}
import util.database.Schema
import util.storage.Location

object AutomationProtocol:
  def contribution: Contribution = Contribution(
    owner = Contribution.Owner("automation"),
    stores = Vector(
      Contribution.Store(
        Location.AgentHomes,
        Contribution.Store.Name("agents"),
        Contribution.Store.Label("agent definitions"),
        Contribution.Store.Group("install"),
        None,
        Vector.empty,
        Vector.empty
      ),
      Contribution.Store(
        Location.CodexSessions,
        Contribution.Store.Name("codex-home"),
        Contribution.Store.Label("Codex home of the agent runs (transcripts, state)"),
        Contribution.Store.Group("other"),
        None,
        Vector.empty,
        Vector.empty
      )
    ),
    tables = Vector(
      OwnedTable(Schema.Table("agent_allowances")),
      OwnedTable(Schema.Table("agent_autopilot")),
      OwnedTable(Schema.Table("agent_leases")),
      OwnedTable(Schema.Table("agent_managers")),
      OwnedTable(Schema.Table("agent_messages")),
      OwnedTable(Schema.Table("agent_role_chains")),
      OwnedTable(Schema.Table("agent_role_fallthrough")),
      OwnedTable(Schema.Table("agent_state")),
      OwnedTable(Schema.Table("agent_steps")),
      OwnedTable(Schema.Table("approvals")),
      OwnedTable(Schema.Table("manager_events")),
      OwnedTable(Schema.Table("manager_hint_uses")),
      OwnedTable(Schema.Table("manager_hints")),
      OwnedTable(Schema.Table("manager_items")),
      OwnedTable(Schema.Table("plan_pools")),
      OwnedTable(Schema.Table("plan_quota_readings")),
      OwnedTable(Schema.Table("plan_quota_refreshes")),
      OwnedTable(Schema.Table("goals")),
      OwnedTable(Schema.Table("goal_aliases")),
      OwnedTable(Schema.Table("goal_focus")),
      OwnedTable(Schema.Table("goal_links")),
      OwnedTable(Schema.Table("goal_schedules")),
      OwnedTable(Schema.Table("queue_items"))
    ),
    carried = Vector(
      Entry(
        Entry.Name("entities/goals.ndjson"),
        Some(Kind.Goal),
        Some(Schema.Table("goals")),
        Vector(
          Entry.Step(Entry.Stage.Rows, Entry.Rank(42)),
          Entry.Step(Entry.Stage.Rows, Entry.Rank(48)),
          Entry.Step(Entry.Stage.Rows, Entry.Rank(52))
        ),
        Vector.empty
      ),
      Entry(
        Entry.Name("entities/queue.ndjson"),
        Some(Kind.QueueItem),
        Some(Schema.Table("queue_items")),
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(50))),
        Vector.empty
      ),
      Entry(
        Entry.Name("entities/goal-aliases.ndjson"),
        None,
        None,
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(49))),
        Vector.empty
      )
    ),
    mergeRules = Vector(
      MergeRule(
        Kind.Goal,
        Some(MergeRule.Label(Schema.Table("goals"), Schema.Column("slug"))),
        MergeRule.Referable.Yes,
        MergeRule.Planning.Inactive
      ),
      MergeRule(
        Kind.QueueItem,
        Some(
          MergeRule.Label(
            Schema.Table("queue_items"),
            Schema.Column("text"),
            MergeRule.Projection.Prefix(MergeRule.Length(60))
          )
        ),
        MergeRule.Referable.No,
        MergeRule.Planning.Inactive
      )
    ),
    aliases = Vector(
      AliasFamily(
        AliasFamily.Noun("goal"),
        AliasFamily.Word("slug"),
        record = AliasFamily.Column(Schema.Table("goals"), Schema.Column("slug")),
        alias = AliasFamily.Column(Schema.Table("goal_aliases"), Schema.Column("alias")),
        target = Schema.Column("goal_slug"),
        labels = Some(Kind.Goal),
        order = AliasFamily.Order(3)
      )
    )
  )
