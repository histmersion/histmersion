package com.histmersion
package domain.automation.agents.generation

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class Skill(name: Skill.Name, header: Vector[Skill.Header], body: Definition.Body):
  private[generation] def description: String =
    header
      .map(_.text)
      .find(_.startsWith("description:"))
      .fold("")(_.stripPrefix("description:").trim)

  private[generation] def headerText: String = header.map(_.text).mkString("\n")

  private[generation] def file: Definition.File = Definition.File.of(s"skills/${name.text}/SKILL.md")

object Skill:
  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    private[generation] def of(raw: String): Name = carry(raw)
    extension (name: Name) private[generation] def text: String = unwrap(name)

  type Header = Header.T
  object Header extends Newtype[String, Pure]:
    private[generation] def of(raw: String): Header = carry(raw)
    extension (header: Header) private[generation] def text: String = unwrap(header)
