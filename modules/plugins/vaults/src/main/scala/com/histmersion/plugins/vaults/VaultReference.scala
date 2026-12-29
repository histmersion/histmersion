package com.histmersion
package plugins.vaults

import plugin.api.{Plugin, Processes, SecretVault}

import java.util.Locale

import scala.language.experimental.captureChecking

final case class VaultReference(item: VaultReference.Item, field: VaultReference.Field)

object VaultReference:
  type Item = Item.T
  object Item extends Plugin.Value[String]

  type Field = Field.T
  object Field extends Plugin.Value[String]

  def parsed(reference: SecretVault.Reference, field: Field): Either[Plugin.Failure, VaultReference] =
    val text = reference.plain
    val (item, named) = text.lastIndexOf('#') match
      case -1    => (text.trim, field.plain)
      case index => (text.take(index).trim, Option(text.drop(index + 1).trim).filter(_.nonEmpty).getOrElse(field.plain))
    Either.cond(
      plain(item) && plain(named),
      VaultReference(Item.of(item), Field.of(named)),
      Plugin.Failure.Invalid(Plugin.Failure.Field("reference"))
    )

  def plain(text: String): Boolean = text.nonEmpty && !text.startsWith("-") && !text.exists(_.isControl)

  def argument(text: String): Processes.Argument = Processes.Argument.of(text)

  def line(text: String): Processes.Part = Processes.Part.Text(Processes.Part.Value.of(text))

  def answered(launched: Processes.Launched): Option[SecretVault.Revealed] =
    Option(launched.lines.map(_.plain).mkString("\n").stripSuffix("\r"))
      .filter(_ => launched.exit.plain == 0)
      .filter(_.nonEmpty)
      .map(SecretVault.Revealed.of)

  def said(launched: Processes.Launched): String = launched.diagnostics.plain.toLowerCase(Locale.ROOT)
