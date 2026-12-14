package com.histmersion
package domain.personal

import domain.kernel.problem.Problems
import kernel.Words
import util.identity.{Referable, Referables, Reference}

final case class Listed[A](record: A, shown: Listed.Shown)

object Listed:
  final case class Shown(target: Target, title: Option[Target.Label], state: Referable.State)

  object Shown:
    extension (shown: Shown)
      def texts: Vector[Words.Text] =
        shown.title.map(Words.text(_)).toVector ++ Target.item(shown.target).map(item => Words.text(item.key))

    def of(target: Target, stored: Option[Target.Label], described: Map[Reference, Referable.Described]): Shown =
      target match
        case Target.Item(kind, key, uid) =>
          described.get(Reference(kind, key, uid)) match
            case None => Shown(target = target, title = stored, state = Referable.State.Live)
            case Some(Referable.Described(now, title, state)) =>
              Shown(target = Target.Item(kind, now, uid), title = title.orElse(stored), state = state)
        case Target.Point(_, _, _) | Target.View(_, _, _, _) | Target.Span(_) =>
          Shown(target = target, title = stored, state = Referable.State.Live)

  def of[A](
      referables: Referables,
      records: Vector[A]
  )(target: A -> Target, stored: A -> Option[Target.Label]): Either[Problems, Vector[Listed[A]]] =
    val references: Set[Reference] = records.flatMap(record => Target.item(target(record)).map(_.reference)).toSet
    referables
      .describe(references)
      .map(described => records.map(record => Listed(record, Shown.of(target(record), stored(record), described))))

  def one[A](referables: Referables, record: A)(
      target: A -> Target,
      stored: A -> Option[Target.Label]
  ): Either[Problems, Listed[A]] =
    val selected = target(record)
    referables
      .describe(Target.item(selected).map(_.reference).toSet)
      .map(described => Listed(record, Shown.of(selected, stored(record), described)))
