package com.histmersion
package web.research

import api.settings.instance.UiConfig
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.math.max

final case class ListPage[A] private (shown: Vector[A], remaining: Vector[A]):
  def more(size: ListPage.Size): ListPage[A] =
    val (next, rest) = ListPage.Size.split(remaining, size)
    ListPage(shown = shown ++ next, remaining = rest)

  @scala.annotation.tailrec
  final def revealing(matches: A => Boolean, size: ListPage.Size): ListPage[A] =
    if shown.exists(matches) || remaining.isEmpty then this else more(size).revealing(matches, size)

object ListPage:
  type Size = Size.T
  object Size extends Newtype[Int, Pure]:
    def configured(rows: UiConfig.Rows): Size = lift.carried[UiConfig.Rows, Pure](rows)
    def split[A](rows: Vector[A], size: Size): (Vector[A], Vector[A]) = rows.splitAt(unwrap(size))
    def keeping(shown: Int, size: Size): Size = carry(max(shown, unwrap(size)))

  def first[A](rows: Vector[A], size: Size): ListPage[A] =
    ListPage(shown = Vector.empty, remaining = rows).more(size)
