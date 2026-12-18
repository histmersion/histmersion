package com.histmersion
package domain.automation.agents.generation

import domain.automation.agents.{AgentDefinition, AgentRole, ToolName}
import domain.kernel.problem.{Problem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector
import util.storage.{Files, Key}

import io.github.iltotore.iron.constraint.any.Pure

object CanonicalFiles:
  type Entry = Entry.T
  object Entry extends Newtype[String, Pure]:
    extension (entry: Entry) private[CanonicalFiles] def text: String = unwrap(entry)

  def read(checkout: Files^, offered: Vector[ToolName], roles: Vector[AgentRole]): Either[Problems, Canonical] =
    val definitions = entries(checkout, Key("agents"))
      .filter((at, name) => name.endsWith(".md") && checkout.plain(at))
      .map((at, name) =>
        markdown(checkout, at).flatMap(text =>
          DefinitionFormat.definition(AgentDefinition.Name.written(name.stripSuffix(".md")), text, offered, roles)
        )
      )
    val shared = entries(checkout, Key("agents/_shared"))
      .filter((_, name) => name.endsWith(".md"))
      .map((at, name) =>
        markdown(checkout, at)
          .map(text => Fragment(Fragment.Name.of(name.stripSuffix(".md")), Definition.Body.of(text.text)))
      )
    val guide = markdown(checkout, Key("docs/writing-guide.md")).map(text =>
      Fragment(Fragment.Name.writingGuide, Definition.Body.of(text.text))
    )
    val skills = entries(checkout, Key("skills"))
      .filter((at, _) => checkout.plain(at / Key("SKILL.md")))
      .map((at, name) =>
        markdown(checkout, at / Key("SKILL.md")).flatMap(text => DefinitionFormat.skill(Skill.Name.of(name), text))
      )
    val refused: Vector[Problem] =
      definitions.flatMap(_.left.toOption) ++ (shared :+ guide).flatMap(_.left.toOption) ++
        skills.flatMap(_.left.toOption)
    NonEmptyVector.from(refused) match
      case Some(problems) => Left(problems)
      case None           =>
        Right(
          Canonical(
            definitions.collect { case Right(definition) => definition },
            (shared :+ guide).collect { case Right(fragment) => fragment },
            skills.collect { case Right(skill) => skill }
          )
        )

  private def entries(checkout: Files^, directory: Key): Vector[(Key, String)] =
    checkout.list(directory).toOption.toVector.flatten.map(found => found -> Entry.lift.carried(found.name).text)

  private def markdown(checkout: Files^, at: Key): Either[Definition.Refused, DefinitionFormat.Markdown] =
    checkout
      .read(at)
      .map(content => DefinitionFormat.Markdown.of(content.text))
      .left
      .map(_ => Definition.Refused(Definition.File.of(Entry.lift.carried(at).text), Definition.Flaw.Unreadable))
