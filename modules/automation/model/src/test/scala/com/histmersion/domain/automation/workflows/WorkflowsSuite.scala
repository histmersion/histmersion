package com.histmersion
package domain.automation.workflows

import domain.automation.agents.{AgentDefinition, AgentRole, AgentRoster, AgentTool, AnsweringTool, ToolName}
import domain.automation.managers.Manager
import domain.automation.subjects.{Approval, Goal, Subject}
import domain.automation.worklists.QueueItem
import domain.kernel.problem.Problems

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class WorkflowsSuite extends FunSuite:
  final private class Declared(
      val id: WorkflowDefinition.Id,
      val roles: Vector[AgentRole],
      val definitions: Vector[AgentDefinition[?]]
  ) extends WorkflowDefinition:
    def version: WorkflowDefinition.Version = WorkflowDefinition.Version(1)
    def target: WorkflowDefinition.Target = WorkflowDefinition.Target.Article
    def description: WorkflowDefinition.Description = WorkflowDefinition.Description("declared for the registry")

  private def kindOf(kind: ManagerKindDefinition.Kind, items: Vector[ManagerKindDefinition.Item]): ScriptedKind =
    ScriptedKind(
      kind,
      items.map(item => ScriptedKind.runless(item, ManagerKindDefinition.JobType.Wire.lift.rewrapped(item))),
      Vector.empty
    )

  final private class Objective(val objective: ObjectiveProgress.Objective) extends ObjectiveProgress:
    def linked: Either[Problems, Map[Goal.Slug, Vector[Subject]]] = Right(Map.empty)
    def finished(subjects: Set[Subject]): Either[Problems, Set[Subject]] = Right(Set.empty)
    def facts(goals: Set[Goal.Slug]): Either[Problems, Map[Goal.Slug, ObjectiveProgress.Facts]] = Right(Map.empty)
  final private class Effect(val subject: ApprovalEffect.Subject) extends ApprovalEffect
  final private class Chore(val name: Housework.Name) extends Housework:
    def cadence: Housework.Cadence = Housework.Cadence.EachTick
    def due(facts: Housework.Facts): Housework.Due = Housework.Due.Later
    def run(facts: Housework.Facts): Either[Problems, Housework.Done] =
      Right(Housework.Done.Written(Housework.Note("nothing")))

  private val review = Declared(
    WorkflowDefinition.Id("review-article"),
    Vector(AgentRole.Reviewer, AgentRole.ColdReader, AgentRole.Skeptic, AgentRole.Fixer),
    Vector(
      AgentDefinition.ArticleRulesReviewer,
      AgentDefinition.ArticleColdReader,
      AgentDefinition.ArticleSkeptic,
      AgentDefinition.ArticleFixer
    )
  )
  private val compile = Declared(
    WorkflowDefinition.Id("compile-article"),
    Vector(AgentRole.Extractor, AgentRole.Writer),
    Vector(AgentDefinition.CompileExtractor, AgentDefinition.CompileWriter)
  )

  private val contributions = Contributions(
    Vector(review, compile),
    AnsweringTool.contributed,
    Vector(
      AgentDefinition.ArticleRulesReviewer,
      AgentDefinition.ArticleColdReader,
      AgentDefinition.ArticleSkeptic,
      AgentDefinition.ArticleFixer,
      AgentDefinition.CompileExtractor,
      AgentDefinition.CompileWriter,
      AgentDefinition.Probe
    ),
    Vector(
      kindOf(ManagerKindDefinition.Kind("review"), Vector(ManagerKindDefinition.Item("article-review"))),
      kindOf(ManagerKindDefinition.Kind("seed"), Vector(ManagerKindDefinition.Item("article-compile")))
    ),
    Vector(Objective(ObjectiveProgress.Objective("articles"))),
    Vector(Effect(ApprovalEffect.Subject("ArticleFilter")))
  )

  private def changed(
      workflows: Vector[WorkflowDefinition] = contributions.workflows,
      tools: Vector[AgentTool.Contribution] = contributions.tools,
      definitions: Vector[AgentDefinition[?]] = contributions.definitions,
      managerKinds: Vector[ManagerKindDefinition] = contributions.managerKinds,
      objectives: Vector[ObjectiveProgress] = contributions.objectives,
      effects: Vector[ApprovalEffect] = contributions.effects,
      housework: Vector[Housework] = contributions.housework,
      flows: Vector[Flow] = contributions.flows,
      sites: Vector[Flow.Sited] = contributions.sites
  ): Contributions[{}] =
    Contributions(workflows, tools, definitions, managerKinds, objectives, effects, housework, flows, sites)

  private def refused(changed: Contributions[{}]): Vector[Workflows.Refused] =
    Workflows
      .of(changed)
      .left
      .toOption
      .map(_.toVector.collect { case r: Workflows.Refused => r })
      .getOrElse(Vector.empty)

  test("complete contributions register, in the order given"):
    val workflows = Workflows.of(contributions).toOption.get
    assertEquals(workflows.definitions.map(_.id), Vector(review.id, compile.id))
    assertEquals(workflows.definition(compile.id).map(_.id), Some(compile.id))
    assertEquals(workflows.agent(AgentDefinition.Probe.name).map(_.name), Some(AgentDefinition.Probe.name))

  test("the roster is every contributed tool, then every workflow role in order and the probe"):
    assertEquals(
      Workflows.of(contributions).map(_.roster),
      Right(
        AgentRoster(
          AnsweringTool.contributed.map(_.name),
          Vector(
            AgentRole.Reviewer,
            AgentRole.ColdReader,
            AgentRole.Skeptic,
            AgentRole.Fixer,
            AgentRole.Extractor,
            AgentRole.Writer,
            AgentRole.Probe
          )
        )
      )
    )

  test("a role's allowed tools are the union of its definitions' tools"):
    assertEquals(review.allowedTools(AgentRole.Reviewer), AgentDefinition.ArticleRulesReviewer.tools)
    assertEquals(review.allowedTools(AgentRole.ColdReader), Vector.empty)
    assertEquals(compile.allowedTools(AgentRole.Writer), Vector(ToolName("check_edits")))
    assertEquals(compile.allowedTools(AgentRole.Planner), Vector.empty)

  test("a workflow, tool or definition registered twice is refused, naming it"):
    val twice = changed(
      workflows = contributions.workflows :+ review,
      tools = contributions.tools ++ AnsweringTool.contributed.take(1),
      definitions = contributions.definitions :+ AgentDefinition.Probe
    )
    assertEquals(
      refused(twice),
      Vector(
        Workflows.Refused.WorkflowsTwice(Vector(review.id)),
        Workflows.Refused.ToolsTwice(Vector(ToolName("get_source"))),
        Workflows.Refused.DefinitionsTwice(Vector(AgentDefinition.Probe.name))
      )
    )

  test("a manager kind, item kind, objective or effect registered twice is refused"):
    val twice = changed(
      managerKinds = contributions.managerKinds :+
        kindOf(ManagerKindDefinition.Kind("review"), Vector(ManagerKindDefinition.Item("article-compile"))),
      objectives = contributions.objectives ++ contributions.objectives,
      effects = contributions.effects ++ contributions.effects
    )
    assertEquals(
      refused(twice),
      Vector(
        Workflows.Refused.KindsTwice(Vector(ManagerKindDefinition.Kind("review"))),
        Workflows.Refused.ItemsTwice(Vector(ManagerKindDefinition.Item("article-compile"))),
        Workflows.Refused.JobTypesTwice(Vector(ManagerKindDefinition.JobType.Wire("article-compile"))),
        Workflows.Refused.ObjectivesTwice(Vector(ObjectiveProgress.Objective("articles"))),
        Workflows.Refused.EffectsTwice(Vector(ApprovalEffect.Subject("ArticleFilter")))
      )
    )

  test("housework registered twice under one name is refused, naming it"):
    val chore = Chore(Housework.Name("backup"))
    val twice = changed(housework = Vector(chore, Chore(Housework.Name("lint")), chore))
    assertEquals(refused(twice), Vector(Workflows.Refused.HouseworkTwice(Vector(Housework.Name("backup")))))
    assertEquals(
      Workflows.of(changed(housework = Vector(chore))).map(_.housework.map(_.name)),
      Right(Vector(Housework.Name("backup")))
    )

  test("a definition naming a tool nobody contributes is refused, naming the tools"):
    val missing = changed(tools = AnsweringTool.contributed.filterNot(_.name == ToolName("check_edits")))
    assertEquals(
      refused(missing),
      Vector(
        Workflows.Refused.ToolsMissing(AgentDefinition.ArticleFixer.name, Vector(ToolName("check_edits"))),
        Workflows.Refused.ToolsMissing(AgentDefinition.CompileWriter.name, Vector(ToolName("check_edits")))
      )
    )

  test("a workflow's definition must be registered and take one of the workflow's roles"):
    val unregistered =
      changed(definitions = contributions.definitions.filterNot(_.name == AgentDefinition.CompileWriter.name))
    assertEquals(
      refused(unregistered),
      Vector(Workflows.Refused.DefinitionUnregistered(compile.id, AgentDefinition.CompileWriter.name))
    )
    val outside = Declared(WorkflowDefinition.Id("outside"), Vector(AgentRole.Writer), Vector(AgentDefinition.Probe))
    assertEquals(
      refused(changed(workflows = contributions.workflows :+ outside)),
      Vector(Workflows.Refused.DefinitionOutsideRoles(outside.id, AgentDefinition.Probe.name, AgentRole.Probe))
    )

  test("a definition whose role no workflow runs is refused, naming the roles there are"):
    val planner = changed(definitions = contributions.definitions :+ AgentDefinition.HintReader)
    val roles = Workflows.of(contributions).map(_.roster.roles).toOption.get
    assertEquals(
      refused(planner),
      Vector(Workflows.Refused.RoleUnused(AgentDefinition.HintReader.name, AgentRole.Planner, roles))
    )

  test("every refusal is reported at once"):
    val broken = changed(workflows = contributions.workflows :+ review, tools = Vector.empty)
    assertEquals(Workflows.of(broken).left.map(_.toVector.size), Left(6))

  test("only the engine mints a tool grant, and a grant opens only its own tools"):
    val forged = compileErrors(
      "AgentTool.Grant[AgentTool.GetSource](domain.automation.subjects.AgentRun.Step(domain.automation.subjects.AgentRun.Id(\"r\"), domain.automation.subjects.AgentRun.Step.Name(\"s\")))"
    )
    assert(forged.contains("Grant"), forged)
    val getSource = AnsweringTool[AgentTool.GetSource](AgentTool.Contribution.Answer("read"), Set.empty)
    val allowed = compileErrors(
      "def allowed(using AgentTool.Grant[AgentTool.All[(AgentTool.Search, AgentTool.GetSource)]]) = getSource.call(AgentTool.Contribution.Arguments(\"{}\"))"
    )
    assertEquals(allowed, "")
    assertEquals(getSource.name, ToolName("get_source"))
    val wrongRole = compileErrors(
      "def wrong(using AgentTool.Grant[AgentTool.All[(AgentTool.Search, AgentTool.Facets)]]) = getSource.call(AgentTool.Contribution.Arguments(\"{}\"))"
    )
    assert(wrongRole.contains("Grant"), wrongRole)
    val ungranted = compileErrors("getSource.call(AgentTool.Contribution.Arguments(\"{}\"))")
    assert(ungranted.contains("Grant"), ungranted)

  test("a tool grant is no write permission"):
    val write = compileErrors(
      "def write(using domain.kernel.grant.Granted.LibraryWrite): Unit = (); def tool(using AgentTool.Grant[AgentTool.GetSource]): Unit = write"
    )
    assert(write.contains("LibraryWrite"), write)

  test("an item's state key claimed by two kinds, a setting named twice and an unregistered pipeline are refused"):
    val key = Manager.Item.StateKey("history")
    val claiming = (kind: ManagerKindDefinition.Kind, item: ManagerKindDefinition.Item) =>
      ScriptedKind(
        kind,
        Vector(
          ScriptedKind
            .runless(item, ManagerKindDefinition.JobType.Wire.lift.rewrapped(item))
            .modify(_.state)
            .setTo(Vector(key, key))
        ),
        Vector.empty
      )
    val piped = ScriptedKind(
      ManagerKindDefinition.Kind("watch"),
      Vector(
        ScriptedKind
          .runless(ManagerKindDefinition.Item("currency-check"), ManagerKindDefinition.JobType.Wire("currency"))
          .modify(_.work)
          .setTo(ManagerKindDefinition.Work.Pipeline(WorkflowDefinition.Id("currency-check")))
      ),
      Vector(ManagerKindDefinition.SettingKey("sweeps"), ManagerKindDefinition.SettingKey("sweeps"))
    )
    assertEquals(
      refused(
        changed(managerKinds =
          Vector(
            claiming(ManagerKindDefinition.Kind("review"), ManagerKindDefinition.Item("article-review")),
            claiming(ManagerKindDefinition.Kind("seed"), ManagerKindDefinition.Item("article-compile")),
            piped
          )
        )
      ),
      Vector(
        Workflows.Refused.StateKeysTwice(Vector(key)),
        Workflows.Refused.SettingKeysTwice(
          ManagerKindDefinition.Kind("watch"),
          Vector(ManagerKindDefinition.SettingKey("sweeps"))
        ),
        Workflows.Refused.PipelineUnregistered(
          ManagerKindDefinition.Item("currency-check"),
          WorkflowDefinition.Id("currency-check")
        )
      )
    )
    assertEquals(
      refused(
        changed(managerKinds = Vector(claiming(ManagerKindDefinition.Kind("review"), ManagerKindDefinition.Item("a"))))
      ),
      Vector.empty
    )

  test("a flow names only registered item kinds, is declared once, and a site draws an end some flow names"):
    val review = Flow.End.Item(ManagerKindDefinition.Item("article-review"))
    val ghost = Flow.End.Item(ManagerKindDefinition.Item("ghost"))
    val publish = Flow.End.Decision(Approval.Kind("article-publish"))
    val valid = Flow(from = review, to = publish)
    val unknown = Flow(from = ghost, to = review)
    val tasks = Flow.End.List(QueueItem.List.Tasks)
    def flowing(flows: Vector[Flow], sites: Vector[Flow.Sited]): Contributions[{}] =
      changed(flows = flows, sites = sites)
    assertEquals(refused(flowing(Vector(valid), Vector(Flow.Sited(review, Flow.Building.Magnifier)))), Vector.empty)
    assertEquals(
      refused(
        flowing(
          Vector(valid, unknown, valid),
          Vector(Flow.Sited(review, Flow.Building.Magnifier), Flow.Sited(review, Flow.Building.Writer))
        )
      ),
      Vector(
        Workflows.Refused.FlowEndUnknown(unknown, ghost),
        Workflows.Refused.FlowsTwice(Vector(valid)),
        Workflows.Refused.SitesTwice(Vector(review))
      )
    )
    assertEquals(
      refused(flowing(Vector(valid), Vector(Flow.Sited(tasks, Flow.Building.Tray)))),
      Vector(Workflows.Refused.SiteUnused(tasks))
    )
