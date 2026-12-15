package com.histmersion
package domain.media.assets

import domain.kernel.entity.Id
import util.data.exchange.Bundle
import util.identity.Record

import scala.annotation.tailrec

final case class AssetPlan(
    folded: Map[Id[Record], Id[Record]],
    renamed: Vector[AssetPlan.Renamed],
    bodies: Vector[AssetPlan.BodyRename]
)

object AssetPlan:
  enum Body derives CanEqual:
    case Local, Incoming

  final case class Figure(uid: Id[Record], source: Id[Record], name: Name, sha256: Bytes.Digest)
  final case class Pair(local: Id[Record], incoming: Id[Record], body: Body)
  final case class Renamed(uid: Id[Record], name: Name)
  final case class BodyRename(source: Id[Record], from: Name, to: Name)

  def reconcile(
      local: Vector[Figure],
      incoming: Vector[Figure],
      pairs: Vector[Pair],
      label: Name,
      known: Map[Id[Record], Id[Record]] = Map.empty
  ): AssetPlan =
    val paired = pairs.map(pair => pair.incoming -> pair).toMap
    val localUids = local.map(_.uid).toSet
    val available = local
      .groupBy(_.source)
      .view
      .mapValues { figures =>
        figures.sortWith((a, b) => a.uid.precedes(b.uid))
      }
      .toMap
    val initialNames = local.groupMap(_.source)(_.name).view.mapValues(_.toSet).toMap
    val ordered = incoming.sortWith { (a, b) =>
      if a.source != b.source then a.source.precedes(b.source)
      else if a.name != b.name then
        Bundle.Cursor.codepoint.lt(Bundle.Cursor.lift.carried(a.name), Bundle.Cursor.lift.carried(b.name))
      else a.uid.precedes(b.uid)
    }
    @tailrec def next(
        remaining: List[Figure],
        folded: Map[Id[Record], Id[Record]],
        used: Set[Id[Record]],
        names: Map[Id[Record], Set[Name]],
        renamed: List[Renamed],
        bodies: List[BodyRename]
    ): AssetPlan = remaining match
      case Nil => AssetPlan(folded, renamed.reverse.toVector, bodies.reverse.toVector)
      case figure :: rest if folded.contains(figure.uid) || localUids(figure.uid) =>
        next(rest, folded, used, names, renamed, bodies)
      case figure :: rest =>
        val pair = paired.get(figure.source)
        val source = pair.fold(figure.source)(_.local)
        val same = pair.flatMap(_ =>
          available.getOrElse(source, Vector.empty).find(value => value.sha256 == figure.sha256 && !used(value.uid))
        )
        same match
          case Some(value) =>
            next(rest, folded.updated(figure.uid, value.uid), used + value.uid, names, renamed, bodies)
          case None =>
            val taken = names.getOrElse(source, Set.empty)
            val name = if taken(figure.name) then
              Name.free(name = figure.name, label = Name.sanitized(label), taken = taken)
            else figure.name
            val changed = if name == figure.name then renamed else Renamed(figure.uid, name) :: renamed
            val body = if name != figure.name && pair.exists(_.body == Body.Incoming) then
              BodyRename(source, from = figure.name, to = name) :: bodies
            else bodies
            next(rest, folded, used, names.updated(source, taken + name), changed, body)
    next(ordered.toList, known, Set.empty, initialNames, Nil, Nil)
