package com.histmersion
package domain.automation.data

import domain.automation.goals.GoalService
import domain.automation.stored.{GoalLine, QueueLine}
import domain.automation.subjects.{Goal, Subject}
import domain.automation.worklists.QueueService
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.exchange.{Bundle, Carried, Entry, Kind}
import util.data.registry.Contribution
import util.database.SharedTransactor
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import io.github.iltotore.iron.constraint.any.Pure

final class AutomationExchange(
    goals: GoalService,
    queue: QueueService,
    references: AutomationReferences,
    shared: SharedTransactor
) extends Carried:
  def owner: Contribution.Owner = AutomationProtocol.contribution.owner
  def entries: Vector[Entry] = AutomationProtocol.contribution.carried
  private def aliases: Entry.Name = Entry.Name("entities/goal-aliases.ndjson")

  private def rows(entry: Entry.Name, scope: Bundle.Scope): Either[Problems, Vector[(Bundle.Time, Bundle.Row)]] =
    shared.readOnly {
      if entry == Kind.Goal.entry then
        goals.snapshot.flatMap { state =>
          traverse(state.goals.filter(value => Bundle.Time.newer(value, value.mark.updated, scope.since).nonEmpty)) {
            value =>
              traverse(value.links)(link =>
                references
                  .uid(link.kind, link.ref)
                  .map(uid =>
                    GoalLine.Link(
                      link.kind.wire,
                      if link.kind == Goal.Link.Kind.QueueItem then
                        uid.fold(link.ref)(value => Text.subject(value.toString))
                      else link.ref,
                      uid,
                      link.note,
                      link.createdAt
                    )
                  )
              ).map(links =>
                value.mark.updated -> row(
                  Text.cursor(value.mark.uid.toString),
                  Text.payload(writeToString(GoalLine.of(value, links)))
                )
              )
          }
        }
      else if entry == Kind.QueueItem.entry then
        queue.snapshot.map(
          _.filter(value => Bundle.Time.newer(value, value.mark.updated, scope.since).nonEmpty).map(value =>
            value.mark.updated -> row(
              Text.cursor(value.mark.uid.toString),
              Text.payload(writeToString(QueueLine.of(value)))
            )
          )
        )
      else if entry == aliases then
        goals.snapshot.map(
          _.aliases
            .filter(value => Bundle.Time.newer(value, value.createdAt, scope.since).nonEmpty)
            .map(value =>
              value.createdAt -> row(
                Bundle.Cursor.lift.carried(value.alias),
                Text.payload(writeToString(GoalLine.alias(value)))
              )
            )
        )
      else Left(NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(entry)))
    }

  def metadata(scope: Bundle.Scope): Either[Problems, Carried.Metadata] =
    traverse(entries)(entry => rows(entry.name, scope)).map(values =>
      Carried.Metadata(values.flatten.map(_._1).maxOption, None)
    )

  def page(
      entry: Entry.Name,
      scope: Bundle.Scope,
      after: Option[Bundle.Cursor],
      size: Bundle.PageSize
  ): Either[Problems, Bundle.Page] =
    rows(entry, scope).map { found =>
      val selected = Bundle.PageSize.first(
        size,
        found.map(_._2).filter(row => after.forall(Bundle.Cursor.codepoint.lt(_, row.cursor)))
      )
      Bundle.Page(selected, selected.lastOption.map(_.cursor).filter(_ => selected.size == Size.raw(size)))
    }

  def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.References] =
    try
      if entry.name == Kind.Goal.entry then
        val value = readFromString[GoalLine](Text.raw(payload))
        value
          .model(line)
          .map(_ =>
            Bundle.References(
              Some(Bundle.Uid.lift.carried(value.uid)),
              (value.parentUid.toVector ++ value.links.toVector.flatten.flatMap(_.refUid))
                .map(Bundle.Uid.lift.carried(_)),
              Vector.empty
            )
          )
      else if entry.name == Kind.QueueItem.entry then
        val value = readFromString[QueueLine](Text.raw(payload))
        value.model
          .toRight(NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line)))
          .map(_ => Bundle.References(Some(Bundle.Uid.lift.carried(value.uid)), Vector.empty, Vector.empty))
      else if entry.name == aliases then
        val value = readFromString[GoalLine.Alias](Text.raw(payload))
        Right(Bundle.References(None, Vector(Bundle.Uid.lift.carried(value.goalUid)), Vector.empty))
      else Left(NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(entry.name)))
    catch case _: JsonReaderException => Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line)))

  def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, Option[A]] =
    val _ = (blob, work)
    Right(None)

  private def row(cursor: Bundle.Cursor, payload: Bundle.Payload): Bundle.Row =
    Bundle.Row(cursor, payload, Vector.empty)
  private def traverse[A, B](values: Vector[A])(read: A => Either[Problems, B]): Either[Problems, Vector[B]] =
    val found = values.map(read)
    NonEmptyVector.from(found.flatMap(_.left.toOption.toVector.flatMap(_.toVector))).toLeft(found.flatMap(_.toOption))
  private object Text extends Newtype[String, Pure]:
    def subject(value: String): Subject = Subject.lift.carried(carry(value))
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
    def payload(value: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(value))
    def cursor(value: String): Bundle.Cursor = Bundle.Cursor.lift.carried(carry(value))
  private object Size extends Newtype[Int, Pure]:
    def raw(value: Bundle.PageSize): Int = unwrap(lift.carried(value))
