package com.histmersion
package domain.personal.data

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.personal.PersonalExchange
import util.data.exchange.{Bundle, Entry, ImportBindings, MergePlanner}
import util.data.registry.Contribution
import util.nonempty.NonEmptyVector

object PersonalImports:
  final private case class Batch(writes: PersonalExchange.Rows) extends ImportBindings.Batch:
    def owner: Contribution.Owner = PersonalProtocol.contribution.owner
    def entries: Vector[Entry] = PersonalProtocol.contribution.carried
    def originals: Vector[ImportBindings.Original] = Vector.empty
    def blobs: Set[Bundle.Digest] = Set.empty

  final class Preparation(reader: PersonalCarried.Reader, exchange: PersonalExchange)
      extends ImportBindings.Preparation:
    def prepare(
        plan: MergePlanner.Result,
        creator: Creator,
        blobs: ImportBindings.Blobs^
    ): Either[Problems, ImportBindings.Batch] =
      val _ = (creator, blobs)
      for
        offered <- PersonalCarried.offered(plan.preview)
        held <- reader.snapshot(PersonalCarried.held(exchange, Bundle.Scope(None)))
      yield Batch(PersonalExchange.merged(held = held, offered = offered))

  final class Writer(exchange: PersonalExchange) extends ImportBindings.Writer:
    def owner: Contribution.Owner = PersonalProtocol.contribution.owner
    def write(
        batch: ImportBindings.Batch,
        dispatch: ImportBindings.Dispatch,
        creator: Creator,
        blobs: ImportBindings.Blobs^
    )(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] =
      val _ = (creator, blobs)
      batch match
        case prepared: Batch =>
          if dispatch.entry == PersonalProtocol.notes then
            prepared.writes.notes.foldLeft[Either[Problems, Unit]](Right(()))((done, value) =>
              done.flatMap(_ => exchange.note(value))
            )
          else if dispatch.entry == PersonalProtocol.bookmarks then
            prepared.writes.bookmarks.foldLeft[Either[Problems, Unit]](Right(()))((done, value) =>
              done.flatMap(_ => exchange.bookmark(value))
            )
          else if dispatch.entry == PersonalProtocol.marks then
            prepared.writes.marks.foldLeft[Either[Problems, Unit]](Right(()))((done, value) =>
              done.flatMap(_ => exchange.mark(value))
            )
          else Right(())
        case _ => Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))
