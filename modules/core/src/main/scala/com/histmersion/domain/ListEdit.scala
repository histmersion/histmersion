package com.histmersion
package domain

final case class ListEdit[A](add: List[A] = Nil, remove: List[A] = Nil, replace: Option[List[A]] = None)
    derives CanEqual:
  def applyTo(current: List[A]): List[A] =
    val removed = remove.toSet
    (replace.getOrElse(current).filterNot(removed) ++ add.filterNot(removed)).distinct
