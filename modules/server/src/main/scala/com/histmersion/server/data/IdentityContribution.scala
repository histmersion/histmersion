package com.histmersion
package server.data

import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.exchange.{Bundle, Carried, Entry}
import util.data.registry.Contribution
import util.identity.{IdentityExchange, Record}
import util.identity.stored.TombstoneLine
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import io.github.iltotore.iron.constraint.any.Pure

final class IdentityContribution(service: IdentityExchange) extends Carried:
  def owner: Contribution.Owner = IdentityProtocol.contribution.owner
  def entries: Vector[Entry] = IdentityProtocol.contribution.carried
  private def entry: Entry.Name = Entry.Name("entities/tombstones.ndjson")

  def metadata(scope: Bundle.Scope): Either[Problems, Carried.Metadata] =
    service
      .snapshot(scope.since.map(Record.Time.lift.carried(_)))
      .map(state =>
        Carried.Metadata(state.tombstones.map(value => Bundle.Time.lift.carried(value.deleted)).maxOption, None)
      )

  def page(
      name: Entry.Name,
      scope: Bundle.Scope,
      after: Option[Bundle.Cursor],
      size: Bundle.PageSize
  ): Either[Problems, Bundle.Page] =
    if name != entry then Left(NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(name)))
    else
      service.snapshot(scope.since.map(Record.Time.lift.carried(_))).map { state =>
        val rows = state.tombstones
          .map { value =>
            Bundle.Row(
              IdentityContribution.Text.cursor(value.record.toString),
              IdentityContribution.Text.payload(writeToString(TombstoneLine.of(value))),
              Vector.empty
            )
          }
          .filter(row => after.forall(Bundle.Cursor.codepoint.lt(_, row.cursor)))
        val selected = Bundle.PageSize.first(size, rows)
        Bundle.Page(
          selected,
          selected.lastOption.map(_.cursor).filter(_ => selected.size == IdentityContribution.Size.raw(size))
        )
      }

  def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.References] =
    if entry.name != this.entry then Left(NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(entry.name)))
    else
      try
        val _ = readFromString[TombstoneLine](IdentityContribution.Text.raw(payload))
        Right(Bundle.References(None, Vector.empty, Vector.empty))
      catch case _: JsonReaderException => Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line)))

  def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, Option[A]] =
    val _ = (blob, work)
    Right(None)

object IdentityContribution:
  private object Text extends Newtype[String, Pure]:
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
    def payload(value: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(value))
    def cursor(value: String): Bundle.Cursor = Bundle.Cursor.lift.carried(carry(value))
  private object Size extends Newtype[Int, Pure]:
    def raw(value: Bundle.PageSize): Int = unwrap(lift.carried(value))
