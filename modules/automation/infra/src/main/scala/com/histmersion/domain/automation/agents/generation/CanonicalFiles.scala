package com.histmersion
package domain.automation.agents.generation

import domain.automation.agents.{AgentDefinition, AgentRole, ToolName}
import domain.kernel.problem.{Problem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector
import util.storage.{Files, Key, Location}

import io.github.iltotore.iron.constraint.any.Pure

object CanonicalFiles:
  type Entry = Entry.T
  object Entry extends Newtype[String, Pure]:
    extension (entry: Entry) private[CanonicalFiles] def text: String = unwrap(entry)

  final case class Layout(definitions: Key, shared: Key, guide: Option[Key], skills: Key)

  object Layout:
    def checkout: Layout =
      Layout(
        definitions = Key("agents"),
        shared = Key("agents/_shared"),
        guide = Some(Key("docs/writing-guide.md")),
        skills = Key("skills")
      )
    def bundled: Layout = Layout(definitions = Key.Root, shared = Key("_shared"), guide = None, skills = Key("skills"))

  def bundle: Key = Key("agents")

  def bundled(offered: Vector[ToolName], roles: Vector[AgentRole]): Either[Problems, Canonical] =
    Files
      .bundled(Location.Install, CanonicalFiles.getClass.getClassLoader, bundle)
      .flatMap(resources => read(resources, Layout.bundled, offered, roles))

  def read(checkout: Files^, offered: Vector[ToolName], roles: Vector[AgentRole]): Either[Problems, Canonical] =
    read(checkout, Layout.checkout, offered, roles)

  def read(
      files: Files^,
      layout: Layout,
      offered: Vector[ToolName],
      roles: Vector[AgentRole]
  ): Either[Problems, Canonical] =
    val definitions = entries(files, layout.definitions)
      .filter((at, name) => name.endsWith(".md") && files.plain(at))
      .map((at, name) =>
        markdown(files, at).flatMap(text =>
          DefinitionFormat.definition(AgentDefinition.Name.written(name.stripSuffix(".md")), text, offered, roles)
        )
      )
    val shared = entries(files, layout.shared)
      .filter((_, name) => name.endsWith(".md"))
      .map((at, name) =>
        markdown(files, at)
          .map(text => Fragment(Fragment.Name.of(name.stripSuffix(".md")), Definition.Body.of(text.text)))
      )
    val guide = layout.guide.toVector.map(at =>
      markdown(files, at).map(text => Fragment(Fragment.Name.writingGuide, Definition.Body.of(text.text)))
    )
    val skills = entries(files, layout.skills)
      .filter((at, _) => files.plain(at / Key("SKILL.md")))
      .map((at, name) =>
        markdown(files, at / Key("SKILL.md")).flatMap(text => DefinitionFormat.skill(Skill.Name.of(name), text))
      )
    val refused: Vector[Problem] =
      definitions.flatMap(_.left.toOption) ++ (shared ++ guide).flatMap(_.left.toOption) ++
        skills.flatMap(_.left.toOption)
    NonEmptyVector.from(refused) match
      case Some(problems) => Left(problems)
      case None           =>
        Right(
          Canonical(
            definitions.collect { case Right(definition) => definition },
            (shared ++ guide).collect { case Right(fragment) => fragment },
            skills.collect { case Right(skill) => skill }
          )
        )

  private def entries(files: Files^, directory: Key): Vector[(Key, String)] =
    files.list(directory).toOption.toVector.flatten.map(found => found -> Entry.lift.carried(found.name).text)

  private def markdown(files: Files^, at: Key): Either[Definition.Refused, DefinitionFormat.Markdown] =
    files
      .read(at)
      .map(content => DefinitionFormat.Markdown.of(content.text))
      .left
      .map(_ => Definition.Refused(Definition.File.of(Entry.lift.carried(at).text), Definition.Flaw.Unreadable))
