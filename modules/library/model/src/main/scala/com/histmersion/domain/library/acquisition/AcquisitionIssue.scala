package com.histmersion
package domain.library.acquisition

import domain.kernel.problem.Problem
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class AcquisitionIssue(
    group: AcquisitionIssue.Group,
    kind: AcquisitionIssue.Kind,
    text: AcquisitionIssue.Text,
    data: AcquisitionIssue.Value
) derives CanEqual

object AcquisitionIssue:
  def of(problem: Problem): AcquisitionIssue =
    AcquisitionIssue(Group("acquisition"), Kind("Failed"), Text.decoded(problem.toString), Value.Empty)
  type Group = Group.T
  object Group extends Newtype[String, Pure]
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]
  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[library] def decoded(text: String): Text = carry(text)
  type Key = Key.T
  object Key extends Newtype[String, Pure]:
    private[library] def decoded(key: String): Key = carry(key)
  type Number = Number.T
  object Number extends Newtype[String, Pure]:
    private[library] def decoded(number: String): Number = carry(number)

  enum Value derives CanEqual:
    case Empty
    case True
    case False
    case Text(value: AcquisitionIssue.Text)
    case Number(value: AcquisitionIssue.Number)
    case Fields(values: Vector[(Key, Value)])
    case Items(values: Vector[Value])
