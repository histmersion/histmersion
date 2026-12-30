package com.histmersion
package domain.automation.data

import util.data.exchange.Entry
import util.data.exchange.Kind
import util.data.exchange.MergeRule
import util.data.registry.{AliasFamily, Contribution, OwnedTable}
import util.database.Schema
import util.storage.Location

object AutomationProtocol:
  private def engine: OwnedTable.Reason = OwnedTable.Reason(
    "the agent engine's runs, leases, quotas, managers and settings on this instance: a backup keeps them, " +
      "a bundle shares the research they produced"
  )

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
      OwnedTable.local(Schema.Table("agent_allowances"), AutomationProtocol.engine),
      OwnedTable.local(Schema.Table("agent_autopilot"), AutomationProtocol.engine),
      OwnedTable.local(Schema.Table("agent_leases"), AutomationProtocol.engine),
      OwnedTable.local(Schema.Table("agent_managers"), AutomationProtocol.engine),
      OwnedTable.local(Schema.Table("agent_messages"), AutomationProtocol.engine),
      OwnedTable.local(Schema.Table("agent_role_chains"), AutomationProtocol.engine),
      OwnedTable.local(Schema.Table("agent_role_fallthrough"), AutomationProtocol.engine),
      OwnedTable.local(Schema.Table("agent_state"), AutomationProtocol.engine),
      OwnedTable.local(Schema.Table("agent_steps"), AutomationProtocol.engine),
      OwnedTable.local(Schema.Table("approvals"), AutomationProtocol.engine),
      OwnedTable.local(Schema.Table("manager_events"), AutomationProtocol.engine),
      OwnedTable.local(Schema.Table("manager_hint_uses"), AutomationProtocol.engine),
      OwnedTable.local(Schema.Table("manager_hints"), AutomationProtocol.engine),
      OwnedTable.local(Schema.Table("manager_items"), AutomationProtocol.engine),
      OwnedTable.local(Schema.Table("plan_pools"), AutomationProtocol.engine),
      OwnedTable.local(Schema.Table("plan_quota_readings"), AutomationProtocol.engine),
      OwnedTable.local(Schema.Table("plan_quota_refreshes"), AutomationProtocol.engine),
      OwnedTable.carried(Schema.Table("goals"), Kind.Goal.entry),
      OwnedTable.carried(Schema.Table("goal_aliases"), Entry.Name("entities/goal-aliases.ndjson")),
      OwnedTable.local(
        Schema.Table("goal_focus"),
        OwnedTable.Reason("the autopilot's working set of goals on this instance, beside agent_autopilot's cap")
      ),
      OwnedTable.carried(Schema.Table("goal_links"), Kind.Goal.entry),
      OwnedTable.carried(Schema.Table("goal_schedules"), Kind.Goal.entry),
      OwnedTable.carried(Schema.Table("queue_items"), Kind.QueueItem.entry),
      OwnedTable.local(Schema.Table("model_cooldowns"), AutomationProtocol.engine)
    ),
    carried = Vector(
      Entry(
        Entry.Name("entities/goals.ndjson"),
        Some(Kind.Goal),
        Some(Schema.Table("goals")),
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(42)), Entry.Step(Entry.Stage.Rows, Entry.Rank(48))),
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
