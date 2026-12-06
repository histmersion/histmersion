package com.histmersion.domain.library.citations

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.sources.Source

final case class Neighbor(
    direction: Neighbor.Direction,
    kind: Edge.Kind,
    other: Neighbor.Other,
    creator: Creator,
    created: Option[Edge.Time]
)

object Neighbor:
  enum Direction derives CanEqual:
    case In, Out

  object Direction:
    given Ordering[Direction] = Ordering.by(_.ordinal)

  enum Other derives CanEqual:
    case Listed(citekey: Citekey, title: Source.Title, status: Source.Status)
    case Written(name: Edge.Name, title: Articles.Title)
    case Unresolved(name: Edge.Name)

  object Other:
    extension (other: Other)
      def name: Edge.Name = other match
        case Listed(citekey, _, _) => Edge.Name.lift.carried(citekey)
        case Written(name, _)      => name
        case Unresolved(name)      => name

  extension (neighbor: Neighbor)
    private[citations] def named(titles: Map[Edge.Name, Articles.Title]): Neighbor = neighbor.other match
      case Other.Unresolved(name) =>
        titles
          .get(name)
          .fold(neighbor)(title =>
            Neighbor(
              direction = neighbor.direction,
              kind = neighbor.kind,
              other = Other.Written(name = name, title = title),
              creator = neighbor.creator,
              created = neighbor.created
            )
          )
      case Other.Listed(_, _, _) | Other.Written(_, _) => neighbor
