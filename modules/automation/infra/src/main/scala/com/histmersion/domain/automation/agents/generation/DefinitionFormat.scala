package com.histmersion
package domain.automation.agents.generation

import domain.automation.agents.{AgentDefinition, AgentRole, ToolName}
import kernel.Newtype
import kernel.boundary.yaml.{Document, Yaml}

import io.github.iltotore.iron.constraint.any.Pure

object DefinitionFormat:
  type Markdown = Markdown.T
  object Markdown extends Newtype[String, Pure]:
    def of(raw: String): Markdown = carry(raw)
    extension (markdown: Markdown) private[generation] def text: String = unwrap(markdown)

  type Front = Front.T
  object Front extends Newtype[String, Pure]:
    private[generation] def of(raw: String): Front = carry(raw)

  def definition(
      name: AgentDefinition.Name,
      markdown: Markdown,
      offered: Vector[ToolName],
      roles: Vector[AgentRole]
  ): Either[Definition.Refused, Definition] =
    val file = Definition.File.of(s"agents/${AgentDefinition.Name.text(name)}.md")
    val parsed = for
      (front, body) <- split(markdown)
      document <- read(front)
      written <- fields(name, document, body, offered)
      _ <- Either.cond(roles.contains(written.role), (), Definition.Flaw.RoleUnused(written.role, roles))
    yield written
    parsed.left.map(Definition.Refused(file, _))

  def skill(name: Skill.Name, markdown: Markdown): Either[Definition.Refused, Skill] =
    val parsed = for
      (front, body) <- split(markdown)
      document <- read(front)
      _ <- Either.cond(text(document, "name").contains(name.text), (), Definition.Flaw.SkillNotNamed)
    yield Skill(name, front.split('\n').toVector.map(Skill.Header.of), Definition.Body.of(body))
    parsed.left.map(Definition.Refused(Definition.File.of(s"skills/${name.text}/SKILL.md"), _))

  private def split(markdown: Markdown): Either[Definition.Flaw, (String, String)] =
    val written = markdown.text.replace("\r\n", "\n")
    if !written.startsWith("---\n") then Left(Definition.Flaw.NoHeader)
    else
      written.indexOf("\n---\n", 3) match
        case -1  => Left(Definition.Flaw.HeaderUnclosed)
        case end => Right((written.substring(4, end), written.substring(end + 5)))

  private def read(front: String): Either[Definition.Flaw, Document] =
    Document.read(Front.of(front)).left.map {
      case Document.Refused.Syntax  => Definition.Flaw.HeaderUnparsable
      case Document.Refused.Mapping => Definition.Flaw.HeaderNotMapping
    }

  private def key(name: String): Yaml.Key = Yaml.Key.lift.carried(Front.of(name))

  private def text(document: Document, name: String): Option[String] =
    document.get[String](key(name)).map(_.trim).filter(_.nonEmpty)

  private def strings(document: Document, name: String): Either[Definition.Flaw, Vector[String]] =
    if !document.present(key(name)) then Right(Vector.empty)
    else
      document.get[Vector[String]](key(name)) match
        case Some(items) => Right(items)
        case None        =>
          document.get[String](key(name)) match
            case Some(blank) if blank.trim.isEmpty => Right(Vector.empty)
            case _                                 => Left(Definition.Flaw.NotList(name))

  private def nested(document: Document, parent: String, name: String): Either[Definition.Flaw, Vector[String]] =
    strings(document, name).left.map(_ => Definition.Flaw.NotList(s"$parent.$name"))

  private def fields(
      name: AgentDefinition.Name,
      document: Document,
      body: String,
      offered: Vector[ToolName]
  ): Either[Definition.Flaw, Definition] =
    val tools = document.mapping(key("tools"))
    val interactive = document.mapping(key("interactive")) match
      case None          => Right(None)
      case Some(written) =>
        nested(written, parent = "interactive", name = "tools").map(chosen =>
          Some(
            Definition.Interactive(
              Definition.Interactive.Model.of(written.get[String](key("model")).mkString),
              chosen.map(Definition.Interactive.Tool.of)
            )
          )
        )
    for
      named <- text(document, "name").toRight(Definition.Flaw.NoName)
      _ <- Either.cond(named == AgentDefinition.Name.text(name), (), Definition.Flaw.NameNotFile(named))
      description <- text(document, "description").toRight(Definition.Flaw.NoDescription)
      role <- text(document, "model-role")
        .flatMap(written => AgentRole.named(AgentRole.Name.written(written)))
        .toRight(Definition.Flaw.RoleUnknown(text(document, "model-role")))
      skills <- strings(document, "skills")
      include <- strings(document, "include")
      histmersion <- tools.fold(Right(Vector.empty))(nested(_, parent = "tools", name = "histmersion"))
      granted <- histmersion.partitionMap(tool => offered.find(_.text == tool).toRight(tool)) match
        case (Vector(), found) => Right(found)
        case (unoffered, _)    => Left(Definition.Flaw.ToolsUnoffered(unoffered))
      web <- Definition.Web
        .named(tools.flatMap(_.get[String](key("web"))).getOrElse(Definition.Web.None.name))
        .toRight(Definition.Flaw.WebUnknown)
      writes <- Definition.Writes
        .named(text(document, "writes").getOrElse(Definition.Writes.None.name))
        .toRight(Definition.Flaw.WritesUnknown)
      turns <- text(document, "max-turns")
        .fold(Right(Definition.MaxTurns.default))(written =>
          written.toIntOption.filter(_ > 0).map(Definition.MaxTurns.of).toRight(Definition.Flaw.TurnsNotPositive)
        )
      runtimes <- strings(document, "runtimes").flatMap(runtimes)
      chosen <- interactive
      _ <- Either.cond(
        !runtimes.contains(AgentRuntime.Interactive) || chosen.isDefined,
        (),
        Definition.Flaw.InteractiveUnset
      )
    yield Definition(
      name,
      Definition.Description.of(description),
      role,
      skills.map(Skill.Name.of),
      include.map(Fragment.Name.of),
      granted,
      web,
      writes,
      turns,
      text(document, "answer").map(Definition.Answer.of),
      runtimes,
      chosen,
      Definition.Body.of(body)
    )

  private def runtimes(written: Vector[String]): Either[Definition.Flaw, Set[AgentRuntime]] =
    written.partitionMap(runtime => AgentRuntime.named(runtime).toRight(runtime)) match
      case (Vector(), Vector()) => Right(AgentRuntime.values.toSet - AgentRuntime.Interactive)
      case (Vector(), found)    => Right(found.toSet)
      case (unknown, _)         => Left(Definition.Flaw.RuntimesUnknown(unknown))
