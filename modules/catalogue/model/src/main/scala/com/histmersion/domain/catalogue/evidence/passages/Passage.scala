package com.histmersion
package domain.catalogue.evidence.passages

import domain.catalogue.events.Event
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class Passage(offset: Passage.Offset, text: Passage.Text, matches: Vector[Passage.Match])

object Passage:
  type Offset = Offset.T
  object Offset extends Newtype[Int, Pure]:
    private[catalogue] def at(raw: Int): Offset = carry(raw)
    private[catalogue] def rawOf(value: Offset): Int = unwrap(value)

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[catalogue] def of(raw: String): Text = carry(raw)
    private[catalogue] def rawOf(value: Text): String = unwrap(value)

  final case class Match(start: Match.Start, end: Match.End)

  object Match:
    type Start = Start.T
    object Start extends Newtype[Int, Pure]:
      private[catalogue] def at(raw: Int): Start = carry(raw)
      private[catalogue] def rawOf(value: Start): Int = unwrap(value)

    type End = End.T
    object End extends Newtype[Int, Pure]:
      private[catalogue] def at(raw: Int): End = carry(raw)
      private[catalogue] def rawOf(value: End): Int = unwrap(value)

  trait Source:
    def canonical(citekey: Event.Citekey)(using ReadTx): Either[Problems, Option[Event.Citekey]]
    def naming(name: Source.Name, limit: Source.Limit)(using ReadTx): Either[Problems, Vector[Event.Citekey]]
    def find(citekey: Event.Citekey, search: Source.Search)(using ReadTx): Either[Problems, Vector[Passage]]

  object Source:
    type Name = Name.T
    object Name extends Newtype[String, Pure]:
      private[catalogue] def of(raw: String): Name = carry(raw)
      private[catalogue] def rawOf(value: Name): String = unwrap(value)

    type Limit = Limit.T
    object Limit extends Newtype[Int, Pure]:
      private[catalogue] def of(raw: Int): Limit = carry(raw)
      private[catalogue] def rawOf(value: Limit): Int = unwrap(value)

    final case class Search(
        query: Search.Query,
        regex: Search.Regex,
        limit: Limit,
        context: Search.Context,
        maxMatches: Search.MaxMatches,
        timeoutMs: Search.TimeoutMs
    )

    object Search:
      type Query = Query.T
      object Query extends Newtype[String, Pure]:
        private[catalogue] def of(raw: String): Query = carry(raw)
        private[catalogue] def rawOf(value: Query): String = unwrap(value)

      enum Regex derives CanEqual:
        case Pattern, Literal

      type Context = Context.T
      object Context extends Newtype[Int, Pure]:
        private[catalogue] def of(raw: Int): Context = carry(raw)
        private[catalogue] def rawOf(value: Context): Int = unwrap(value)

      type MaxMatches = MaxMatches.T
      object MaxMatches extends Newtype[Int, Pure]:
        private[catalogue] def of(raw: Int): MaxMatches = carry(raw)
        private[catalogue] def rawOf(value: MaxMatches): Int = unwrap(value)

      type TimeoutMs = TimeoutMs.T
      object TimeoutMs extends Newtype[Long, Pure]:
        private[catalogue] def of(raw: Long): TimeoutMs = carry(raw)
        private[catalogue] def rawOf(value: TimeoutMs): Long = unwrap(value)

    def none: Source = new Source:
      def canonical(citekey: Event.Citekey)(using ReadTx): Either[Problems, Option[Event.Citekey]] =
        Right(Some(citekey))
      def naming(name: Name, limit: Limit)(using ReadTx): Either[Problems, Vector[Event.Citekey]] =
        Right(Vector.empty)
      def find(citekey: Event.Citekey, search: Search)(using ReadTx): Either[Problems, Vector[Passage]] =
        Right(Vector.empty)
