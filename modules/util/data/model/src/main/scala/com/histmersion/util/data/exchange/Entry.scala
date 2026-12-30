package com.histmersion
package util.data.exchange

import kernel.Newtype
import util.database.Schema

import io.github.iltotore.iron.constraint.any.Pure

final case class Entry(
    name: Entry.Name,
    record: Option[Kind],
    table: Option[Schema.Table],
    steps: Vector[Entry.Step],
    blobs: Vector[Entry.Blob]
) derives CanEqual

object Entry:
  def bundleOrder: Vector[Name] = Kind.values.toVector.map(_.entry) ++ Vector(
    Name("entities/edges.ndjson"),
    Name("entities/unresolved-edges.ndjson"),
    Name("entities/assessments.ndjson"),
    Name("entities/aliases.ndjson"),
    Name("entities/article-aliases.ndjson"),
    Name("entities/event-aliases.ndjson"),
    Name("entities/goal-aliases.ndjson"),
    Name("entities/place-aliases.ndjson"),
    Name("entities/event-catalogue.ndjson"),
    Name("entities/event-candidates.ndjson"),
    Name("entities/event-checks.ndjson"),
    Name("entities/corrections.ndjson"),
    Name("entities/site-types.ndjson"),
    Name("entities/place-overrides.ndjson"),
    Name("entities/place-removals.ndjson"),
    Name("entities/gazetteer-aliases.ndjson"),
    Name("entities/article-reviews.ndjson"),
    Name("entities/pictures.ndjson"),
    Name("entities/media-links.ndjson"),
    Name("entities/notes.ndjson"),
    Name("entities/bookmarks.ndjson"),
    Name("entities/read-marks.ndjson"),
    Name("entities/tombstones.ndjson")
  )
  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    def bundled: Ordering[Name] = Ordering.by(name => Entry.bundleOrder.indexOf(name))
    def codepoint: Ordering[Name] = Ordering.fromLessThan { (left, right) =>
      val a = unwrap(left).codePoints().iterator()
      val b = unwrap(right).codePoints().iterator()
      var result = 0
      while result == 0 && a.hasNext && b.hasNext do result = Integer.compare(a.nextInt(), b.nextInt())
      if result != 0 then result < 0 else !a.hasNext && b.hasNext
    }

  enum Stage derives CanEqual:
    case Rows, AfterBlobs, Derived

  type Rank = Rank.T
  object Rank extends Newtype[Int, Pure]

  final case class Step(stage: Stage, rank: Rank) derives CanEqual

  enum Blob derives CanEqual:
    case Body, Original, Asset
