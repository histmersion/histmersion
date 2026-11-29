package com.histmersion
package web

import com.raquo.laminar.api.L.*
import com.histmersion.api.VocabularyCodecs.given
import org.scalajs.dom
import org.scalajs.dom.window

import scala.scalajs.js
import io.github.iltotore.iron.constraint.any.Pure

final class Field[A](
    val key: Field.Key,
    val hashKey: Field.HashKey,
    initial: A,
    val persist: Persist,
    val role: Role,
    val label: Option[Field.Label] = None,
    val chip: Field.Chip = Field.Chip.Chip
)(using val codec: FieldCodec[A]):
  private val v = Var(initial)
  private var dflt: A = initial

  def default: A = dflt
  def now(): A = v.now()
  def signal: StrictSignal[A] = v.signal

  def set(a: A): Unit = v.set(a)
  def update(f: A => A): Unit = v.update(f)
  def clear(): Unit = v.set(dflt)
  def :=(a: A): UiState.Assign = UiState.Assign(() => v.set(a))

  private[web] def withDefault(a: A): Unit = { dflt = a; v.set(a) }
  private[web] def encoded: List[Field.Token] = codec.encode(now())
  private[web] def load(vs: List[Field.Token]): Unit = v.set(codec.decode(vs).getOrElse(dflt))

  private[web] def add(vs: List[Field.Token]): Unit =
    if codec.multi then load((encoded ++ vs).distinct) else load(vs)

  private[web] def remove(value: Field.Token): Unit = load(encoded.filterNot(_ == value))

object Field:
  export FieldCodec.Token
  type Key = Key.T
  object Key extends Newtype[String, Pure]
  type HashKey = HashKey.T
  object HashKey extends Newtype[String, Pure]
  type Label = Label.T
  object Label extends Newtype[String, Pure]
  enum Chip derives CanEqual:
    case Chip, Plain
  object Chip:
    extension (chip: Chip) def chip: Boolean = chip == Chip
