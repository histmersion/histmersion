package com.histmersion
package util.data.registry

import com.histmersion.util.storage.Location
import scala.annotation.tailrec

final case class Registry private (contributions: Vector[Contribution]) derives CanEqual:
  def stores: Vector[(Contribution.Owner, Contribution.Store)] =
    contributions.flatMap(contribution => contribution.stores.map(store => contribution.owner -> store))

  def at(location: Location): Option[Contribution.Store] = stores.find(_._2.location == location).map(_._2)

object Registry:
  enum Conflict derives CanEqual:
    case DuplicateOwner(owner: Contribution.Owner)
    case DuplicateStore(location: Location)
    case DuplicateCache(name: Contribution.Cache.Name)

  def from(contributions: Vector[Contribution]): Either[Conflict, Registry] =
    val stores = contributions.flatMap(_.stores)
    for
      _ <- duplicate(contributions.map(_.owner)).map(Conflict.DuplicateOwner(_)).toLeft(())
      _ <- duplicate(stores.map(_.location)).map(Conflict.DuplicateStore(_)).toLeft(())
      _ <- duplicate(stores.flatMap(_.caches.map(_.name))).map(Conflict.DuplicateCache(_)).toLeft(())
    yield new Registry(contributions)

  private def duplicate[A](values: Vector[A]): Option[A] =
    @tailrec def loop(rest: List[A], seen: Set[A]): Option[A] = rest match
      case head :: _ if seen(head) => Some(head)
      case head :: tail            => loop(tail, seen + head)
      case Nil                     => None
    loop(values.toList, Set.empty)
