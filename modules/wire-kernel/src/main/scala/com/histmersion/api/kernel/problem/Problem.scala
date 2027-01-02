package com.histmersion
package api.kernel.problem

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.OmitEmpty.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Problem(group: Problem.Group, `case`: Problem.Case, text: Problem.Text, at: Vector[Problem.Pointer])
    derives KindlingsJsonValueCodec,
      KindlingsSchema:
  def said: Problem.Text = Problem.Text.located(text, at)

object Problem:
  def apply(group: Group, `case`: Case, text: Text): Problem = Problem(group, `case`, text, Vector.empty)

  type Group = Group.T
  object Group extends Newtype[String, Pure]

  type Case = Case.T
  object Case extends Newtype[String, Pure]

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[Problem] def located(text: Text, at: Vector[Pointer]): Text =
      if at.isEmpty then text
      else carry(at.map(pointer => unwrap(lift.carried(pointer))).mkString(s"${unwrap(text)} (at ", ", ", ")"))

  type Pointer = Pointer.T
  object Pointer extends Newtype[String, Pure]
