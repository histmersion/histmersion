package com.histmersion.kernel

import java.util.Locale

final class Words private (asked: Vector[String]):
  def found[A](all: Vector[A])(texts: A -> Vector[Words.Text]): Vector[A] =
    if asked.isEmpty then all
    else all.filter(record => Words.within(asked, texts(record)))

  override def toString: String = asked.mkString("Words(", " ", ")")

object Words:
  opaque type Text = String

  given Ordering[Text] = Ordering.String

  def everything: Words = Words(Vector.empty)

  def of[Q](query: Q)(using lift: Newtype.Lift[Q, String, ?]): Words =
    Words(folded(lift.raw(query)).split("\\s+").toVector.filter(_.nonEmpty))

  def text[T](value: T)(using lift: Newtype.Lift[T, String, ?]): Text = folded(lift.raw(value))

  private def folded(raw: String): String = raw.toLowerCase(Locale.ROOT)

  private def within(asked: Vector[String], texts: Vector[Text]): Boolean =
    asked.forall(word => texts.exists(_.contains(word)))
