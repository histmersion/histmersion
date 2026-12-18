package com.histmersion
package domain.automation.agents.generation

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class Fragment(name: Fragment.Name, body: Definition.Body):
  private[generation] def file: Definition.File = Definition.File.of(s"agents/_shared/${name.text}.md")

object Fragment:
  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    val writingGuide: Name = Name("writing-guide")
    val writingRules: Name = Name("writing-rules")
    val codexBase: Name = Name("codex-base-instructions")
    private[generation] def of(raw: String): Name = carry(raw)
    extension (name: Name) private[generation] def text: String = unwrap(name)
