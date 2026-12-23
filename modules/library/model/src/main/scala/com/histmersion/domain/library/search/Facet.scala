package com.histmersion
package domain.library.search

import domain.catalogue.places.Place
import domain.kernel.paging.Paging
import domain.library.Citekey
import domain.library.sources.Source
import kernel.{Newtype, Words}

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

final case class Facet(value: Facet.Value, count: Facet.Count, place: Option[Place.Called])

object Facet:
  enum Field derives CanEqual:
    case Tags, Authors, Places, Topics, Status, Provenance

  type FieldWord = FieldWord.T
  object FieldWord extends Newtype[String, Pure]:
    def field(word: FieldWord): Option[Field] = unwrap(word).trim.toLowerCase(Locale.ROOT) match
      case "tags"       => Some(Field.Tags)
      case "authors"    => Some(Field.Authors)
      case "places"     => Some(Field.Places)
      case "topics"     => Some(Field.Topics)
      case "status"     => Some(Field.Status)
      case "provenance" => Some(Field.Provenance)
      case _            => None

  type Value = Value.T
  object Value extends Newtype[String, Pure]:
    def unknownProvenance: Value = Value("unknown")

    def of(status: Source.Status): Value = status match
      case Source.Status.Foundational => Value("foundational")
      case Source.Status.Current      => Value("current")
      case Source.Status.Contested    => Value("contested")
      case Source.Status.Superseded   => Value("superseded")
      case Source.Status.Debunked     => Value("debunked")
      case Source.Status.Retracted    => Value("retracted")
      case Source.Status.Unassessed   => Value("unassessed")

    private[search] def written(value: Value): Boolean = unwrap(value).nonEmpty

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[search] def of(sources: Int): Count = carry(sources)

  type Prefix = Prefix.T
  object Prefix extends Newtype[String, Pure]:
    def trimmed(asked: Prefix): Option[Prefix] = Some(unwrap(asked).trim).filter(_.nonEmpty).map(carry)

  final case class Asked(field: Field, prefix: Option[Prefix], filter: Filter, size: Paging.Size)

  final case class Counted(value: Value, count: Count)

  def narrowed(all: Vector[Counted], prefix: Option[Prefix], size: Paging.Size): Vector[Counted] =
    Paging.first(size).of(all.filter(one => prefix.forall(start => Words.begins(one.value, start)))).items

  def counted(values: Vector[(Citekey, Value)], prefix: Option[Prefix], size: Paging.Size): Vector[Counted] =
    val ranked = values
      .filter((_, value) => Value.written(value) && prefix.forall(start => Words.begins(value, start)))
      .distinct
      .groupBy((_, value) => Words.text(value))
      .toVector
      .map(entry => (entry._1, mode(entry._2.map(_._2)), entry._2.map(_._1).distinct))
      .sortBy(entry => (-entry._3.size, entry._1))
    Paging
      .first(size)
      .of(ranked)
      .items
      .map(entry => Counted(value = entry._2, count = Count.of(entry._3.size)))

  private def mode(spellings: Vector[Value]): Value =
    spellings
      .groupBy(identity)
      .toVector
      .sortBy(entry => (-entry._2.size, entry._1))
      .headOption
      .map((spelling, _) => spelling)
      .getOrElse(Value(""))
