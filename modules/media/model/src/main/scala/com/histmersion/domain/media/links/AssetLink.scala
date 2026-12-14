package com.histmersion
package domain.media.links

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.media.assets.{Asset, Name}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class AssetLink(number: AssetLink.Number, prepared: AssetLink.Prepared)

object AssetLink:
  type Number = Number.T
  object Number extends Newtype[Long, Pure]:
    private[media] def next(previous: Number): Number = carry(unwrap(previous) + 1L)

  enum Relation derives CanEqual:
    case Depicts, TakenAt, Illustrates, PageOf

    def word: Relation.Word = this match
      case Depicts     => Relation.Word("depicts")
      case TakenAt     => Relation.Word("taken_at")
      case Illustrates => Relation.Word("illustrates")
      case PageOf      => Relation.Word("page_of")

  object Relation:
    type Word = Word.T
    object Word extends Newtype[String, Pure]

    def from(word: Word): Option[Relation] = values.find(_.word == word)

  enum Kind derives CanEqual:
    case Place, Event, Finding, Source, Article

    def word: Kind.Word = this match
      case Place   => Kind.Word("place")
      case Event   => Kind.Word("event")
      case Finding => Kind.Word("finding")
      case Source  => Kind.Word("source")
      case Article => Kind.Word("article")

  object Kind:
    type Word = Word.T
    object Word extends Newtype[String, Pure]:
      private[media] def asked(word: Word): Option[Word] =
        Option.when(unwrap(word).trim.nonEmpty)(carry(unwrap(word).trim))

    def from(word: Word): Option[Kind] = values.find(_.word == word)

  type Key = Key.T
  object Key extends Newtype[String, Pure]:
    private[media] def asked(key: Key): Option[Key] = Option.when(unwrap(key).trim.nonEmpty)(carry(unwrap(key).trim))

    extension (key: Key)
      private[media] def findingOf(sources: Set[Asset.Source]): Boolean =
        sources.exists(source => unwrap(key).startsWith(unwrap(lift.carried(source)) + "#"))

      private[media] def renamedFinding(from: Asset.Source, to: Asset.Source): Option[Key] =
        val former = unwrap(lift.carried(from)) + "#"
        Option.when(unwrap(key).startsWith(former))(
          carry(unwrap(lift.carried(to)) + "#" + unwrap(key).drop(former.length))
        )

  final case class Target(kind: Kind, key: Key) derives CanEqual

  type Region = Region.T
  object Region extends Newtype[String, Pure]

  type Notes = Notes.T
  object Notes extends Newtype[String, Pure]

  final case class Input(
      source: Asset.Source,
      name: Name,
      relation: Relation,
      target: Target,
      region: Option[Region],
      notes: Option[Notes]
  ) derives CanEqual

  final case class Prepared(uid: Id[AssetLink], input: Input, provenance: Asset.Provenance)

  final case class Query(
      source: Option[Asset.Source],
      name: Option[Name],
      kind: Option[Kind.Word],
      target: Option[Key]
  ):
    private[media] def matches(input: Input): Boolean =
      source.forall(_ == input.source) && name.forall(_ == input.name) &&
        kind.forall(word => Kind.from(word).contains(input.target.kind)) && target.forall(_ == input.target.key)

  object Query:
    def all: Query = Query(None, None, None, None)

    private[media] def normalized(query: Query): Query = Query(
      source = query.source.flatMap(value => Key.asked(Key.lift.carried(value))).map(Asset.Source.lift.carried(_)),
      name = query.name.flatMap(value => Key.asked(Key.lift.carried(value))).map(Name.lift.carried(_)),
      kind = query.kind.flatMap(Kind.Word.asked),
      target = query.target.flatMap(Key.asked)
    )

  trait Repository:
    def list(query: Query)(using ReadTx): Either[Problems, Vector[AssetLink]]
    def figure(source: Asset.Source, name: Name)(using ReadTx): Either[Problems, Option[Id[Asset]]]
    def insert(prepared: Prepared)(using WriteTx): Either[Problems, AssetLink]
    def delete(number: Number)(using WriteTx): Either[Problems, Deleted]

  enum Deleted derives CanEqual:
    case Removed, Absent

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(number: Number)

    def outcome: Outcome = Outcome.NotFound
