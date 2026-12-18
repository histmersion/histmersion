package com.histmersion
package domain.automation.workflows

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

trait ManagerKindDefinition:
  def kind: ManagerKindDefinition.Kind
  def items: Vector[ManagerKindDefinition.Item]
  def cron: Option[ManagerKindDefinition.Cron]

object ManagerKindDefinition:
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]

  type Item = Item.T
  object Item extends Newtype[String, Pure]

  type Cron = Cron.T
  object Cron extends Newtype[String, Pure]
