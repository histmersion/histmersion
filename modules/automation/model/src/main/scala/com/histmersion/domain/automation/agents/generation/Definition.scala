package com.histmersion
package domain.automation.agents.generation

import domain.automation.agents.{AgentDefinition, AgentRole, ToolName}
import domain.kernel.problem.{Outcome, Problem}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class Definition(
    name: AgentDefinition.Name,
    description: Definition.Description,
    role: AgentRole,
    skills: Vector[Skill.Name],
    include: Vector[Fragment.Name],
    tools: Vector[ToolName],
    web: Definition.Web,
    writes: Definition.Writes,
    maxTurns: Definition.MaxTurns,
    answer: Option[Definition.Answer],
    runtimes: Set[AgentRuntime],
    interactive: Option[Definition.Interactive],
    body: Definition.Body
):
  def fingerprint: Definition.Fingerprint =
    Definition.Fingerprint.of(
      Vector(
        AgentDefinition.Name.text(name),
        description.text,
        role.toString,
        Definition.listed(skills.map(_.text)),
        Definition.listed(include.map(_.text)),
        Definition.listed(tools.map(tool => tool.text.split('_').map(_.capitalize).mkString)),
        web.fingerprinted,
        writes.toString,
        maxTurns.count.toString,
        answer.fold("None")(written => s"Some(${written.text})"),
        runtimes.toString,
        interactive.fold("None")(chosen =>
          s"Some(InteractiveSpec(${chosen.model.text},${Definition.listed(chosen.tools.map(_.text))}))"
        ),
        body.text
      ).mkString("AgentDef(", ",", ")")
    )

  private[generation] def file: Definition.File = Definition.File.of(s"agents/${AgentDefinition.Name.text(name)}.md")

object Definition:
  private def listed(items: Vector[String]): String = items.mkString("List(", ", ", ")")

  type Description = Description.T
  object Description extends Newtype[String, Pure]:
    private[generation] def of(raw: String): Description = carry(raw)
    extension (description: Description) private[generation] def text: String = unwrap(description)

  type Body = Body.T
  object Body extends Newtype[String, Pure]:
    private[generation] def of(raw: String): Body = carry(raw)
    extension (body: Body) private[generation] def text: String = unwrap(body)

  type MaxTurns = MaxTurns.T
  object MaxTurns extends Newtype[Int, Pure]:
    private[generation] val default: MaxTurns = MaxTurns(6)
    private[generation] def of(raw: Int): MaxTurns = carry(raw)
    extension (turns: MaxTurns) private[generation] def count: Int = unwrap(turns)

  type Answer = Answer.T
  object Answer extends Newtype[String, Pure]:
    private[generation] def of(raw: String): Answer = carry(raw)
    extension (answer: Answer) private[generation] def text: String = unwrap(answer)

  type Fingerprint = Fingerprint.T
  object Fingerprint extends Newtype[String, Pure]:
    private[generation] def of(raw: String): Fingerprint = carry(raw)
    extension (fingerprint: Fingerprint) private[generation] def text: String = unwrap(fingerprint)

  type File = File.T
  object File extends Newtype[String, Pure]:
    private[generation] def of(raw: String): File = carry(raw)

  enum Web(private[generation] val name: String, private[generation] val fingerprinted: String) derives CanEqual:
    case None extends Web("none", "None")
    case Discover extends Web("discover", "Discover")
    case Search extends Web("search", "Search")
    case Fetch extends Web("fetch", "Fetch")

  object Web:
    private[generation] def named(name: String): Option[Web] = values.find(_.name == name)

  enum Writes(private[generation] val name: String) derives CanEqual:
    case None extends Writes("none")
    case Propose extends Writes("propose")
    case Direct extends Writes("direct")

  object Writes:
    private[generation] def named(name: String): Option[Writes] = values.find(_.name == name)

  final case class Interactive(model: Interactive.Model, tools: Vector[Interactive.Tool])

  object Interactive:
    type Model = Model.T
    object Model extends Newtype[String, Pure]:
      private[generation] def of(raw: String): Model = carry(raw)
      extension (model: Model) private[generation] def text: String = unwrap(model)

    type Tool = Tool.T
    object Tool extends Newtype[String, Pure]:
      private[generation] def of(raw: String): Tool = carry(raw)
      extension (tool: Tool) private[generation] def text: String = unwrap(tool)

  enum Flaw derives CanEqual:
    case NoHeader, HeaderUnclosed, HeaderNotMapping, HeaderUnparsable, NoName, NoDescription
    case NameNotFile(written: String)
    case RoleUnknown(written: Option[String])
    case NotList(field: String)
    case ToolsUnoffered(tools: Vector[String])
    case WebUnknown, WritesUnknown, TurnsNotPositive, InteractiveUnset
    case RuntimesUnknown(runtimes: Vector[String])
    case RoleUnused(role: AgentRole, roles: Vector[AgentRole])
    case AudienceUnknown(audience: String)
    case MarkerUnclosed(audience: String)
    case MarkerNested(audience: String, open: String)
    case MarkerUnopened(audience: String)
    case IncludeMissing(include: Fragment.Name)
    case SkillMissing(skill: Skill.Name)
    case ToolUnknown(tool: String)
    case SkillNotNamed
    case DescriptionLong
    case Unreadable

  final case class Refused(file: File, flaw: Flaw) extends Problem derives CanEqual:
    def outcome: Outcome = Outcome.Fault
